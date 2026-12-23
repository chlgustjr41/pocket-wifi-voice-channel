//! Words with a slash that people write into the chat. They work in every chat, so an
//! iPhone with a plain Mumble app can use them too.

use std::time::Duration;

use wifivc_common::model::{OtherApp, Player, PlayerStatus};

/// The same question twice gets one answer, because everybody reads along.
pub const ONE_ANSWER_WITHIN: Duration = Duration::from_secs(3);
/// Longer words with a slash are paths or jokes, not a command with a mistake in it.
const LONGEST_WORD: usize = 16;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Command {
    Go,
    Goal,
    /// Throws the run away that is under way.
    Cancel,
    Rank,
    Help,
    CurrentTrack,
    NextTrack,
    /// One word with a slash that is none of these.
    Unknown,
}

/// The command, and whether somebody has written it in Korean. A plain "go" is just chat.
pub fn parse(text: &str) -> Option<(Command, bool)> {
    let bare = text.trim().trim_end_matches(['!', '.', '~']).trim_end();
    let word = bare.strip_prefix('/')?.to_lowercase();
    Some(match word.as_str() {
        "go" => (Command::Go, false),
        "goal" => (Command::Goal, false),
        "cancel" => (Command::Cancel, false),
        "rank" => (Command::Rank, false),
        "help" => (Command::Help, false),
        "currenttrack" => (Command::CurrentTrack, false),
        "nexttrack" => (Command::NextTrack, false),
        "출발" => (Command::Go, true),
        "도착" => (Command::Goal, true),
        "취소" => (Command::Cancel, true),
        "순위" => (Command::Rank, true),
        "도움말" => (Command::Help, true),
        "현재곡" => (Command::CurrentTrack, true),
        "다음곡" => (Command::NextTrack, true),
        _ => {
            let is_word = !word.is_empty() && word.chars().all(char::is_alphabetic);
            if !is_word || word.chars().count() > LONGEST_WORD {
                return None;
            }
            (Command::Unknown, !word.is_ascii())
        }
    })
}

/// An answer: the first line is the title, an empty line begins a new part. One fact in each
/// line, so that it is easy to read on a phone.
pub fn card(title: &str, parts: &[Vec<String>]) -> String {
    let mut text = title.to_string();
    let mut first = true;
    for part in parts.iter().filter(|part| !part.is_empty()) {
        // The first part belongs to the title.
        text += if first { "\n" } else { "\n\n" };
        text += &part.join("\n");
        first = false;
    }
    text
}

pub fn help(korean: bool) -> String {
    let (title, race, music) = if korean {
        (
            "명령어",
            [
                "/출발 – 지금 출발",
                "/도착 – 도착했어요",
                "/취소 – 이번 기록 취소",
                "/순위 – 현재 순위",
            ],
            ["/현재곡 – 지금 나오는 곡", "/다음곡 – 다음 곡으로"],
        )
    } else {
        (
            "Commands",
            [
                "/go – you start",
                "/goal – you are down",
                "/cancel – no time for this run",
                "/rank – the ranking",
            ],
            ["/currentTrack – this song", "/nextTrack – skip this song"],
        )
    };
    card(
        title,
        &[
            race.map(String::from).to_vec(),
            music.map(String::from).to_vec(),
        ],
    )
}

pub fn unknown(korean: bool) -> String {
    let (title, line) = if korean {
        ("없는 명령어예요", "/도움말을 쓰면 모두 볼 수 있어요.")
    } else {
        ("Unknown command", "Write /help to see them all.")
    };
    card(title, &[vec![line.into()]])
}

/// The song and where it is. `since` is how long ago `player` was true.
pub fn current_track(
    player: &Player,
    app: Option<&OtherApp>,
    since: Duration,
    korean: bool,
) -> String {
    let Some(item) = &player.item else {
        return nothing_plays(app, korean);
    };
    let track = &item.track;
    let is_playing = player.status == PlayerStatus::Playing;
    let title = match (korean, is_playing) {
        (true, true) => "지금 나오는 곡",
        (true, false) => "일시 정지한 곡",
        (false, true) => "Now playing",
        (false, false) => "Paused",
    };
    let artist = track.artist.clone().filter(|a| !a.trim().is_empty());
    let mut song = vec![track.title.clone()];
    song.extend(artist);
    if track.duration_ms > 0 {
        let moved = if is_playing {
            since.as_millis() as u64
        } else {
            0
        };
        let position = (player.position_ms + moved).min(track.duration_ms);
        song.push(format!(
            "{} / {}",
            minutes(position),
            minutes(track.duration_ms)
        ));
    }
    card(title, &[song])
}

fn nothing_plays(app: Option<&OtherApp>, korean: bool) -> String {
    let unknown = app.is_some();
    let (title, line) = match (korean, unknown) {
        (true, true) => ("곡을 알 수 없어요", "호스트의 다른 앱에서 소리가 나와요."),
        (true, false) => (
            "나오는 곡이 없어요",
            "호스트가 앱의 음악 탭에서 틀 수 있어요.",
        ),
        (false, true) => (
            "Unknown song",
            "The sound comes from another app of the host.",
        ),
        (false, false) => ("Nothing is playing", "The host can start music in the app."),
    };
    card(title, &[vec![line.into()]])
}

pub enum Skip {
    Done {
        skipped: String,
    },
    NotAllowed,
    /// Nothing plays, or nobody can control the app that plays.
    Impossible,
}

pub fn next_track(skip: &Skip, korean: bool) -> String {
    let (title, line) = match (skip, korean) {
        (Skip::Done { skipped }, true) => ("다음 곡으로 넘겼어요", format!("넘긴 곡: {skipped}")),
        (Skip::Done { skipped }, false) => ("Next song", format!("Skipped: {skipped}")),
        (Skip::NotAllowed, true) => (
            "호스트만 넘길 수 있어요",
            "웹 페이지에서 투표할 수 있어요.".into(),
        ),
        (Skip::NotAllowed, false) => (
            "Only the host can skip",
            "You can vote on the web page.".into(),
        ),
        (Skip::Impossible, true) => (
            "넘길 곡이 없어요",
            "나오는 곡이 없거나 바꿀 수 없어요.".into(),
        ),
        (Skip::Impossible, false) => ("Cannot skip", "No song plays that I can change.".into()),
    };
    card(title, &[vec![line]])
}

/// For example "3:07".
fn minutes(ms: u64) -> String {
    format!("{}:{:02}", ms / 60_000, ms / 1000 % 60)
}

#[cfg(test)]
mod tests {
    use wifivc_common::model::{QueueItem, Track};

    use super::*;

    #[test]
    fn only_one_word_with_a_slash_is_a_command() {
        assert_eq!(parse(" /Go! "), Some((Command::Go, false)));
        assert_eq!(parse("/cancel"), Some((Command::Cancel, false)));
        assert_eq!(parse("/취소"), Some((Command::Cancel, true)));
        assert_eq!(parse("/GOAL"), Some((Command::Goal, false)));
        assert_eq!(parse("/도착!!"), Some((Command::Goal, true)));
        assert_eq!(parse("/currentTrack"), Some((Command::CurrentTrack, false)));
        assert_eq!(parse("/다음곡"), Some((Command::NextTrack, true)));
        assert_eq!(parse("/goals"), Some((Command::Unknown, false)));
        for text in [
            "go",
            "goal",
            "출발",
            "let's /go",
            "/go home",
            "",
            "/",
            "//",
            "/usr/bin",
            "/1",
        ] {
            assert_eq!(parse(text), None, "{text}");
        }
        // The hub must not answer itself.
        assert_eq!(parse(&help(false)), None);
        assert_eq!(parse(&unknown(true)), None);
    }

    #[test]
    fn every_fact_has_its_own_line() {
        let track = Track {
            id: "t".into(),
            title: "Powder Day".into(),
            artist: Some("Aurora".into()),
            duration_ms: 200_000,
            uploaded: false,
        };
        let mut player = Player {
            status: PlayerStatus::Playing,
            item: Some(QueueItem {
                id: 1,
                track,
                added_by: "Mina".into(),
                added_by_id: "w".into(),
            }),
            position_ms: 61_000,
            ..Player::default()
        };
        let ago = Duration::from_secs(6);
        assert_eq!(
            current_track(&player, None, ago, false),
            "Now playing\nPowder Day\nAurora\n1:07 / 3:20"
        );
        player.status = PlayerStatus::Paused;
        assert!(current_track(&player, None, ago, false).starts_with("Paused\n"));
        assert!(current_track(&player, None, ago, true).ends_with("\n1:01 / 3:20"));
        player.item = None;
        assert!(current_track(&player, None, ago, false).starts_with("Nothing is playing\n"));
        // Phones cut lines that are longer than this.
        for text in [help(false), help(true)] {
            assert!(
                text.lines().all(|line| line.chars().count() <= 32),
                "{text}"
            );
        }
    }
}
