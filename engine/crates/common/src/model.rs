//! The hub API: every type that crosses the network.
//!
//! `web/src/api/model.ts` mirrors this file by hand. Change both together.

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
    /// Sends the sound of another app on the host phone.
    Capturing,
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

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[cfg_attr(feature = "uniffi", derive(uniffi::Enum))]
#[serde(rename_all = "camelCase")]
pub enum ChatSource {
    Voice,
    Web,
    /// `from` started listening in a browser. Screens show this in their own
    /// language, the text is for plain Mumble apps.
    System,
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
    pub max_upload_mb: u32,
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

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerCommand {
    /// For `seek`.
    pub position_ms: Option<u64>,
    /// For `volume`, 0 to 100.
    pub volume: Option<u8>,
    /// For `mode`.
    pub shuffle: Option<bool>,
    pub repeat: Option<Repeat>,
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
    Queue {
        queue: Vec<QueueItem>,
    },
    Player {
        player: Player,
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
