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
}

impl HubMarker {
    /// For an address that came without the name of its host.
    pub fn unnamed(url: String) -> Self {
        let host = url.trim_start_matches("http://").into();
        Self { url, host }
    }
}

/// The private message that tells a rider where the page is.
pub fn hub_message(url: &str, host: &str) -> String {
    let (url, host) = (escape_html(url), escape_html(host));
    format!("WiFiVC page: <a href=\"{url}/\">{url}/</a> {HUB}{url};host={host}-->")
}

pub fn parse_hub(html: &str) -> Option<HubMarker> {
    let (_, rest) = html.split_once(HUB)?;
    let (body, _) = rest.split_once("-->")?;
    let (url, host) = body.split_once(";host=")?;
    Some(HubMarker {
        url: local_url(url)?,
        host: clean_name(host)?,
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
        let html = hub_message("http://192.168.8.23:8080", "Jacob");
        assert_eq!(
            parse_hub(&html),
            Some(HubMarker {
                url: "http://192.168.8.23:8080".into(),
                host: "Jacob".into()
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
            assert_eq!(parse_hub(&format!("{HUB}{url};host=x-->")), None, "{url}");
        }
        assert_eq!(parse_hub("hello"), None);
        assert_eq!(parse_hub(HUB), None);
    }
}
