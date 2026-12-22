//! Who may do what: tokens, the group PIN and request limits.
//!
//! On this small network one address is one device, and one device is one
//! person. So limits and votes belong to the address, and opening more sessions
//! gains nothing.

use std::collections::HashMap;
use std::net::IpAddr;
use std::time::{Duration, Instant};

use rand::TryRngCore;
use rand::rngs::OsRng;
use sha2::{Digest, Sha256};
use wifivc_common::model::{ClientKind, ErrorCode, Role, Telemetry, You};

use crate::members::Presence;

const MAX_WRONG_PINS: u32 = 5;
const PIN_BLOCK: Duration = Duration::from_secs(60);
/// Riders drop out for a moment all the time. Nobody else gets their name then.
const NAME_KEPT: Duration = Duration::from_secs(300);
/// A removed person cannot come straight back.
const REMOVED_FOR: Duration = Duration::from_secs(600);
/// Reconnecting listeners are not announced again and again.
const ANNOUNCE_AGAIN: Duration = Duration::from_secs(600);
const MAX_SESSIONS: usize = 100;
/// A phone needs two: the Wi-Fi sign-in sheet and the real browser.
const MAX_SESSIONS_PER_DEVICE: usize = 8;
const SESSION_LIFE: Duration = Duration::from_secs(12 * 3600);
/// The id and the voter key of the host.
pub const HOST_ID: &str = "w:host";

/// Allows `burst` actions at once and `per_second` in the long run.
#[derive(Debug, Clone)]
pub struct Bucket {
    tokens: f32,
    burst: f32,
    per_second: f32,
    at: Instant,
}

impl Bucket {
    pub fn new(burst: f32, per_second: f32, now: Instant) -> Self {
        Self {
            tokens: burst,
            burst,
            per_second,
            at: now,
        }
    }

    pub fn take(&mut self, now: Instant) -> bool {
        let passed = now.saturating_duration_since(self.at).as_secs_f32();
        self.tokens = (self.tokens + passed * self.per_second).min(self.burst);
        self.at = now;
        if self.tokens < 1.0 {
            return false;
        }
        self.tokens -= 1.0;
        true
    }

    fn is_full(&self, now: Instant) -> bool {
        let passed = now.saturating_duration_since(self.at).as_secs_f32();
        self.tokens + passed * self.per_second >= self.burst
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Action {
    /// Every request costs one of these, whatever it does.
    Request,
    Chat,
    Upload,
    AppDownload,
    /// Every start is told to everybody, so it must not become a flood.
    Listen,
}

impl Action {
    fn bucket(self, now: Instant) -> Bucket {
        let (burst, per_second) = match self {
            Self::Request => (120.0, 20.0),
            Self::Chat => (5.0, 0.5),
            Self::Upload => (5.0, 0.1),
            Self::AppDownload => (3.0, 1.0 / 60.0),
            Self::Listen => (4.0, 1.0 / 15.0),
        };
        Bucket::new(burst, per_second, now)
    }
}

#[derive(Debug)]
pub struct Session {
    pub you: You,
    pub address: IpAddr,
    pub client: ClientKind,
    pub sockets: u32,
    /// Connections that receive sound.
    pub listening: u32,
    pub left: bool,
    pub telemetry: Option<Telemetry>,
    pub last_seen: Instant,
}

/// A new session, and old ones that had to make room for it.
#[derive(Debug)]
pub struct Opened {
    pub token: String,
    pub you: You,
    pub ended: Vec<String>,
}

struct WrongPins {
    count: u32,
    blocked_until: Option<Instant>,
}

pub struct Sessions {
    by_token: HashMap<String, Session>,
    wrong_pins: HashMap<IpAddr, WrongPins>,
    limits: HashMap<(IpAddr, Action), Bucket>,
    removed: HashMap<IpAddr, Instant>,
    /// Who was announced as a listener, by person, and when.
    announced: HashMap<String, Instant>,
    /// Makes the ids impossible to guess.
    salt: [u8; 16],
}

impl Sessions {
    pub fn new() -> Self {
        Self {
            by_token: HashMap::new(),
            wrong_pins: HashMap::new(),
            limits: HashMap::new(),
            removed: HashMap::new(),
            announced: HashMap::new(),
            salt: random(),
        }
    }

    pub fn may(&mut self, from: IpAddr, action: Action, now: Instant) -> bool {
        self.limits
            .entry((from, action))
            .or_insert_with(|| action.bucket(now))
            .take(now)
    }

    /// Checks a PIN. Without a PIN the visitor is a guest. When the host has turned
    /// the PIN off (`right` is empty), everybody is a member.
    pub fn check_pin(
        &mut self,
        from: IpAddr,
        given: Option<&str>,
        right: &str,
        now: Instant,
    ) -> Result<Role, ErrorCode> {
        if given.is_none() && !right.is_empty() {
            return Ok(Role::Guest);
        }
        let removed = self.removed.get(&from);
        if removed.is_some_and(|at| now.saturating_duration_since(*at) < REMOVED_FOR) {
            return Err(ErrorCode::Removed);
        }
        let Some(given) = given.filter(|_| !right.is_empty()) else {
            return Ok(Role::Member);
        };
        let tries = self.wrong_pins.entry(from).or_insert(WrongPins {
            count: 0,
            blocked_until: None,
        });
        if tries.blocked_until.is_some_and(|until| now < until) {
            return Err(ErrorCode::Blocked);
        }
        if tries.blocked_until.take().is_some() {
            tries.count = 0;
        }
        if same(given, right) {
            self.wrong_pins.remove(&from);
            return Ok(Role::Member);
        }
        tries.count += 1;
        if tries.count >= MAX_WRONG_PINS {
            tries.blocked_until = Some(now + PIN_BLOCK);
        }
        Err(ErrorCode::WrongPin)
    }

    pub fn open(
        &mut self,
        name: &str,
        role: Role,
        client: ClientKind,
        address: IpAddr,
        now: Instant,
    ) -> Result<Opened, ErrorCode> {
        if role == Role::Member && self.name_is_taken(name, address, now) {
            return Err(ErrorCode::NameTaken);
        }
        let mut ended = self.make_room(role, address)?;
        if role == Role::Member {
            // A name has one owner. The last one stayed away too long.
            let lower = name.to_lowercase();
            ended.extend(self.remove(|s| {
                s.you.role == Role::Member
                    && s.address != address
                    && s.you.name.to_lowercase() == lower
            }));
        }
        let id = match role {
            Role::Host => HOST_ID.into(),
            _ => format!("w:{}", self.hash(address, &name.to_lowercase())),
        };
        let you = You {
            id,
            name: name.into(),
            role,
        };
        let token = hex(&random());
        let session = Session {
            you: you.clone(),
            address,
            client,
            sockets: 0,
            listening: 0,
            left: false,
            telemetry: None,
            last_seen: now,
        };
        self.by_token.insert(token.clone(), session);
        Ok(Opened { token, you, ended })
    }

    /// True while another device uses this name, or did a moment ago. Guests are
    /// not shown anywhere, so their names do not matter.
    fn name_is_taken(&self, name: &str, address: IpAddr, now: Instant) -> bool {
        let name = name.to_lowercase();
        self.by_token.values().any(|s| {
            s.you.role == Role::Member
                && s.address != address
                && s.you.name.to_lowercase() == name
                && (s.sockets > 0 || now.saturating_duration_since(s.last_seen) < NAME_KEPT)
        })
    }

    /// Ends old sessions when there are too many. Nobody can push out people
    /// with a higher role, and the host always stays.
    fn make_room(&mut self, role: Role, address: IpAddr) -> Result<Vec<String>, ErrorCode> {
        let mut ended = Vec::new();
        let from_here = self.by_token.values().filter(|s| s.address == address);
        if from_here.count() >= MAX_SESSIONS_PER_DEVICE {
            ended.extend(self.oldest(|s| s.address == address));
        } else if self.by_token.len() >= MAX_SESSIONS {
            ended.extend(
                self.oldest(|s| s.you.role == Role::Guest)
                    .or_else(|| self.oldest(|s| s.you.role < role && s.sockets == 0))
                    .or_else(|| self.oldest(|s| s.you.role == role && s.sockets == 0)),
            );
            if ended.is_empty() && role != Role::Host {
                return Err(ErrorCode::RateLimited);
            }
        }
        for token in &ended {
            self.by_token.remove(token);
        }
        Ok(ended)
    }

    fn oldest(&self, which: impl Fn(&Session) -> bool) -> Option<String> {
        self.by_token
            .iter()
            .filter(|(_, s)| s.you.role != Role::Host && which(s))
            .min_by_key(|(_, s)| (s.sockets > 0, s.last_seen))
            .map(|(token, _)| token.clone())
    }

    /// Finds a session and notes that its owner is alive.
    pub fn touch(&mut self, token: &str, now: Instant) -> Option<&mut Session> {
        let session = self.by_token.get_mut(token)?;
        session.last_seen = now;
        Some(session)
    }

    /// For the end of a connection, which is not a sign of life.
    pub fn get(&mut self, token: &str) -> Option<&mut Session> {
        self.by_token.get_mut(token)
    }

    /// Ends all sessions under a name except the host's, and keeps their
    /// devices out for a while. Returns the tokens.
    pub fn remove_name(&mut self, name: &str, now: Instant) -> Vec<String> {
        let name = name.to_lowercase();
        let is_meant =
            |s: &Session| s.you.role == Role::Member && s.you.name.to_lowercase() == name;
        let devices: Vec<IpAddr> = self
            .by_token
            .values()
            .filter(|s| is_meant(s))
            .map(|s| s.address)
            .collect();
        self.removed
            .extend(devices.iter().map(|device| (*device, now)));
        self.remove(|s| s.you.role != Role::Host && devices.contains(&s.address))
    }

    /// True when everybody should hear that this person listens now.
    pub fn announce(&mut self, person: &str, now: Instant) -> bool {
        let last = self.announced.get(person);
        if last.is_some_and(|at| now.saturating_duration_since(*at) < ANNOUNCE_AGAIN) {
            return false;
        }
        self.announced.insert(person.into(), now);
        true
    }

    /// Ends every session with this role, for a new PIN. Returns their tokens.
    pub fn remove_all(&mut self, role: Role) -> Vec<String> {
        self.remove(|s| s.you.role == role)
    }

    fn remove(&mut self, which: impl Fn(&Session) -> bool) -> Vec<String> {
        let gone = self.by_token.extract_if(|_, s| which(s));
        gone.map(|(token, _)| token).collect()
    }

    pub fn listeners(&self) -> u32 {
        self.by_token.values().map(|s| s.listening).sum()
    }

    /// The names of the people who are here with a PIN, by the address of their
    /// device.
    pub fn devices(&self) -> HashMap<IpAddr, String> {
        self.by_token
            .values()
            .filter(|s| s.you.role == Role::Member && s.sockets > 0)
            .map(|s| (s.address, s.you.name.clone()))
            .collect()
    }

    /// Everybody who showed the PIN.
    pub fn presences(&self) -> Vec<Presence> {
        self.by_token
            .values()
            .filter(|s| s.you.role != Role::Guest)
            .map(|s| Presence {
                id: s.you.id.clone(),
                name: s.you.name.clone(),
                client: s.client,
                connected: s.sockets > 0,
                listening: s.listening > 0,
                left: s.left,
                telemetry: s.telemetry.clone(),
                last_seen: s.last_seen,
            })
            .collect()
    }

    /// One key per device that may vote, the host included.
    pub fn voters(&self) -> Vec<String> {
        let mut voters: Vec<String> = self
            .by_token
            .values()
            .filter(|s| s.you.role == Role::Member && s.sockets > 0)
            .map(|s| self.voter(s))
            .collect();
        voters.push(HOST_ID.into());
        voters.sort_unstable();
        voters.dedup();
        voters
    }

    pub fn voter_for(&self, token: &str) -> Option<String> {
        self.by_token.get(token).map(|s| self.voter(s))
    }

    fn voter(&self, session: &Session) -> String {
        match session.you.role {
            Role::Host => HOST_ID.into(),
            _ => self.hash(session.address, ""),
        }
    }

    pub fn forget_old(&mut self, now: Instant) {
        self.by_token.retain(|_, s| {
            s.sockets > 0
                || s.you.role == Role::Host
                || now.saturating_duration_since(s.last_seen) < SESSION_LIFE
        });
        self.limits.retain(|_, b| !b.is_full(now));
        let recent = |at: &Instant, time| now.saturating_duration_since(*at) < time;
        self.removed.retain(|_, at| recent(at, REMOVED_FOR));
        self.announced.retain(|_, at| recent(at, ANNOUNCE_AGAIN));
        self.wrong_pins
            .retain(|_, t| t.blocked_until.is_none_or(|until| now < until));
    }

    fn hash(&self, address: IpAddr, name: &str) -> String {
        let hash = Sha256::new()
            .chain_update(self.salt)
            .chain_update(address.to_string())
            .chain_update([0])
            .chain_update(name)
            .finalize();
        hex(&hash[..8])
    }
}

/// 128 bits from the system.
fn random() -> [u8; 16] {
    let mut bytes = [0; 16];
    OsRng
        .try_fill_bytes(&mut bytes)
        .expect("the system has random numbers");
    bytes
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

/// Compares without an early exit.
fn same(a: &str, b: &str) -> bool {
    a.len() == b.len()
        && a.bytes()
            .zip(b.bytes())
            .fold(0, |acc, (x, y)| acc | (x ^ y))
            == 0
}

#[cfg(test)]
mod tests {
    use super::*;

    fn device(n: u8) -> IpAddr {
        IpAddr::from([192, 168, 8, n])
    }

    fn join(s: &mut Sessions, name: &str, role: Role, n: u8, now: Instant) -> Opened {
        s.open(name, role, ClientKind::Web, device(n), now).unwrap()
    }

    #[test]
    fn five_wrong_pins_block_one_address_for_a_minute() {
        let mut s = Sessions::new();
        let start = Instant::now();
        let (here, there) = (device(1), device(2));
        for _ in 0..5 {
            assert_eq!(
                s.check_pin(here, Some("0000"), "1234", start),
                Err(ErrorCode::WrongPin)
            );
        }
        assert_eq!(
            s.check_pin(here, Some("1234"), "1234", start),
            Err(ErrorCode::Blocked)
        );
        assert_eq!(
            s.check_pin(there, Some("1234"), "1234", start),
            Ok(Role::Member)
        );
        assert_eq!(s.check_pin(here, None, "1234", start), Ok(Role::Guest));
        s.forget_old(start);
        let later = start + Duration::from_secs(61);
        assert_eq!(
            s.check_pin(here, Some("0000"), "1234", later),
            Err(ErrorCode::WrongPin)
        );
        assert_eq!(
            s.check_pin(here, Some("1234"), "1234", later),
            Ok(Role::Member)
        );
    }

    #[test]
    fn devices_have_the_names_of_members_who_are_here() {
        let mut s = Sessions::new();
        let now = Instant::now();
        let mina = join(&mut s, "Mina", Role::Member, 1, now);
        let guest = join(&mut s, "Guest", Role::Guest, 2, now);
        join(&mut s, "Away", Role::Member, 3, now);
        for token in [&mina.token, &guest.token] {
            s.get(token).unwrap().sockets = 1;
        }
        assert_eq!(s.devices(), HashMap::from([(device(1), "Mina".into())]));
    }

    #[test]
    fn one_device_is_one_person_with_one_vote() {
        let mut s = Sessions::new();
        let now = Instant::now();
        let sheet = join(&mut s, "Mina", Role::Member, 1, now);
        let safari = join(&mut s, "MINA", Role::Member, 1, now);
        let second_name = join(&mut s, "Nobody", Role::Member, 1, now);
        assert_eq!(sheet.token.len(), 32);
        assert_ne!(sheet.token, safari.token);
        assert_eq!(sheet.you.id, safari.you.id, "the same person");
        assert_ne!(sheet.you.id, second_name.you.id);
        for token in [&sheet.token, &safari.token, &second_name.token] {
            s.touch(token, now).unwrap().sockets = 1;
        }
        assert_eq!(s.voters().len(), 2, "one for this device, one for the host");
        assert_eq!(s.voter_for(&sheet.token), s.voter_for(&second_name.token));
    }

    #[test]
    fn nobody_can_take_the_name_of_a_person_who_is_here() {
        let mut s = Sessions::new();
        let now = Instant::now();
        let mina = join(&mut s, "Mina", Role::Member, 1, now);
        s.touch(&mina.token, now).unwrap().sockets = 1;
        let other = s.open("mina", Role::Member, ClientKind::Web, device(2), now);
        assert_eq!(other.unwrap_err(), ErrorCode::NameTaken);
        s.touch(&mina.token, now).unwrap().sockets = 0;
        let soon = now + Duration::from_secs(100);
        assert!(s.name_is_taken("MINA", device(2), soon));
        assert!(!s.name_is_taken("MINA", device(1), soon));
        let other = join(&mut s, "mina", Role::Member, 2, now + NAME_KEPT);
        assert_eq!(other.ended, [mina.token], "a name has one owner");
        assert_ne!(other.you.id, mina.you.id, "but it is another person");
        assert_eq!(s.remove_name("MINA", now), [other.token]);
        let pin = |s: &mut Sessions, at| s.check_pin(device(2), Some("1"), "1", at);
        assert_eq!(pin(&mut s, now), Err(ErrorCode::Removed));
        assert_eq!(pin(&mut s, now + REMOVED_FOR), Ok(Role::Member));
    }

    #[test]
    fn a_listener_is_announced_once_in_a_while() {
        let mut s = Sessions::new();
        let now = Instant::now();
        assert!(s.announce("w:1", now) && s.announce("w:2", now));
        assert!(!s.announce("w:1", now + Duration::from_secs(5)));
        assert!(
            s.announce("w:1", now + ANNOUNCE_AGAIN),
            "starting again and again does not keep it quiet"
        );
    }

    #[test]
    fn floods_are_slowed_down() {
        let mut s = Sessions::new();
        let now = Instant::now();
        let mut count = |from, now| {
            (0..500)
                .filter(|_| s.may(from, Action::Request, now))
                .count()
        };
        assert_eq!(count(device(1), now), 120);
        assert_eq!(count(device(2), now), 120);
        assert_eq!(count(device(1), now + Duration::from_secs(1)), 20);
    }

    #[test]
    fn guests_cannot_push_out_members_or_the_host() {
        let mut s = Sessions::new();
        let now = Instant::now();
        let host = join(&mut s, "Jacob", Role::Host, 1, now);
        let member = join(&mut s, "Mina", Role::Member, 2, now);
        for n in 0..250u32 {
            let from = device(3 + (n % 200) as u8);
            join(&mut s, "x", Role::Guest, 3 + (n % 200) as u8, now);
            assert!(s.by_token.values().filter(|s| s.address == from).count() <= 8);
        }
        assert_eq!(s.by_token.len(), MAX_SESSIONS);
        assert!(s.touch(&member.token, now).is_some());

        let last = (0..MAX_SESSIONS_PER_DEVICE + 1)
            .map(|_| join(&mut s, "Mina", Role::Member, 2, now))
            .last()
            .unwrap();
        assert_eq!(last.ended.len(), 1, "its own oldest session goes");

        s.forget_old(now + SESSION_LIFE * 2);
        assert_eq!(s.by_token.len(), 1);
        assert!(s.touch(&host.token, now).is_some());
    }
}
