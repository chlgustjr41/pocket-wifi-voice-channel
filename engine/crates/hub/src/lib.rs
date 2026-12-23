//! The hub: a small web server on the host phone. It serves the web page, the
//! API of `wifivc_common::model`, and the sound for browser listeners.

mod api;
mod assets;
mod chat;
mod command;
mod live;
pub mod marker;
mod members;
mod race;
mod sessions;
mod shared;
mod upload;

use std::net::{IpAddr, SocketAddr};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

use axum::serve::ListenerExt;
use tokio::net::TcpListener;
use wifivc_common::model::{ChatKeep, ChatSource, ServerEvent, VoiceServer};
use wifivc_common::proof::Signer;
use wifivc_dj::{Dj, Library};

pub use members::{
    VoiceUser, VoiceView, build as build_members, parse_voice_id, sort as sort_members, voice_id,
};
pub use race::COURSE_M;
pub use shared::{DJ_PREFIX, Failure, Shared};

const FIRST_PORT: u16 = 8080;
const LAST_PORT: u16 = 8089;
/// A small send buffer. On a weak link, old sound must not pile up here.
const SEND_BUFFER: usize = 64 * 1024;
const HOUSEKEEPING: Duration = Duration::from_secs(1);

/// What the hub asks from the app around it.
pub trait Backend: Send + Sync + 'static {
    /// Writes into the voice channel: `Voice` for the host's own words, `Web`
    /// for a page visitor, the others for a note of the hub.
    fn relay_chat(&self, source: ChatSource, name: &str, text: &str);
    /// Removes a voice user from the server.
    fn kick(&self, session: u32);
    /// Sees every event that the hub sends out.
    fn on_event(&self, event: &ServerEvent);
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HubSettings {
    /// Four digits, or empty when everybody on the Wi-Fi may come in.
    pub pin: String,
    pub max_upload_mb: u32,
    pub max_uploads_total_mb: u32,
    pub max_listeners: u32,
    /// Members may use the player, except for the volume.
    pub riders_control: bool,
    pub chat_keep: ChatKeep,
}

pub struct HubConfig {
    pub bind: IpAddr,
    /// App-private folder for the chat history and the uploads.
    pub folder: PathBuf,
    pub host_name: String,
    /// Proves to rider phones that this is the hub they know.
    pub signer: Signer,
    /// The address that people type into their voice app.
    pub voice: VoiceServer,
    pub short_url: Option<String>,
    /// The installed Android app file, for the download button.
    pub app_file: Option<PathBuf>,
    pub settings: HubSettings,
}

/// A running hub. When this is dropped, it stops and ends all connections.
pub struct Hub {
    shared: Arc<Shared>,
}

impl Hub {
    /// Must be called inside a Tokio runtime.
    pub async fn start(
        config: HubConfig,
        dj: Arc<Dj>,
        library: Arc<Library>,
        backend: Arc<dyn Backend>,
    ) -> std::io::Result<Self> {
        let listener = bind(config.bind).await?;
        let url = format!("http://{}", listener.local_addr()?);
        let shared = Shared::new(config, url, dj, library, backend)?;

        let listener = listener.tap_io(|stream| {
            let socket = socket2::SockRef::from(&*stream);
            let _ = socket.set_tcp_nodelay(true);
            let _ = socket.set_send_buffer_size(SEND_BUFFER);
        });
        let router = api::router(shared.clone());
        let service = router.into_make_service_with_connect_info::<SocketAddr>();
        let hub = shared.clone();
        let server = axum::serve(listener, service)
            .with_graceful_shutdown(async move { hub.closed().await });
        tokio::spawn(server.into_future());
        tokio::spawn(housekeeping(shared.clone()));
        Ok(Self { shared })
    }

    /// `http://<address>:<port>`
    pub fn url(&self) -> &str {
        &self.shared.url
    }

    pub fn shared(&self) -> &Arc<Shared> {
        &self.shared
    }
}

impl Drop for Hub {
    fn drop(&mut self) {
        self.shared.close();
    }
}

async fn bind(address: IpAddr) -> std::io::Result<TcpListener> {
    let mut last = None;
    for port in FIRST_PORT..=LAST_PORT {
        match TcpListener::bind((address, port)).await {
            Ok(listener) => return Ok(listener),
            Err(e) => last = Some(e),
        }
    }
    Err(last.unwrap_or_else(|| std::io::ErrorKind::AddrInUse.into()))
}

async fn housekeeping(shared: Arc<Shared>) {
    let mut timer = tokio::time::interval(HOUSEKEEPING);
    loop {
        tokio::select! {
            _ = timer.tick() => shared.housekeeping(),
            () = shared.closed() => return,
        }
    }
}
