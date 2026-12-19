//! Names on the voice server and how people see them.
//!
//! After a lost connection the server keeps the old login for a while and
//! refuses the same name. Then we log in as `Mina (2)` and show `Mina`. Our own
//! name rules do not allow brackets, so this cannot hit a real name.

use std::collections::BTreeMap;

use wifivc_common::model::{Channel, Telemetry};
use wifivc_hub::{DJ_PREFIX, VoiceUser, VoiceView};
use wifivc_mumble::Model;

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

/// What the host knows better than the names can tell.
pub struct HostView {
    pub dj: Option<u32>,
    pub telemetry: Option<Telemetry>,
}

/// Turns the model of the voice client into what people should see.
pub fn view(model: &Model, host: Option<HostView>) -> VoiceView {
    // An old login and its successor are one person: the newest one counts.
    let mut newest: BTreeMap<&str, u32> = BTreeMap::new();
    for user in model.users.values() {
        let session = newest.entry(display(&user.name)).or_insert(user.session);
        if user.session == model.session || (*session != model.session && user.session > *session) {
            *session = user.session;
        }
    }
    let mut channels: Vec<_> = model.channels.values().collect();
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
            .filter(|u| newest.get(display(&u.name)) == Some(&u.session))
            .map(|u| VoiceUser {
                session: u.session,
                name: display(&u.name).into(),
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
    use wifivc_mumble::User;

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
    fn old_logins_are_hidden() {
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
        let model = Model {
            session: 3,
            max_bandwidth: 0,
            channels: BTreeMap::new(),
            users: [
                user(1, "Mina"),
                user(2, "Mina (2)"),
                user(3, "Jacob (2)"),
                user(4, "Jacob"),
                user(5, "DJ_Jacob"),
            ]
            .into(),
        };
        let seen = view(&model, None);
        let names: Vec<_> = seen.users.iter().map(|u| (u.session, &*u.name)).collect();
        assert_eq!(names, [(2, "Mina"), (3, "Jacob"), (5, "DJ_Jacob")]);
        assert!(seen.users[2].is_dj && !seen.users[1].is_host);

        let host = HostView {
            dj: None,
            telemetry: None,
        };
        let seen = view(&model, Some(host));
        assert!(
            seen.users[1].is_host && !seen.users[2].is_dj,
            "a foreign DJ is not mine"
        );
    }
}
