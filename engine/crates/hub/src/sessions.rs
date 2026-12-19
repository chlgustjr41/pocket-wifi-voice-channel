//! Who may do what: tokens, the group PIN and request limits.

use std::collections::HashMap;
use std::net::IpAddr;
use std::time::{Duration, Instant};

use rand::TryRngCore;
use rand::rngs::OsRng;
use wifivc_common::model::{ClientKind, ErrorCode, Role, Telemetry, You};

use crate::members::{Presence, person_id};

const MAX_WRONG_PINS: u32 = 5;
const PIN_BLOCK: Duration = Duration::from_secs(60);
const MAX_SESSIONS: usize = 200;
const SESSION_LIFE: Duration = Duration::from_secs(12 * 3600);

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

/// Actions that cost more than a normal request.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Costly {
    Chat,
    Upload,
    AppDownload,
}

#[derive(Debug)]
pub struct Session {
    pub you: You,
    pub client: ClientKind,
    pub sockets: u32,
    pub listening: bool,
    pub left: bool,
    pub telemetry: Option<Telemetry>,
    pub last_seen: Instant,
    chat: Bucket,
    upload: Bucket,
    download: Bucket,
}

impl Session {
    fn new(you: You, client: ClientKind, now: Instant) -> Self {
        Self {
            you,
            client,
            sockets: 0,
            listening: false,
            left: false,
            telemetry: None,
            last_seen: now,
            chat: Bucket::new(5.0, 0.5, now),
            upload: Bucket::new(5.0, 0.1, now),
            download: Bucket::new(3.0, 1.0 / 60.0, now),
        }
    }

    pub fn may(&mut self, action: Costly, now: Instant) -> bool {
        match action {
            Costly::Chat => self.chat.take(now),
            Costly::Upload => self.upload.take(now),
            Costly::AppDownload => self.download.take(now),
        }
    }
}

struct WrongPins {
    count: u32,
    blocked_until: Option<Instant>,
}

#[derive(Default)]
pub struct Sessions {
    by_token: HashMap<String, Session>,
    wrong_pins: HashMap<IpAddr, WrongPins>,
    requests: HashMap<IpAddr, Bucket>,
}

impl Sessions {
    /// Every request costs one, whatever it is.
    pub fn may_request(&mut self, from: IpAddr, now: Instant) -> bool {
        self.requests
            .entry(from)
            .or_insert_with(|| Bucket::new(120.0, 20.0, now))
            .take(now)
    }

    /// Checks a PIN. Without a PIN the visitor is a guest.
    pub fn check_pin(
        &mut self,
        from: IpAddr,
        given: Option<&str>,
        right: &str,
        now: Instant,
    ) -> Result<Role, ErrorCode> {
        let Some(given) = given else {
            return Ok(Role::Guest);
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
        now: Instant,
    ) -> (String, You) {
        if self.by_token.len() >= MAX_SESSIONS {
            let oldest = self
                .by_token
                .iter()
                .filter(|(_, s)| s.you.role != Role::Host)
                .min_by_key(|(_, s)| (s.sockets > 0, s.last_seen))
                .map(|(token, _)| token.clone());
            if let Some(token) = oldest {
                self.by_token.remove(&token);
            }
        }
        let you = You {
            id: person_id(name),
            name: name.into(),
            role,
        };
        let token = new_token();
        self.by_token
            .insert(token.clone(), Session::new(you.clone(), client, now));
        (token, you)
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

    /// Ends all sessions of a person except the host's. Returns their tokens.
    pub fn remove_person(&mut self, id: &str) -> Vec<String> {
        let tokens: Vec<String> = self
            .by_token
            .iter()
            .filter(|(_, s)| s.you.id == id && s.you.role != Role::Host)
            .map(|(token, _)| token.clone())
            .collect();
        for token in &tokens {
            self.by_token.remove(token);
        }
        tokens
    }

    /// Ends every member session, for a new PIN. Returns their tokens.
    pub fn remove_members(&mut self) -> Vec<String> {
        let tokens: Vec<String> = self
            .by_token
            .iter()
            .filter(|(_, s)| s.you.role == Role::Member)
            .map(|(token, _)| token.clone())
            .collect();
        for token in &tokens {
            self.by_token.remove(token);
        }
        tokens
    }

    pub fn listeners(&self) -> usize {
        self.by_token.values().filter(|s| s.listening).count()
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
                listening: s.listening,
                left: s.left,
                telemetry: s.telemetry.clone(),
                last_seen: s.last_seen,
            })
            .collect()
    }

    pub fn forget_old(&mut self, now: Instant) {
        self.by_token.retain(|_, s| {
            s.sockets > 0
                || s.you.role == Role::Host
                || now.saturating_duration_since(s.last_seen) < SESSION_LIFE
        });
        self.requests.retain(|_, b| !b.is_full(now));
        self.wrong_pins
            .retain(|_, t| t.blocked_until.is_none_or(|until| now < until));
    }
}

/// 128 random bits.
fn new_token() -> String {
    let mut bytes = [0u8; 16];
    OsRng
        .try_fill_bytes(&mut bytes)
        .expect("the system has random numbers");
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

    const HERE: IpAddr = IpAddr::V4(std::net::Ipv4Addr::new(192, 168, 8, 20));
    const THERE: IpAddr = IpAddr::V4(std::net::Ipv4Addr::new(192, 168, 8, 21));

    #[test]
    fn five_wrong_pins_block_one_address_for_a_minute() {
        let mut s = Sessions::default();
        let start = Instant::now();
        for _ in 0..5 {
            assert_eq!(
                s.check_pin(HERE, Some("0000"), "1234", start),
                Err(ErrorCode::WrongPin)
            );
        }
        assert_eq!(
            s.check_pin(HERE, Some("1234"), "1234", start),
            Err(ErrorCode::Blocked)
        );
        assert_eq!(
            s.check_pin(THERE, Some("1234"), "1234", start),
            Ok(Role::Member)
        );
        assert_eq!(s.check_pin(HERE, None, "1234", start), Ok(Role::Guest));
        s.forget_old(start);
        let later = start + Duration::from_secs(61);
        assert_eq!(
            s.check_pin(HERE, Some("0000"), "1234", later),
            Err(ErrorCode::WrongPin)
        );
        assert_eq!(
            s.check_pin(HERE, Some("1234"), "1234", later),
            Ok(Role::Member)
        );
    }

    #[test]
    fn tokens_are_long_and_different() {
        let mut s = Sessions::default();
        let now = Instant::now();
        let (a, you) = s.open("Mina", Role::Member, ClientKind::Web, now);
        let (b, again) = s.open("MINA", Role::Member, ClientKind::Web, now);
        assert_eq!((a.len(), b.len()), (32, 32));
        assert_ne!(a, b);
        assert_eq!(you.id, again.id, "the same person");
        assert!(s.touch(&a, now).is_some() && s.touch("x", now).is_none());
        assert_eq!(s.remove_person(&you.id).len(), 2);
        assert!(s.touch(&a, now).is_none());
    }

    #[test]
    fn floods_are_slowed_down() {
        let mut s = Sessions::default();
        let now = Instant::now();
        assert_eq!((0..500).filter(|_| s.may_request(HERE, now)).count(), 120);
        assert!(s.may_request(THERE, now));
        let later = now + Duration::from_secs(1);
        assert_eq!((0..500).filter(|_| s.may_request(HERE, later)).count(), 20);
    }

    #[test]
    fn old_and_extra_sessions_go_but_the_host_stays() {
        let mut s = Sessions::default();
        let now = Instant::now();
        let (host, _) = s.open("Jacob", Role::Host, ClientKind::Web, now);
        for i in 0..MAX_SESSIONS + 20 {
            s.open(&format!("n{i}"), Role::Guest, ClientKind::Web, now);
        }
        assert_eq!(s.by_token.len(), MAX_SESSIONS);
        s.forget_old(now + SESSION_LIFE * 2);
        assert_eq!(s.by_token.len(), 1);
        assert!(s.touch(&host, now).is_some());
    }
}
