//! The types that cross into Kotlin.

use wifivc_common::model::{
    Channel, ChatKeep, ChatMessage, ErrorCode, Member, OtherApp, Player, PlayerAction, QueueItem,
    Race, RangeChange, Role,
};

use crate::signal::SignalLevel;

/// Where and how to connect.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServerProfile {
    pub host: String,
    pub port: u16,
    pub name: String,
    pub password: String,
    /// Only on the host phone. Lets it remove people.
    pub admin_password: Option<String>,
    /// The certificate that was seen first. `None` accepts and reports any.
    pub fingerprint: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum Link {
    Offline,
    Connecting,
    Connected,
    /// Lost or unreachable. It tries again by itself.
    Waiting,
    /// It does not try again until the user does something.
    Failed {
        problem: LinkProblem,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum LinkProblem {
    WrongPassword,
    NameInUse,
    NameRefused,
    /// Somebody may be pretending to be the server.
    CertificateChanged {
        seen: String,
    },
    Kicked {
        reason: String,
    },
    Refused {
        reason: String,
    },
    /// No answer for some minutes. It goes on when the Wi-Fi comes back.
    NoAnswer,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TalkMode {
    /// Talk while the key is down.
    Hold,
    /// Press to start, press again to stop.
    Tap,
    /// Talk when the voice is loud enough.
    Voice,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct TalkSettings {
    pub mode: TalkMode,
    /// For `Voice`: the level that opens the microphone, in dB below full scale.
    pub threshold_db: f32,
    /// For `Voice`: keeps the microphone open this long after the last word.
    pub hold_ms: u32,
    /// For `Tap`: stops by itself after this time.
    pub tap_limit_s: u32,
    pub bitrate: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct HubView {
    pub host_name: String,
    pub url: String,
    pub short_url: Option<String>,
    /// This phone runs the hub.
    pub is_mine: bool,
    /// `None` while the hub cannot be reached.
    pub role: Option<Role>,
    /// Compare with `QueueItem::added_by_id` to find your own songs.
    pub my_id: Option<String>,
    /// Members may use the player, except for the volume.
    pub riders_control: bool,
}

/// Everything the screens show. Sent whole after each change.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RoomState {
    pub link: Link,
    pub fingerprint: Option<String>,
    pub my_id: Option<String>,
    pub channel_id: Option<u32>,
    pub channels: Vec<Channel>,
    pub members: Vec<Member>,
    /// This phone is sending sound right now.
    pub talking: bool,
    /// The app should keep the microphone running.
    pub mic_wanted: bool,
    pub muted: bool,
    pub deafened: bool,
    pub hub: Option<HubView>,
    pub player: Option<Player>,
    pub queue: Vec<QueueItem>,
    /// The app on the host phone that plays instead of the queue.
    pub app: Option<OtherApp>,
    /// The race that is on now.
    pub race: Option<Race>,
    /// The leaderboards before this one, the newest first.
    pub races: Vec<Race>,
    pub signal: SignalLevel,
}

/// Something that just happened and may need a sound, a word or a vibration.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum Notice {
    /// First visit: remember this certificate.
    NewServer {
        fingerprint: String,
    },
    Connected,
    Reconnected,
    ConnectionLost,
    TalkStarted,
    TalkStopped,
    /// `Tap` mode switched itself off.
    TalkTimedOut,
    /// The talk key was pressed, but nobody can hear it.
    TalkRefused,
    Rider {
        name: String,
        change: RangeChange,
    },
    Signal {
        level: SignalLevel,
    },
    HubFound {
        host_name: String,
    },
    PinNeeded {
        host_name: String,
        hub_id: String,
    },
    PinWrong {
        host_name: String,
        hub_id: String,
    },
    /// The hub refuses this rider, for example because of the name.
    HubRefused {
        code: ErrorCode,
    },
    /// Another phone has started a hub while this one has one already.
    OtherHost {
        host_name: String,
        url: String,
    },
    /// Only this phone sees it. Private texts never go to the hub.
    PrivateText {
        name: String,
        text: String,
    },
    MusicFailed {
        title: String,
    },
    /// The voice server allows less than the music wants.
    MusicLimited {
        bitrate: u32,
    },
    Denied {
        reason: String,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct HubLimits {
    pub max_upload_mb: u32,
    pub max_uploads_total_mb: u32,
    pub max_listeners: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct MusicSettings {
    pub bitrate: u32,
    /// Make music quieter while people talk.
    pub duck: bool,
    /// Percent of the normal level while people talk.
    pub duck_percent: u8,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct HostSettings {
    pub name: String,
    /// Four digits, or empty when everybody on the Wi-Fi may come in.
    pub pin: String,
    /// The Wi-Fi address of this phone. The hub answers only there.
    pub bind: String,
    /// What iPhone riders type into their voice app.
    pub voice_address: String,
    pub voice_port: u16,
    pub voice_password: String,
    pub short_url: Option<String>,
    /// The installed app file, for the download button of the page.
    pub app_file: Option<String>,
    pub limits: HubLimits,
    pub music: MusicSettings,
    /// Members may use the player, except for the volume.
    pub riders_control: bool,
    pub chat_keep: ChatKeep,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct HostStatus {
    pub url: String,
    pub songs: u32,
    pub listeners: u32,
    /// The DJ is on the voice server.
    pub dj_online: bool,
    pub music_bitrate: u32,
    /// What the voice server allows per person, in bits per second.
    pub server_limit: u32,
    pub missed_frames: u32,
    pub load_percent: u32,
}

/// One file in a music folder of the phone.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct MusicFile {
    pub location: String,
    pub file_name: String,
    pub size: u64,
    pub modified: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct ScanResult {
    pub songs: u32,
    pub unreadable: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct ConnectionStats {
    pub udp: bool,
    pub ping_ms: u32,
    pub received: u32,
    pub late: u32,
    pub lost: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum RoomError {
    #[error("no hub is connected")]
    NoHub,
    #[error("the hub refused: {code:?}")]
    Refused { code: ErrorCode },
    #[error("the hub did not answer")]
    Unreachable,
    #[error("cannot start: {reason}")]
    Failed { reason: String },
}

/// The app side. All calls come from background threads.
#[uniffi::export(with_foreign)]
pub trait Listener: Send + Sync {
    fn on_state(&self, state: RoomState);
    fn on_notice(&self, notice: Notice);
    fn on_chat(&self, message: ChatMessage);
    /// All messages of the hub up to this id are deleted.
    fn on_chat_removed(&self, until: u64);
    /// Opens a song by its content address. Returns a file descriptor that now
    /// belongs to the engine, or -1.
    fn open_song(&self, location: String) -> i32;
    /// Somebody wants the app that is captured to do this.
    fn ask_app(&self, action: PlayerAction);
}
