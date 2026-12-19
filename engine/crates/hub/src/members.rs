//! Joins voice users and page visitors into one list of people.

use std::collections::{BTreeMap, BTreeSet};
use std::time::{Duration, Instant};

use sha2::{Digest, Sha256};
use wifivc_common::model::{Channel, ClientKind, Member, MemberKind, Telemetry};

/// App riders send a sign of life every five seconds.
pub const AT_RISK_AFTER: Duration = Duration::from_secs(12);

/// One user of the voice server.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VoiceUser {
    pub session: u32,
    pub name: String,
    pub channel_id: u32,
    pub muted: bool,
    pub deafened: bool,
}

/// What the host phone sees on the voice server.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct VoiceView {
    pub online: bool,
    /// The voice sessions of the host and of its DJ.
    pub host: Option<u32>,
    pub dj: Option<u32>,
    pub channels: Vec<Channel>,
    pub users: Vec<VoiceUser>,
}

/// One member who has a session on the hub.
#[derive(Debug, Clone)]
pub struct Presence {
    pub id: String,
    pub name: String,
    pub client: ClientKind,
    pub connected: bool,
    pub listening: bool,
    pub left: bool,
    pub telemetry: Option<Telemetry>,
    pub last_seen: Instant,
}

/// The same name is the same person, on every device and in every browser.
pub fn person_id(name: &str) -> String {
    let hash = Sha256::digest(name.to_lowercase());
    let hex: String = hash.iter().take(5).map(|b| format!("{b:02x}")).collect();
    format!("w:{hex}")
}

pub fn voice_id(session: u32) -> String {
    format!("m:{session}")
}

pub fn parse_voice_id(id: &str) -> Option<u32> {
    id.strip_prefix("m:")?.parse().ok()
}

pub fn build(
    voice: &VoiceView,
    people: &[Presence],
    talking: &BTreeSet<u32>,
    now: Instant,
) -> Vec<Member> {
    let mut by_person: BTreeMap<&str, Vec<&Presence>> = BTreeMap::new();
    for p in people {
        by_person.entry(&p.id).or_default().push(p);
    }

    let mut members: Vec<Member> = voice
        .users
        .iter()
        .map(|user| {
            let is_dj = voice.dj == Some(user.session);
            let is_host = voice.host == Some(user.session);
            let mine = if is_dj {
                None
            } else {
                by_person.remove(person_id(&user.name).as_str())
            };
            let mine = mine.unwrap_or_default();
            let app = mine
                .iter()
                .filter(|p| p.client == ClientKind::App && !p.left)
                .max_by_key(|p| p.last_seen);
            let telemetry = app.and_then(|p| p.telemetry.as_ref());
            Member {
                id: voice_id(user.session),
                kind: match (is_dj, is_host || app.is_some()) {
                    (true, _) => MemberKind::Dj,
                    (_, true) => MemberKind::App,
                    _ => MemberKind::Mumble,
                },
                name: user.name.clone(),
                channel_id: Some(user.channel_id),
                talking: talking.contains(&user.session),
                muted: user.muted,
                deafened: user.deafened,
                is_host,
                listening: mine.iter().any(|p| p.listening),
                battery: telemetry.and_then(|t| t.battery),
                signal_dbm: telemetry.and_then(|t| t.signal_dbm),
                at_risk: !is_host
                    && app.is_some_and(|p| now.duration_since(p.last_seen) > AT_RISK_AFTER),
            }
        })
        .collect();

    for (id, mine) in by_person {
        if !mine.iter().any(|p| p.connected) {
            continue;
        }
        members.push(Member {
            id: id.into(),
            kind: MemberKind::Web,
            name: mine[0].name.clone(),
            channel_id: None,
            talking: false,
            muted: false,
            deafened: false,
            is_host: false,
            listening: mine.iter().any(|p| p.listening),
            battery: None,
            signal_dbm: None,
            at_risk: false,
        });
    }
    members.sort_by_cached_key(|m| (m.kind == MemberKind::Dj, !m.is_host, m.name.to_lowercase()));
    members
}

#[cfg(test)]
mod tests {
    use super::*;

    fn user(session: u32, name: &str) -> VoiceUser {
        VoiceUser {
            session,
            name: name.into(),
            channel_id: 1,
            muted: false,
            deafened: false,
        }
    }

    fn visitor(name: &str, client: ClientKind, seen: Instant) -> Presence {
        Presence {
            id: person_id(name),
            name: name.into(),
            client,
            connected: true,
            listening: false,
            left: false,
            telemetry: Some(Telemetry {
                battery: Some(70),
                signal_dbm: Some(-60),
            }),
            last_seen: seen,
        }
    }

    #[test]
    fn joins_people_by_name() {
        let now = Instant::now();
        let voice = VoiceView {
            online: true,
            host: Some(1),
            dj: Some(2),
            channels: vec![],
            users: vec![
                user(2, "DJ_Jacob"),
                user(3, "Mina"),
                user(1, "Jacob"),
                user(4, "Alex"),
            ],
        };
        let mut listener = visitor("mina", ClientKind::Web, now);
        listener.listening = true;
        let mut closed = visitor("Gone", ClientKind::Web, now);
        closed.connected = false;
        let people = [
            listener,
            visitor("Sora", ClientKind::Web, now),
            visitor("Sora", ClientKind::Web, now),
            visitor("Alex", ClientKind::App, now - Duration::from_secs(13)),
            closed,
        ];
        let members = build(&voice, &people, &BTreeSet::from([3]), now);
        let names: Vec<_> = members.iter().map(|m| (m.name.as_str(), m.kind)).collect();
        assert_eq!(
            names,
            [
                ("Jacob", MemberKind::App),
                ("Alex", MemberKind::App),
                ("Mina", MemberKind::Mumble),
                ("Sora", MemberKind::Web),
                ("DJ_Jacob", MemberKind::Dj),
            ]
        );
        assert!(members[1].at_risk && members[1].battery == Some(70));
        assert!(members[2].listening && members[2].talking && !members[2].at_risk);
    }
}
