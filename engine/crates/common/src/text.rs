//! Cleaning of text that comes from other people.

pub const MAX_CHAT_CHARS: usize = 500;
pub const MAX_NAME_CHARS: usize = 20;
/// Longer messages are cut before any work is spent on them. Some desktop
/// clients send whole pictures as text.
const MAX_HTML_BYTES: usize = 16 * 1024;
/// The longest code is something like `&#x1f600;`.
const MAX_CODE_BYTES: usize = 10;

/// Turns a Mumble message, which may be HTML, into plain text.
pub fn html_to_text(html: &str) -> String {
    let mut out = String::with_capacity(html.len());
    let mut end = html.len().min(MAX_HTML_BYTES);
    while !html.is_char_boundary(end) {
        end -= 1;
    }
    let mut rest = &html[..end];
    while let Some(start) = rest.find('<') {
        out.push_str(&rest[..start]);
        let tag = &rest[start..];
        let end = if tag.starts_with("<!--") {
            tag.find("-->").map(|i| i + 3)
        } else {
            tag.find('>').map(|i| i + 1)
        };
        let Some(end) = end else {
            // An unfinished tag: nobody types that by accident.
            rest = "";
            break;
        };
        let name = tag[1..end].trim_start_matches('/').to_ascii_lowercase();
        if ["br", "p>", "p ", "div", "li"]
            .iter()
            .any(|t| name.starts_with(t))
        {
            out.push('\n');
        }
        rest = &tag[end..];
    }
    out.push_str(rest);
    clean(&unescape(&out), MAX_CHAT_CHARS)
}

/// Makes text safe to send to Mumble clients, which show HTML.
pub fn escape_html(text: &str) -> String {
    text.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

/// Removes control characters and trims. Keeps single line breaks.
pub fn clean(text: &str, max_chars: usize) -> String {
    let mut out = String::new();
    let mut breaks = 0;
    for c in text.trim().chars() {
        match c {
            '\n' => breaks += 1,
            c if c.is_control() || is_invisible(c) => {}
            c => {
                if breaks > 0 {
                    out.push('\n');
                    breaks = 0;
                }
                out.push(c);
            }
        }
    }
    out.chars()
        .take(max_chars)
        .collect::<String>()
        .trim_end()
        .to_string()
}

/// A rider name that works in the app, on the page and on every voice server:
/// letters of any language, digits, space, `-` and `_`.
pub fn clean_name(name: &str) -> Option<String> {
    let allowed = |c: &char| c.is_alphanumeric() || matches!(c, ' ' | '-' | '_');
    let name: String = name.chars().filter(allowed).collect();
    let name = name.split_whitespace().collect::<Vec<_>>().join(" ");
    let name: String = name.chars().take(MAX_NAME_CHARS).collect();
    let name = name.trim().to_string();
    (!name.is_empty()).then_some(name)
}

/// Direction marks and similar, which could make a text look like another one.
fn is_invisible(c: char) -> bool {
    matches!(c, '\u{200b}'..='\u{200f}' | '\u{202a}'..='\u{202e}' | '\u{2060}'..='\u{2069}' | '\u{feff}')
}

fn unescape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(start) = rest.find('&') {
        out.push_str(&rest[..start]);
        rest = &rest[start..];
        let code_end = rest.bytes().take(MAX_CODE_BYTES).position(|b| b == b';');
        let known = code_end.and_then(|end| {
            let c = match &rest[1..end] {
                "amp" => '&',
                "lt" => '<',
                "gt" => '>',
                "quot" => '"',
                "apos" => '\'',
                "nbsp" => ' ',
                code => {
                    let code = code.strip_prefix('#')?;
                    let number = match code.strip_prefix(['x', 'X']) {
                        Some(hex) => u32::from_str_radix(hex, 16).ok()?,
                        None => code.parse().ok()?,
                    };
                    char::from_u32(number)?
                }
            };
            Some((c, end + 1))
        });
        match known {
            Some((c, len)) => {
                out.push(c);
                rest = &rest[len..];
            }
            None => {
                out.push('&');
                rest = &rest[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn html_becomes_text() {
        assert_eq!(html_to_text("<b>Hi</b> there"), "Hi there");
        assert_eq!(html_to_text("a<br/>b<p>c</p>"), "a\nb\nc");
        assert_eq!(
            html_to_text("1 &lt; 2 &amp; 3 &#39;x&#x27;"),
            "1 < 2 & 3 'x'"
        );
        assert_eq!(html_to_text("<script>alert(1)</script>"), "alert(1)");
        assert_eq!(html_to_text("link <!-- hidden <b> --> end"), "link  end");
        assert_eq!(html_to_text("broken <img src="), "broken");
        assert_eq!(html_to_text("a & b &unknown; c"), "a & b &unknown; c");
    }

    #[test]
    fn escaping_survives_the_round_trip() {
        let nasty = r#"<img src=x onerror="alert(1)"> & more"#;
        assert!(!escape_html(nasty).contains('<'));
        assert_eq!(html_to_text(&escape_html(nasty)), nasty);
    }

    #[test]
    fn huge_messages_cost_little() {
        let start = std::time::Instant::now();
        for nasty in [
            "&".repeat(5_000_000),
            "<".repeat(5_000_000),
            "<a>&#".repeat(1_000_000),
        ] {
            assert!(html_to_text(&nasty).chars().count() <= MAX_CHAT_CHARS);
        }
        assert!(html_to_text(&"한".repeat(50_000)).starts_with('한'));
        assert!(
            start.elapsed().as_millis() < 500,
            "took {:?}",
            start.elapsed()
        );
    }

    #[test]
    fn text_is_cleaned() {
        assert_eq!(clean("  a\u{0}b\n\n\n\nc\u{202e}d ", 100), "ab\ncd");
        assert_eq!(clean("한국어입니다", 3), "한국어");
    }

    #[test]
    fn names_are_cleaned() {
        assert_eq!(clean_name("  Mina   Kim "), Some("Mina Kim".into()));
        assert_eq!(clean_name("민아"), Some("민아".into()));
        assert_eq!(clean_name("<b>Al/ex</b>"), Some("bAlexb".into()));
        assert_eq!(clean_name("!!!"), None);
        assert_eq!(clean_name(&"x".repeat(50)).unwrap().len(), MAX_NAME_CHARS);
    }
}
