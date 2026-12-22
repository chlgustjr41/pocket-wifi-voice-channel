//! What the app shows and sets.

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Field {
    WifiName,
    WifiPassword,
    Channel,
    Power,
    VoicePassword,
    AdminPassword,
    MaxUsers,
    MaxBandwidth,
    Note,
    HubAddress,
    ChannelName,
}

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum RouterError {
    #[error("the router does not answer")]
    Unreachable,
    #[error("wrong password")]
    WrongPassword,
    /// Somebody may be pretending to be the router. `seen` is its key now.
    #[error("the router has another key than before")]
    KeyChanged { seen: String },
    /// Refused on the phone. The router never saw it.
    #[error("bad value for {field:?}")]
    BadValue { field: Field },
    #[error("{reason}")]
    Failed { reason: String },
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RouterStatus {
    /// False until the first setup has put our files there. Nothing else is
    /// known then.
    pub has_files: bool,
    pub model: String,
    pub firmware: String,
    pub uptime_s: u64,
    /// 1.0 means that the processor is busy all the time.
    pub load: f32,
    pub memory_free_kb: u64,
    pub memory_total_kb: u64,
    pub storage_free_kb: u64,
    /// The way to the internet, if there is one.
    pub uplink: Option<String>,
    pub has_voice: bool,
    pub voice_runs: bool,
    pub has_prompt: bool,
    /// False with internet, whatever the mode says.
    pub prompt_active: bool,
    pub hub_url: Option<String>,
    /// Seconds until the old Wi-Fi settings come back. 0 when nothing waits.
    pub wifi_undo_s: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RouterDevice {
    pub address: String,
    pub name: String,
    pub signal_dbm: Option<i32>,
}

/// Cannot be printed, because it holds a password.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct WifiSettings {
    pub ssid: String,
    pub password: String,
    pub hidden: bool,
    /// None: the router chooses.
    pub channel: Option<u8>,
    /// None: as strong as allowed.
    pub power_dbm: Option<u8>,
    /// For very old devices. They slow down everybody.
    pub slow_rates: bool,
}

/// The router's own page, for one visit. Cannot be printed, because it holds
/// the secret.
#[derive(Clone, uniffi::Record)]
pub struct WebPage {
    pub url: String,
    /// The browser has to send it. Nobody else gets in.
    pub cookie: String,
}

/// Cannot be printed, because it holds passwords.
#[derive(Clone, PartialEq, Eq, uniffi::Record)]
pub struct VoiceSettings {
    pub password: String,
    /// Lets the host remove people.
    pub admin_password: String,
    pub max_users: u32,
    /// Bits per second for each person, with everything around the sound.
    pub max_bandwidth: u32,
    /// Names of the voice channels. Everybody starts in the first one.
    pub channels: Vec<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PromptMode {
    Off,
    /// The phone always believes that this Wi-Fi has no internet.
    EveryJoin,
    /// After "Continue", the phone treats the Wi-Fi as normal.
    Once,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PromptSettings {
    pub mode: PromptMode,
    /// A line on the page of the router, shown while there is no host.
    pub note: String,
}

/// The first setup, in this order. Every step can run again without harm.
#[derive(Clone, PartialEq, Eq, uniffi::Enum)]
pub enum SetupStep {
    Files,
    /// Needs internet.
    Packages,
    Voice {
        settings: VoiceSettings,
    },
    Prompt {
        settings: PromptSettings,
    },
}
