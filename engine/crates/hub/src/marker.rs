//! Hidden notes inside Mumble text messages. Plain Mumble apps show only the
//! visible part; the WiFiVC app reads the rest.

use std::net::IpAddr;

use wifivc_common::text::{clean_name, escape_html};

const HUB: &str = "<!--wifivc-hub:v1;url=";
const BYE: &str = "<!--wifivc-bye-->";
/// Anybody can send this to get the hub address.
pub const ASK: &str = "!hub";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HubMarker {
    pub url: String,
    pub host: String,
    /// What the hub must prove, see `wifivc_common::proof`. Empty for an
    /// address that somebody has typed.
    pub id: Option<String>,
}

/// The private message that tells a rider where the page is.
pub fn hub_message(url: &str, host: &str, id: &str) -> String {
    let (url, host) = (escape_html(url), escape_html(host));
    format!("WiFiVC page: <a href=\"{url}/\">{url}/</a> {HUB}{url};id={id};host={host}-->")
}

pub fn parse_hub(html: &str) -> Option<HubMarker> {
    let (_, rest) = html.split_once(HUB)?;
    let (body, _) = rest.split_once("-->")?;
    let (url, rest) = body.split_once(";id=")?;
    let (id, host) = rest.split_once(";host=")?;
    if id.len() != 64 || !id.bytes().all(|b| b.is_ascii_hexdigit()) {
        return None;
    }
    Some(HubMarker {
        url: local_url(url)?,
        host: clean_name(host)?,
        id: Some(id.into()),
    })
}

/// Checks the address of a hub. Only plain addresses on a local network count,
/// so nobody can lead the app to a place on the internet.
pub fn local_url(url: &str) -> Option<String> {
    let address = url.trim_end_matches('/').strip_prefix("http://")?;
    let (ip, port) = address.rsplit_once(':')?;
    let port: u16 = port.parse().ok()?;
    let IpAddr::V4(ip) = ip.parse().ok()? else {
        return None;
    };
    let local = ip.is_private() || ip.is_loopback() || ip.is_link_local();
    (local && port != 0).then(|| format!("http://{ip}:{port}"))
}

/// Sent right before a rider leaves on purpose.
pub fn goodbye() -> &'static str {
    BYE
}

pub fn is_goodbye(html: &str) -> bool {
    html.contains(BYE)
}

#[cfg(test)]
mod tests {
    use super::*;
    use wifivc_common::text::html_to_text;

    #[test]
    fn round_trip() {
        let id = "1f".repeat(32);
        let html = hub_message("http://192.168.8.23:8080", "Jacob", &id);
        assert_eq!(
            parse_hub(&html),
            Some(HubMarker {
                url: "http://192.168.8.23:8080".into(),
                host: "Jacob".into(),
                id: Some(id),
            })
        );
        assert_eq!(
            html_to_text(&html),
            "WiFiVC page: http://192.168.8.23:8080/"
        );
    }

    #[test]
    fn refuses_other_places() {
        for url in [
            "http://8.8.8.8:80",
            "https://192.168.8.23:8080",
            "http://example.com:80",
            "http://192.168.8.23:8080@evil.com:80",
            "http://192.168.8.23",
            "http://192.168.8.23:0",
        ] {
            let html = hub_message(url, "x", &"1f".repeat(32));
            assert_eq!(parse_hub(&html), None, "{url}");
        }
        for id in ["", "1f", &"xy".repeat(32)] {
            let html = hub_message("http://192.168.8.23:80", "x", id);
            assert_eq!(parse_hub(&html), None, "{id}");
        }
        assert_eq!(parse_hub("hello"), None);
        assert_eq!(parse_hub(HUB), None);
    }
}
