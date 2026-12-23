//! Checks what goes to the router, and reads what comes back.

use std::net::SocketAddrV4;

use crate::types::{Field, PromptMode, PromptSettings, RouterError, VoiceSettings, WifiSettings};

/// "name=value" lines for the standard input of a command.
#[derive(Default)]
pub struct Input(String);

impl Input {
    /// `value` has passed a check that allows no line breaks.
    fn with(mut self, name: &str, value: impl std::fmt::Display) -> Self {
        self.0 += &format!("{name}={value}\n");
        self
    }

    pub fn into_bytes(self) -> Vec<u8> {
        self.0.into_bytes()
    }
}

fn check(ok: bool, field: Field) -> Result<(), RouterError> {
    if ok {
        Ok(())
    } else {
        Err(RouterError::BadValue { field })
    }
}

fn printable_ascii(text: &str) -> bool {
    text.bytes().all(|b| (b' '..=b'~').contains(&b))
}

/// These characters mean something in the config of the voice server.
fn fits_voice_config(text: &str) -> bool {
    printable_ascii(text) && !text.contains(['"', '\\', ';'])
}

pub fn wifi_input(wifi: &WifiSettings) -> Result<Input, RouterError> {
    let name = &wifi.ssid;
    let tidy = name.trim() == name && !name.contains(char::is_control);
    check((1..=32).contains(&name.len()) && tidy, Field::WifiName)?;
    check(
        (8..=63).contains(&wifi.password.len()) && printable_ascii(&wifi.password),
        Field::WifiPassword,
    )?;
    check(
        wifi.channel.is_none_or(|c| (1..=13).contains(&c)),
        Field::Channel,
    )?;
    check(
        wifi.power_dbm.is_none_or(|p| (1..=30).contains(&p)),
        Field::Power,
    )?;
    Ok(Input::default()
        .with("ssid", name)
        .with("key", &wifi.password)
        .with("hidden", u8::from(wifi.hidden))
        .with(
            "channel",
            wifi.channel.map_or("auto".into(), |c| c.to_string()),
        )
        .with(
            "txpower",
            wifi.power_dbm.map_or(String::new(), |p| p.to_string()),
        )
        .with("legacy_rates", u8::from(wifi.slow_rates)))
}

/// The top entry on the voice server. Nobody can join it.
const ROOT: &str = "WiFiVC";

fn good_channels(names: &[String]) -> bool {
    let good = |name: &String| {
        (1..=20).contains(&name.chars().count())
            && name.trim() == name
            && !name.contains(char::is_control)
            && !name.contains(['"', '\\'])
            && name != ROOT
    };
    let twice = |(i, name): (usize, &String)| names[..i].contains(name);
    (1..=8).contains(&names.len()) && names.iter().all(good) && !names.iter().enumerate().any(twice)
}

pub fn voice_input(voice: &VoiceSettings) -> Result<Input, RouterError> {
    let good = |text: &str| (4..=64).contains(&text.len()) && fits_voice_config(text);
    check(good(&voice.password), Field::VoicePassword)?;
    check(good(&voice.admin_password), Field::AdminPassword)?;
    // Everybody who knows the group password would be an admin.
    check(voice.password != voice.admin_password, Field::AdminPassword)?;
    check((2..=50).contains(&voice.max_users), Field::MaxUsers)?;
    check(
        (48_000..=320_000).contains(&voice.max_bandwidth),
        Field::MaxBandwidth,
    )?;
    check(good_channels(&voice.channels), Field::ChannelName)?;
    Ok(Input::default()
        .with("password", &voice.password)
        .with("admin_password", &voice.admin_password)
        .with("max_users", voice.max_users)
        .with("max_bandwidth", voice.max_bandwidth)
        .with("channels", voice.channels.join("\t")))
}

pub fn prompt_input(prompt: &PromptSettings) -> Result<Input, RouterError> {
    let note = prompt.note.trim();
    check(
        note.chars().count() <= 200 && !note.contains(char::is_control),
        Field::Note,
    )?;
    let mode = match prompt.mode {
        PromptMode::Off => "off",
        PromptMode::EveryJoin => "every",
        PromptMode::Once => "once",
    };
    Ok(Input::default().with("mode", mode).with("note", note))
}

pub fn hub_input(url: Option<&str>, open: bool) -> Result<Input, RouterError> {
    let Some(url) = url else {
        return Ok(Input::default().with("url", "").with("open", "0"));
    };
    let address = url
        .trim_end_matches('/')
        .strip_prefix("http://")
        .and_then(|a| a.parse::<SocketAddrV4>().ok());
    match address.filter(|a| a.ip().is_private()) {
        Some(address) => Ok(Input::default()
            .with("url", format!("http://{address}"))
            .with("open", if open { "1" } else { "0" })),
        None => Err(RouterError::BadValue {
            field: Field::HubAddress,
        }),
    }
}

/// The answer of `/usr/bin/wifivc`.
pub struct Answer(Vec<(String, String)>);

impl Answer {
    pub fn read(output: &str) -> Result<Self, RouterError> {
        let mut lines: Vec<(String, String)> = output
            .lines()
            .filter_map(|l| l.split_once('='))
            .map(|(n, v)| (n.into(), v.into()))
            .collect();
        match lines.pop() {
            Some((name, _)) if name == "ok" => Ok(Self(lines)),
            Some((name, reason)) if name == "error" => Err(RouterError::Failed { reason }),
            _ => Err(RouterError::Failed {
                reason: "no clear answer".into(),
            }),
        }
    }

    pub fn all<'a>(&'a self, name: &'a str) -> impl Iterator<Item = &'a str> {
        self.0
            .iter()
            .filter(move |(n, _)| n == name)
            .map(|(_, v)| v.as_str())
    }

    /// Empty when the router did not say.
    pub fn text(&self, name: &str) -> String {
        self.all(name).next().unwrap_or_default().to_owned()
    }

    pub fn number<T: std::str::FromStr>(&self, name: &str) -> Option<T> {
        self.all(name).next()?.trim().parse().ok()
    }

    pub fn is_on(&self, name: &str) -> bool {
        self.text(name) == "1"
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn wifi() -> WifiSettings {
        WifiSettings {
            ssid: "WiFiVC 슬로프".into(),
            password: "test-wifi-key".into(),
            hidden: false,
            channel: Some(6),
            power_dbm: None,
            slow_rates: false,
        }
    }

    fn voice() -> VoiceSettings {
        VoiceSettings {
            password: "test-voice".into(),
            admin_password: "test-admin".into(),
            max_users: 12,
            max_bandwidth: 128_000,
            channels: vec!["Slope".into(), "리프트 A".into()],
        }
    }

    fn refused<T>(result: Result<T, RouterError>) -> Field {
        match result {
            Err(RouterError::BadValue { field }) => field,
            _ => panic!("accepted"),
        }
    }

    #[test]
    fn good_values_become_lines() {
        let text = String::from_utf8(wifi_input(&wifi()).unwrap().into_bytes()).unwrap();
        assert_eq!(
            text,
            "ssid=WiFiVC 슬로프\nkey=test-wifi-key\nhidden=0\nchannel=6\ntxpower=\nlegacy_rates=0\n"
        );
    }

    #[test]
    fn bad_wifi_values_never_reach_the_router() {
        for ssid in [
            "",
            " space",
            "two\nlines",
            &"x".repeat(33),
            &"슬".repeat(11),
        ] {
            assert_eq!(
                refused(wifi_input(&WifiSettings {
                    ssid: ssid.into(),
                    ..wifi()
                })),
                Field::WifiName,
                "{ssid:?}"
            );
        }
        for password in ["short", "with\nline break", "한글비밀번호", &"x".repeat(64)] {
            let bad = WifiSettings {
                password: password.into(),
                ..wifi()
            };
            assert_eq!(
                refused(wifi_input(&bad)),
                Field::WifiPassword,
                "{password:?}"
            );
        }
        assert_eq!(
            refused(wifi_input(&WifiSettings {
                channel: Some(14),
                ..wifi()
            })),
            Field::Channel
        );
        assert_eq!(
            refused(wifi_input(&WifiSettings {
                power_dbm: Some(0),
                ..wifi()
            })),
            Field::Power
        );
    }

    #[test]
    fn nothing_breaks_out_of_the_voice_config() {
        for password in [
            "abc",
            "a\";max_users=99",
            "back\\slash",
            "semi;colon",
            "new\nline",
        ] {
            let bad = VoiceSettings {
                password: password.into(),
                ..voice()
            };
            assert_eq!(
                refused(voice_input(&bad)),
                Field::VoicePassword,
                "{password:?}"
            );
        }
        let same = VoiceSettings {
            admin_password: voice().password,
            ..voice()
        };
        assert_eq!(refused(voice_input(&same)), Field::AdminPassword);
        assert_eq!(
            refused(voice_input(&VoiceSettings {
                max_users: 1,
                ..voice()
            })),
            Field::MaxUsers
        );
        assert_eq!(
            refused(voice_input(&VoiceSettings {
                max_bandwidth: 1,
                ..voice()
            })),
            Field::MaxBandwidth
        );
        for name in [
            "",
            " space",
            "a\"; noenter = true",
            "back\\slash",
            "tab\tbed",
            "new\nline",
            "WiFiVC",
            "Slope",
            &"x".repeat(21),
        ] {
            let bad = VoiceSettings {
                channels: vec!["Slope".into(), name.into()],
                ..voice()
            };
            assert_eq!(refused(voice_input(&bad)), Field::ChannelName, "{name:?}");
        }
        let none = VoiceSettings {
            channels: vec![],
            ..voice()
        };
        assert_eq!(refused(voice_input(&none)), Field::ChannelName);
        let good = String::from_utf8(voice_input(&voice()).unwrap().into_bytes()).unwrap();
        assert!(good.ends_with("channels=Slope\t리프트 A\n"), "{good}");
    }

    #[test]
    fn only_a_phone_on_this_wifi_can_be_the_hub() {
        for url in [
            "https://192.168.8.5:8080",
            "http://8.8.8.8:80",
            "http://192.168.8.5:8080/x",
            "http://a b:1",
            "slope.lan",
        ] {
            assert_eq!(
                refused(hub_input(Some(url), false)),
                Field::HubAddress,
                "{url}"
            );
        }
        let good = hub_input(Some("http://192.168.8.5:8080/"), true)
            .unwrap()
            .into_bytes();
        assert_eq!(good, b"url=http://192.168.8.5:8080\nopen=1\n");
    }

    #[test]
    fn answers_are_clear_or_errors() {
        let answer = Answer::read("load=0.5\ndevice=a\ndevice=b=c\nok=1\n").unwrap();
        assert_eq!(answer.number::<f32>("load"), Some(0.5));
        assert_eq!(answer.all("device").collect::<Vec<_>>(), ["a", "b=c"]);
        assert!(
            matches!(Answer::read("load=1\nerror=no internet\n"), Err(RouterError::Failed { reason }) if reason == "no internet")
        );
        assert!(Answer::read("").is_err());
    }
}
