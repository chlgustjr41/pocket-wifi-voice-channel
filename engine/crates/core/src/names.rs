//! Names on the voice server and how people see them.
//!
//! After a lost connection the server keeps the old login for a while and
//! refuses the same name. Then we log in as `Mina (2)` and show `Mina`. Our own
//! name rules do not allow brackets, so this cannot hit a real name.

use wifivc_common::model::{Channel, Telemetry};
use wifivc_hub::{DJ_PREFIX, VoiceUser, VoiceView};
use wifivc_mumble::{Model, User};

/// The `n`th try for a name: 0 is the plain name.
pub fn attempt(name: &str, n: u32) -> String {
    if n == 0 {
        name.into()
    } else {
        format!("{name} ({})", n + 1)
    }
}

/// The name without the number of `attempt`.
pub fn display(name: &str) -> &str {
    let number = |inner: &str| !inner.is_empty() && inner.bytes().all(|b| b.is_ascii_digit());
    name.strip_suffix(')')
        .and_then(|rest| rest.rsplit_once(" ("))
        .filter(|(_, inner)| number(inner))
        .map_or(name, |(base, _)| base)
}

/// Voice servers may refuse other letters, so the DJ name is plain ASCII.
pub fn dj_name(host: &str) -> String {
    let plain: String = host.chars().filter(char::is_ascii_alphanumeric).collect();
    let plain = if plain.is_empty() {
        "Host"
    } else {
        plain.as_str()
    };
    format!("{DJ_PREFIX}{plain}")
}

pub fn is_dj(name: &str) -> bool {
    name.starts_with(DJ_PREFIX)
}

/// The name that people should see. Two logins with the same base name may be
/// one person whose connection broke, or somebody who pretends to be them. So
/// both keep their full name until only one is left.
pub fn shown<'a>(model: &Model, user: &'a User) -> &'a str {
    let base = display(&user.name);
    let mut others = model.users.values();
    if others.any(|u| u.session != user.session && display(&u.name) == base) {
        &user.name
    } else {
        base
    }
}

/// What the host knows better than the names can tell.
pub struct HostView {
    pub dj: Option<u32>,
    pub telemetry: Option<Telemetry>,
}

/// Turns the model of the voice client into what people should see.
pub fn view(model: &Model, host: Option<HostView>) -> VoiceView {
    let mut channels: Vec<_> = model.channels.values().collect();
    // The top entry of a voice server is a heading and not a place to talk. It only
    // shows when somebody sits in it.
    let heading = |c: &wifivc_mumble::Channel| {
        c.parent.is_none()
            && model
                .channels
                .values()
                .any(|other| other.parent == Some(c.id))
            && !model.users.values().any(|u| u.channel_id == c.id)
    };
    channels.retain(|c| !heading(c));
    channels.sort_by(|a, b| (a.position, &a.name).cmp(&(b.position, &b.name)));
    VoiceView {
        online: true,
        channels: channels
            .into_iter()
            .map(|c| Channel {
                id: c.id,
                parent_id: c.parent,
                name: c.name.clone(),
            })
            .collect(),
        users: model
            .users
            .values()
            .map(|u| VoiceUser {
                session: u.session,
                name: shown(model, u).into(),
                channel_id: u.channel_id,
                muted: u.muted,
                deafened: u.deafened,
                is_host: host.is_some() && u.session == model.session,
                is_dj: match &host {
                    Some(host) => host.dj == Some(u.session),
                    None => is_dj(&u.name),
                },
            })
            .collect(),
        host_telemetry: host.and_then(|h| h.telemetry),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::BTreeMap;

    #[test]
    fn numbers_come_and_go() {
        assert_eq!(attempt("Mina", 0), "Mina");
        assert_eq!(attempt("Mina", 1), "Mina (2)");
        assert_eq!(display("Mina (2)"), "Mina");
        assert_eq!(display("Mina"), "Mina");
        for odd in ["Mina (x)", "Mina ()", "(2)", "Mina(2)", ""] {
            assert_eq!(display(odd), odd);
        }
    }

    #[test]
    fn dj_names_are_plain() {
        assert_eq!(dj_name("Jacob L."), "DJ_JacobL");
        assert_eq!(dj_name("민아"), "DJ_Host");
        assert!(is_dj(&dj_name("민아")));
    }

    #[test]
    fn an_empty_top_entry_is_no_channel() {
        let channel = |id, parent, name: &str, position| {
            let name = name.into();
            let channel = wifivc_mumble::Channel {
                id,
                parent,
                name,
                position,
            };
            (id, channel)
        };
        let mut model = Model {
            session: 1,
            max_bandwidth: 0,
            channels: [
                channel(0, None, "Root", 0),
                channel(1, Some(0), "Slope", 1),
                channel(2, Some(0), "Lift", 2),
            ]
            .into(),
            users: BTreeMap::new(),
        };
        let names = |model: &Model| -> Vec<String> {
            let seen = view(model, None);
            seen.channels.into_iter().map(|c| c.name).collect()
        };
        assert_eq!(names(&model), ["Slope", "Lift"]);
        let user = User {
            session: 1,
            name: "Mina".into(),
            channel_id: 0,
            muted: false,
            deafened: false,
        };
        model.users.insert(1, user);
        assert_eq!(names(&model), ["Root", "Slope", "Lift"]);
        model.users.clear();
        model.channels.retain(|id, _| *id == 0);
        assert_eq!(names(&model), ["Root"], "the only channel");
    }

    #[test]
    fn nobody_can_hide_behind_a_number() {
        let user = |session, name: &str| {
            let name = name.to_string();
            let user = User {
                session,
                name,
                channel_id: 1,
                muted: false,
                deafened: false,
            };
            (session, user)
        };
        let mut model = Model {
            session: 3,
            max_bandwidth: 0,
            channels: BTreeMap::new(),
            users: [
                user(1, "Mina"),
                user(2, "Mina (2)"),
                user(3, "Jacob (2)"),
                user(5, "DJ_Jacob"),
            ]
            .into(),
        };
        let names = |model: &Model| -> Vec<String> {
            let seen = view(model, None);
            seen.users.into_iter().map(|u| u.name).collect()
        };
        assert_eq!(names(&model), ["Mina", "Mina (2)", "Jacob", "DJ_Jacob"]);
        model.users.remove(&1);
        assert_eq!(names(&model), ["Mina", "Jacob", "DJ_Jacob"]);

        assert!(view(&model, None).users[2].is_dj);
        let host = HostView {
            dj: None,
            telemetry: None,
        };
        let seen = view(&model, Some(host));
        assert!(seen.users[1].is_host);
        assert!(!seen.users[2].is_dj, "the DJ of somebody else");
    }
}
