//! The hub API: every type that crosses the network, and what the parts of the
//! engine share about the music.
//!
//! `web/src/api/model.ts` mirrors the network types by hand. Change both
//! together.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum Role {
    /// No PIN: sees names and the current song.
    Guest,
    /// Knows the group PIN.
    Member,
    /// The phone that runs the hub.
    Host,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum MemberKind {
    /// Uses the WiFiVC Android app.
    App,
    /// Uses another Mumble app, for example on an iPhone.
    Mumble,
    /// Plays the music.
    Dj,
    /// Only has the web page open.
    Web,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct Member {
    /// `m:<session>` for voice users, `w:<hash>` for web-only visitors.
    /// `You::id` always has the second form.
    pub id: String,
    pub kind: MemberKind,
    pub name: String,
    pub channel_id: Option<u32>,
    pub talking: bool,
    pub muted: bool,
    pub deafened: bool,
    pub is_host: bool,
    /// Hears the channel through the browser.
    pub listening: bool,
    /// Percent. Only known for app riders.
    pub battery: Option<u8>,
    pub signal_dbm: Option<i32>,
    /// The heartbeat is missing: the rider may be out of range.
    pub at_risk: bool,
    /// Only the hub knows this.
    pub run: RunState,
    /// When the run began, in Unix milliseconds, while [`RunState::Running`].
    #[serde(default)]
    pub run_since: Option<u64>,
}

impl Member {
    /// A muted microphone sends nothing, whatever the last packets have said.
    pub fn quiet_when_muted(mut self) -> Self {
        self.talking &= !(self.muted || self.deafened);
        self
    }
}

/// How long the hub keeps the chat.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum ChatKeep {
    /// Until the host clears it.
    #[default]
    Always,
    /// Each message goes after 24 hours.
    Day,
    /// Until the host stops. The next session starts empty.
    Session,
}

/// Where somebody is between the top and the bottom, from their own words.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum RunState {
    #[default]
    None,
    /// Has written "/go".
    Running,
    /// Has written "/goal".
    Down,
}

/// What the host does for a rider who cannot write now.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
pub enum RunMark {
    Go,
    Goal,
    /// Forgets the run, for example after a wrong touch.
    Cancel,
}

/// One leaderboard: of the race that is on now, or an older one.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct Race {
    /// When it began, in Unix milliseconds. No two leaderboards have the same.
    #[serde(default)]
    pub id: u64,
    /// The name of the slope.
    #[serde(default)]
    pub slope: Option<String>,
    pub course_m: Option<u32>,
    /// The best run of each rider, the fastest first.
    pub ranking: Vec<RaceResult>,
    /// Every run of everybody, the oldest first.
    #[serde(default)]
    pub tries: Vec<RaceTry>,
}

impl Race {
    /// Guests may see the ranking of now, but not when who was on the slope.
    pub fn for_guests(&self) -> Self {
        Self {
            tries: Vec::new(),
            ..self.clone()
        }
    }
}

/// One run from "/go" to "/goal".
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct RaceTry {
    pub name: String,
    pub ms: u64,
    pub kmh: Option<u32>,
    /// When it ended, in Unix milliseconds.
    pub at: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct RaceResult {
    pub name: String,
    pub best_ms: u64,
    pub runs: u32,
    /// The average of the best run, when the length of the course is known.
    pub kmh: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct Channel {
    pub id: u32,
    pub parent_id: Option<u32>,
    pub name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct Track {
    pub id: String,
    pub title: String,
    pub artist: Option<String>,
    pub duration_ms: u64,
    /// Sent by a member, not from the host's folders.
    pub uploaded: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct QueueItem {
    pub id: u64,
    pub track: Track,
    pub added_by: String,
    /// Compare with `You::id` to know whether you may remove it.
    pub added_by_id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum PlayerStatus {
    #[default]
    Idle,
    Playing,
    Paused,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum Repeat {
    #[default]
    Off,
    All,
    One,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct Player {
    pub status: PlayerStatus,
    pub item: Option<QueueItem>,
    /// At the moment of sending. Count on from here while playing.
    pub position_ms: u64,
    /// 0 to 100.
    pub volume: u8,
    pub shuffle: bool,
    pub repeat: Repeat,
    pub skip_votes: u32,
    pub skip_votes_needed: u32,
}

/// One song in the playlist of another app.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct AppSong {
    /// Only the other app knows what it means.
    pub id: String,
    pub title: String,
    pub artist: Option<String>,
}

/// Another app on the host phone that plays instead of the queue.
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct OtherApp {
    /// `None` when only its sound is known. Then nobody can control it.
    pub name: Option<String>,
    pub can_seek: bool,
    /// What the app tells about its playlist, which may be nothing. Each of
    /// these songs can be chosen.
    pub playlist: Vec<AppSong>,
    /// The song in `playlist` that plays now.
    pub current: Option<String>,
}

impl OtherApp {
    /// Guests may see what plays now, but not which songs the host has.
    pub fn for_guests(&self) -> Self {
        Self {
            name: self.name.clone(),
            can_seek: self.can_seek,
            playlist: Vec::new(),
            current: None,
        }
    }
}

/// What another app plays, as Android tells it. Stays on the host phone.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
pub struct AppPlayer {
    pub app: OtherApp,
    pub playing: bool,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub duration_ms: u64,
    pub position_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum ChatSource {
    Voice,
    Web,
    /// `from` started listening in a browser. Screens show this in their own
    /// language, the text is for plain Mumble apps.
    System,
    /// The rules and the results of a race, ready to show. The first line is the title.
    Race,
    /// The answer to a command like "/help", in the same form.
    Info,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct ChatMessage {
    pub id: u64,
    /// Milliseconds since 1970.
    pub at: u64,
    pub from: String,
    /// Always plain text.
    pub text: String,
    pub source: ChatSource,
}

const fn yes() -> bool {
    true
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HubInfo {
    pub host_name: String,
    pub version: String,
    /// `http://<phone>:<port>`
    pub url: String,
    /// The address people can type, for example `http://slope.lan/`.
    pub short_url: Option<String>,
    pub voice_address: String,
    pub voice_port: u16,
    /// The host is connected to the voice server.
    pub online: bool,
    pub app_download: bool,
    /// Without it everybody on the Wi-Fi is a member.
    #[serde(default = "yes")]
    pub needs_pin: bool,
    pub max_upload_mb: u32,
    /// Members may use the player like the host, except for the volume.
    pub riders_control: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct You {
    pub id: String,
    pub name: String,
    pub role: Role,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HubState {
    pub hub: HubInfo,
    pub you: You,
    pub channels: Vec<Channel>,
    pub members: Vec<Member>,
    pub player: Player,
    pub queue: Vec<QueueItem>,
    /// `None` while the queue plays.
    pub app: Option<OtherApp>,
    pub race: Option<Race>,
    /// The leaderboards before this one, the newest first.
    #[serde(default)]
    pub races: Vec<Race>,
    /// The clock of the host in Unix milliseconds. Phones without the Internet can differ.
    #[serde(default)]
    pub now: u64,
}

// Requests and answers.

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub enum ClientKind {
    App,
    Web,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SessionRequest {
    pub name: String,
    pub pin: Option<String>,
    pub client: ClientKind,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SessionResponse {
    pub token: String,
    pub you: You,
}

/// What a member needs to connect a Mumble app.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct VoiceServer {
    pub address: String,
    pub port: u16,
    pub password: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ChatRequest {
    pub text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct ChatPage {
    /// Oldest first.
    pub messages: Vec<ChatMessage>,
    pub has_more: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Record))]
#[serde(rename_all = "camelCase")]
pub struct LibraryPage {
    pub tracks: Vec<Track>,
    pub total: u32,
    pub page: u32,
    pub page_size: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AddToQueue {
    pub track_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MoveInQueue {
    pub id: u64,
    /// The new place, counted from 0.
    pub to: u32,
}

/// What people can do with the music. `POST /api/player/{action}` carries it as
/// a name and a `PlayerCommand`.
#[derive(Debug, Clone, PartialEq, Eq)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
pub enum PlayerAction {
    Play,
    Pause,
    Next,
    Previous,
    Seek {
        position_ms: u64,
    },
    /// Plays this song from the playlist of another app.
    Jump {
        song: String,
    },
    /// 0 to 100.
    Volume {
        percent: u8,
    },
    Shuffle {
        on: bool,
    },
    Repeat {
        mode: Repeat,
    },
}

/// The values that some actions need.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerCommand {
    /// For `seek`.
    pub position_ms: Option<u64>,
    /// For `jump`.
    pub song: Option<String>,
    /// For `volume`.
    pub volume: Option<u8>,
    /// For `shuffle`.
    pub shuffle: Option<bool>,
    /// For `repeat`.
    pub repeat: Option<Repeat>,
}

impl PlayerAction {
    pub fn parse(name: &str, command: PlayerCommand) -> Result<Self, ErrorCode> {
        let missing = ErrorCode::BadRequest;
        Ok(match name {
            "play" => Self::Play,
            "pause" => Self::Pause,
            "next" => Self::Next,
            "prev" => Self::Previous,
            "seek" => Self::Seek {
                position_ms: command.position_ms.ok_or(missing)?,
            },
            "jump" => Self::Jump {
                song: command.song.ok_or(missing)?,
            },
            "volume" => Self::Volume {
                percent: command.volume.ok_or(missing)?,
            },
            "shuffle" => Self::Shuffle {
                on: command.shuffle.ok_or(missing)?,
            },
            "repeat" => Self::Repeat {
                mode: command.repeat.ok_or(missing)?,
            },
            _ => return Err(ErrorCode::NotFound),
        })
    }

    /// The other direction of `parse`.
    pub fn into_request(self) -> (&'static str, PlayerCommand) {
        let mut command = PlayerCommand::default();
        let name = match self {
            Self::Play => "play",
            Self::Pause => "pause",
            Self::Next => "next",
            Self::Previous => "prev",
            Self::Seek { position_ms } => {
                command.position_ms = Some(position_ms);
                "seek"
            }
            Self::Jump { song } => {
                command.song = Some(song);
                "jump"
            }
            Self::Volume { percent } => {
                command.volume = Some(percent);
                "volume"
            }
            Self::Shuffle { on } => {
                command.shuffle = Some(on);
                "shuffle"
            }
            Self::Repeat { mode } => {
                command.repeat = Some(mode);
                "repeat"
            }
        };
        (name, command)
    }
}

/// The public key of the host phone and its signature. See `proof`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HubIdentity {
    pub key: String,
    pub proof: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Telemetry {
    pub battery: Option<u8>,
    pub signal_dbm: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ApiError {
    pub code: ErrorCode,
    pub message: String,
}

/// Stable names. The page and the app translate these, not `message`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum ErrorCode {
    BadRequest,
    /// No session, or it has ended. Ask for a new one.
    Unauthorized,
    /// Your role may not do this.
    Forbidden,
    NotFound,
    WrongPin,
    /// Another person, or the host, uses this name.
    NameTaken,
    /// The host removed this person a short while ago.
    Removed,
    /// Too many wrong PINs. Wait a minute.
    Blocked,
    RateLimited,
    TooLarge,
    NotAudio,
    StorageFull,
    QueueFull,
    /// The host is not connected to the voice server.
    Offline,
    Internal,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum RangeChange {
    /// Vanished without saying goodbye.
    Left,
    AtRisk,
    Back,
}

/// WebSocket, server to client: one JSON object per text frame.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum ServerEvent {
    /// The answer to `hello`, and again after anything large changed.
    State {
        state: Box<HubState>,
    },
    /// The full list. Replaces the old one.
    Members {
        members: Vec<Member>,
    },
    /// The ids of everybody who talks right now. Comes often.
    Talk {
        talking: Vec<String>,
    },
    /// Not sent to guests.
    Chat {
        message: ChatMessage,
    },
    /// Not sent to guests. All messages up to this id are deleted.
    ChatRemoved {
        until: u64,
    },
    Queue {
        queue: Vec<QueueItem>,
    },
    Player {
        player: Player,
    },
    App {
        app: Option<OtherApp>,
    },
    Race {
        race: Option<Race>,
    },
    /// The older leaderboards. Replaces the old list.
    Races {
        races: Vec<Race>,
    },
    Range {
        name: String,
        change: RangeChange,
    },
    /// Another phone is the host now.
    HubMoved {
        url: String,
        host: String,
        /// See `proof`. Empty when the host has typed the address.
        id: Option<String>,
    },
    /// The listening limit is reached, or you may not listen.
    ListenRefused {
        code: ErrorCode,
    },
    Pong,
}

/// WebSocket, client to server.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "camelCase")]
pub enum ClientEvent {
    /// Must be the first message, within five seconds.
    Hello { token: String },
    /// Every five seconds.
    Ping,
    /// Starts or stops the sound frames.
    Listen { voice: bool, music: bool },
}

/// Sound frames are binary: bus (1 byte), sequence number (4 bytes, little
/// endian), then 20 ms of 16 bit little endian mono samples.
pub const BUS_VOICE: u8 = 1;
pub const BUS_MUSIC: u8 = 2;
pub const VOICE_RATE: u32 = 16_000;
pub const MUSIC_RATE: u32 = 32_000;

/// WebSocket close code for a bad or missing token.
pub const CLOSE_UNAUTHORIZED: u16 = 4401;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn player_actions_survive_the_way_to_the_hub() {
        for action in [
            PlayerAction::Play,
            PlayerAction::Pause,
            PlayerAction::Next,
            PlayerAction::Previous,
            PlayerAction::Seek { position_ms: 5 },
            PlayerAction::Jump { song: "7".into() },
            PlayerAction::Volume { percent: 40 },
            PlayerAction::Shuffle { on: true },
            PlayerAction::Repeat { mode: Repeat::One },
        ] {
            let (name, command) = action.clone().into_request();
            assert_eq!(PlayerAction::parse(name, command), Ok(action));
        }
        let parse = |name| PlayerAction::parse(name, PlayerCommand::default());
        assert_eq!(parse("jump"), Err(ErrorCode::BadRequest));
        assert_eq!(parse("explode"), Err(ErrorCode::NotFound));
    }
}
