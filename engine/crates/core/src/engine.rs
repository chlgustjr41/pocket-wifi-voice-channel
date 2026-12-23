//! The one object that the Android app talks to.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use reqwest::Method;
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::runtime::Runtime;
use wifivc_common::model::{
    AppPlayer, ChatPage, LibraryPage, PlayerAction, Role, RunMark, Telemetry,
};
use wifivc_common::store;
use wifivc_hub::marker;
use wifivc_hub::{Failure, voice_id};
use wifivc_mumble::Identity;
use wifivc_router::{Router, RouterError};

use crate::host::Host;
use crate::session::Session;
use crate::signal::SignalLimits;
use crate::state::Core;
use crate::types::*;

/// Time for the last messages to leave before a connection closes.
const FLUSH: Duration = Duration::from_millis(300);
const SSH_PORT: u16 = 22;

#[derive(uniffi::Object)]
pub struct Engine {
    core: Arc<Core>,
    session: Mutex<Option<Session>>,
    runtime: Mutex<Option<Runtime>>,
}

impl From<Failure> for RoomError {
    fn from(failure: Failure) -> Self {
        Self::Refused { code: failure.0 }
    }
}

#[derive(Serialize, Deserialize, Default)]
struct SavedIdentity {
    certificate: Vec<u8>,
    key: Vec<u8>,
}

/// The certificate of this phone, created on the first start.
fn load_identity(folder: &Path) -> Result<Identity, RoomError> {
    let file = folder.join("identity.json");
    let saved: SavedIdentity = store::load(&file);
    if !saved.key.is_empty() {
        return Ok(Identity {
            certificate_der: saved.certificate,
            private_key_der: saved.key,
        });
    }
    let failed = |reason: String| RoomError::Failed { reason };
    let identity = Identity::generate().map_err(|e| failed(e.to_string()))?;
    let saved = SavedIdentity {
        certificate: identity.certificate_der.clone(),
        key: identity.private_key_der.clone(),
    };
    store::save(&file, &saved).map_err(|e| failed(e.to_string()))?;
    Ok(identity)
}

impl Engine {
    fn talk_changed(&self, notice: Option<Notice>) {
        match notice {
            Some(notice) => self.core.notify(notice),
            None => self.core.changed(),
        }
    }

    /// Runs work on the engine's own threads, whoever waits for it.
    async fn run<T: Send + 'static>(
        &self,
        work: impl Future<Output = Result<T, RoomError>> + Send + 'static,
    ) -> Result<T, RoomError> {
        let failed = |reason: String| RoomError::Failed { reason };
        let task = self.core.runtime.spawn(work);
        task.await.map_err(|e| failed(e.to_string()))?
    }

    fn host(&self) -> Result<Arc<Host>, RoomError> {
        self.core.host().ok_or(RoomError::NoHub)
    }
}

#[uniffi::export]
impl Engine {
    /// `folder` is private to the app. It holds the certificate, the queue, the
    /// chat history and uploads.
    #[uniffi::constructor]
    pub fn new(folder: String, listener: Arc<dyn Listener>) -> Result<Arc<Self>, RoomError> {
        crate::log::start();
        let folder = PathBuf::from(folder);
        let identity = load_identity(&folder)?;
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(3)
            .thread_name("wifivc")
            .enable_all()
            .build()
            .map_err(|e| RoomError::Failed {
                reason: e.to_string(),
            })?;
        let core = Core::new(runtime.handle().clone(), listener, folder, identity);
        Ok(Arc::new(Self {
            core,
            session: Mutex::default(),
            runtime: Mutex::new(Some(runtime)),
        }))
    }

    /// Signs in to the Wi-Fi router. `address` may end with a port.
    /// `known_key` is the key from the first visit.
    pub async fn open_router(
        &self,
        address: String,
        password: String,
        known_key: Option<String>,
    ) -> Result<Arc<Router>, RouterError> {
        let place = address
            .split_once(':')
            .and_then(|(host, port)| Some((host.to_owned(), port.parse().ok()?)));
        Router::connect(
            self.core.runtime.clone(),
            place.unwrap_or((address, SSH_PORT)),
            password,
            known_key,
        )
        .await
    }

    // Connection.

    pub fn connect(&self, profile: ServerProfile) {
        self.session.lock().take();
        self.core.leave_hub();
        *self.core.profile.lock() = Some(profile.clone());
        *self.core.fingerprint.lock() = None;
        let session = Session::start(&self.core, profile);
        *self.session.lock() = Some(session);
    }

    /// Says goodbye, so that nobody worries, and leaves.
    pub async fn disconnect(&self) {
        let core = self.core.clone();
        let goodbye = core.runtime.clone().spawn(async move {
            let name = core.my_name();
            core.say(&format!("{name} is leaving.{}", marker::goodbye()));
            if let Some(hub) = core.rider() {
                hub.goodbye().await;
            }
            core.leave_hub();
            tokio::time::sleep(FLUSH).await;
        });
        let _ = goodbye.await;
        self.session.lock().take();
    }

    /// The Wi-Fi is there again.
    pub fn network_available(&self) {
        if let Some(session) = &*self.session.lock() {
            session.retry_now();
        }
    }

    pub fn join_channel(&self, channel_id: u32) {
        if let Some(client) = self.core.voice.client() {
            client.join_channel(channel_id);
        }
    }

    pub fn connection_stats(&self) -> Option<ConnectionStats> {
        let stats = self.core.voice.client()?.stats();
        Some(ConnectionStats {
            udp: stats.udp,
            ping_ms: if stats.udp {
                stats.udp_ping_ms
            } else {
                stats.tcp_ping_ms
            },
            received: stats.good,
            late: stats.late,
            lost: stats.lost,
        })
    }

    /// The last log lines, without any secret.
    pub fn recent_log(&self) -> Vec<String> {
        crate::log::lines()
    }

    // Talking and hearing.

    pub fn set_talk(&self, settings: TalkSettings) {
        self.core.voice.set_talk(settings);
        self.core.changed();
    }

    /// The talk zone or a volume key. `Tap` mode reacts to `down` only.
    pub fn talk_key(&self, down: bool) {
        self.talk_changed(self.core.voice.talk_key(down));
    }

    /// The button of the earwear: one press starts, the next one stops.
    pub fn talk_button(&self) {
        self.talk_changed(self.core.voice.talk_button());
    }

    /// Deafened people are muted too.
    pub fn set_silence(&self, muted: bool, deafened: bool) {
        self.talk_changed(self.core.voice.set_silence(muted || deafened, deafened));
    }

    /// Keeps the microphone on for the level meter in the settings.
    pub fn set_metering(&self, on: bool) {
        self.core.voice.set_metering(on);
        self.core.changed();
    }

    pub fn mic_level_db(&self) -> f32 {
        self.core.voice.mic_level()
    }

    /// Microphone sound: 48 kHz, mono, 16 bit little endian, any length.
    pub fn push_mic(&self, pcm: Vec<u8>) {
        if let Some(notice) = self.core.voice.push_mic(&from_bytes(&pcm)) {
            self.core.notify(notice);
        }
    }

    /// The next 10 ms for the speaker in the same format. Empty when there is
    /// nothing to hear: then call `wait_for_sound`.
    pub fn pull_speaker(&self) -> Vec<u8> {
        let sound = self.core.voice.pull();
        sound.map_or_else(Vec::new, |s| {
            s.iter().flat_map(|s| s.to_le_bytes()).collect()
        })
    }

    /// Blocks until somebody sends sound, or returns false after `limit_ms`.
    pub fn wait_for_sound(&self, limit_ms: u64) -> bool {
        self.core
            .voice
            .wait_for_sound(Duration::from_millis(limit_ms))
    }

    /// How loud this phone plays one person: 0.0 is silent, 1.0 normal, 4.0 the loudest.
    pub fn set_volume(&self, name: String, gain: f32) {
        self.core.set_gain(&name, gain);
    }

    /// How loud everybody else hears this phone, in the same numbers.
    pub fn set_mic_volume(&self, gain: f32) {
        self.core.voice.set_mic_gain(gain);
    }

    /// How loud each member speaks right now, from 0.0 to 1.0. Only who can be heard is in
    /// it. Ask many times a second while it is on the screen.
    pub fn voice_levels(&self) -> HashMap<String, f32> {
        let levels = self.core.voice.levels();
        levels
            .into_iter()
            .map(|(session, level)| (voice_id(session), level))
            .collect()
    }

    // The state of this phone.

    /// Call it every two seconds. `signal_dbm` is empty without Wi-Fi.
    pub fn report(&self, battery: Option<u8>, signal_dbm: Option<i32>) {
        let now = Instant::now();
        let level = self.core.signal.lock().report(signal_dbm, now);
        let telemetry = Telemetry {
            battery,
            signal_dbm,
        };
        let is_new = self.core.telemetry.lock().replace(telemetry.clone()) != Some(telemetry);
        if is_new && self.core.host().is_some() {
            self.core.voice_changed();
        }
        if let Some(level) = level {
            self.core.notify(Notice::Signal { level });
        }
    }

    pub fn set_signal_limits(&self, limits: SignalLimits) {
        self.core.signal.lock().set_limits(limits);
    }

    // The hub, on this phone or on another one.

    /// Remembers the PIN for one hub. No other hub gets to see it.
    pub fn set_pin(&self, hub_id: String, pin: Option<String>) {
        self.core.pins.set(&hub_id, pin);
        if let Some(hub) = self.core.rider() {
            hub.new_pin(&hub_id);
        }
    }

    /// Sends `PinNeeded` again when the rider wants to type the PIN after all.
    pub fn ask_for_pin(&self) {
        if let Some(hub) = self.core.rider() {
            hub.ask_for_pin(&self.core);
        }
    }

    /// Goes to a hub that the rider has chosen or typed. Returns false when the
    /// address is not one of a local network.
    pub fn use_hub(&self, url: String) -> bool {
        let Some(url) = marker::local_url(&url) else {
            return false;
        };
        self.core.use_hub(self.core.look_up_hub(url, None), None);
        true
    }

    pub async fn send_chat(&self, text: String) -> Result<(), RoomError> {
        let core = self.core.clone();
        self.run(async move { core.send_chat(&text).await }).await
    }

    /// 50 messages, the newest first page or those before a message.
    pub async fn chat_history(&self, before: Option<u64>) -> Result<ChatPage, RoomError> {
        let core = self.core.clone();
        self.run(async move { core.chat_history(before).await })
            .await
    }

    pub async fn search_songs(&self, query: String, page: u32) -> Result<LibraryPage, RoomError> {
        let core = self.core.clone();
        self.run(async move {
            if let Some(host) = core.host() {
                return Ok(host.search(&query, page));
            }
            let hub = core.rider().ok_or(RoomError::NoHub)?;
            hub.search(&query, page).await
        })
        .await
    }

    pub async fn add_to_queue(&self, track_id: String) -> Result<(), RoomError> {
        let core = self.core.clone();
        self.run(async move {
            if let Some(host) = core.host() {
                host.hub().add_to_queue(&host.hub().host(), &track_id)?;
                return Ok(());
            }
            let hub = core.rider().ok_or(RoomError::NoHub)?;
            let body = json!({ "trackId": track_id });
            hub.none(Method::POST, "/api/queue", Some(&body)).await
        })
        .await
    }

    pub async fn remove_from_queue(&self, id: u64) -> Result<(), RoomError> {
        let core = self.core.clone();
        self.run(async move {
            if let Some(host) = core.host() {
                return Ok(host.hub().remove_from_queue(&host.hub().host(), id)?);
            }
            let hub = core.rider().ok_or(RoomError::NoHub)?;
            let path = format!("/api/queue/{id}");
            hub.none(Method::DELETE, &path, None::<&()>).await
        })
        .await
    }

    /// Riders may do this only when the host lets them. The volume is for the host.
    pub async fn player(&self, action: PlayerAction) -> Result<(), RoomError> {
        let core = self.core.clone();
        self.run(async move {
            if let Some(host) = core.host() {
                return Ok(host.hub().player(&host.hub().host(), action)?);
            }
            let hub = core.rider().ok_or(RoomError::NoHub)?;
            let (name, command) = action.into_request();
            let path = format!("/api/player/{name}");
            hub.none(Method::POST, &path, Some(&command)).await
        })
        .await
    }

    /// The host skips with `PlayerAction::Next` instead.
    pub async fn vote_skip(&self) -> Result<(), RoomError> {
        let core = self.core.clone();
        self.run(async move {
            let hub = core.rider().ok_or(RoomError::NoHub)?;
            hub.none(Method::POST, "/api/player/vote-skip", None::<&()>)
                .await
        })
        .await
    }

    // Host mode.

    pub async fn start_host(&self, settings: HostSettings) -> Result<(), RoomError> {
        self.stop_host(None).await;
        let core = self.core.clone();
        self.run(async move {
            core.set_rider(None);
            let host = Host::start(&core, settings).await?;
            drop(core.set_host(Some(host)));
            Ok(())
        })
        .await?;
        let host = self.host()?;
        if let Some(client) = self.core.voice.client() {
            host.announce_to_all(&client);
        }
        self.core.lead_dj();
        self.core.voice_changed();
        Ok(())
    }

    /// Everybody gets the rules in the chat, in Korean or in English. The length
    /// of the slope is only needed for the speed.
    pub fn start_race(
        &self,
        slope: Option<String>,
        course_m: Option<u32>,
        korean: bool,
    ) -> Result<(), RoomError> {
        Ok(self.host()?.hub().start_race(slope, course_m, korean)?)
    }

    /// Names the slope of the race that is on, or corrects it. Nothing happens when
    /// `race_id` is not this race any more.
    pub fn set_race_slope(
        &self,
        race_id: u64,
        slope: String,
        course_m: u32,
    ) -> Result<(), RoomError> {
        Ok(self
            .host()?
            .hub()
            .set_race_slope(race_id, &slope, course_m)?)
    }

    /// Everybody gets the ranking in the chat.
    pub fn stop_race(&self) -> Result<(), RoomError> {
        self.host()?.hub().stop_race();
        Ok(())
    }

    /// The ranking begins again from zero and the old one goes to the older leaderboards.
    pub fn reset_race(&self) -> Result<(), RoomError> {
        self.host()?.hub().reset_race();
        Ok(())
    }

    /// Records the start or the arrival of a rider who cannot write now.
    pub fn mark_run(&self, member_id: String, mark: RunMark) -> Result<(), RoomError> {
        Ok(self.host()?.hub().mark_run(&member_id, mark)?)
    }

    /// Deletes one of the older leaderboards for everybody.
    pub fn delete_race(&self, id: u64) -> Result<(), RoomError> {
        self.host()?.hub().delete_race(id);
        Ok(())
    }

    /// Stops the music and the hub. With `moved_to`, everybody follows to the
    /// hub of another phone.
    pub async fn stop_host(&self, moved_to: Option<String>) {
        let Some(host) = self.core.host() else { return };
        let target = moved_to
            .and_then(|url| marker::local_url(&url))
            .map(|url| self.core.look_up_hub(url, None));
        // The group keeps its PIN, so this phone can join like the others.
        let pin = host.pin();
        let core = self.core.clone();
        let stopping = core.runtime.clone().spawn(async move {
            if let Some(target) = &target {
                host.hub().announce_move(target);
                tokio::time::sleep(FLUSH).await;
            }
            let old = core.set_host(None);
            // The DJ thread needs a moment to end, so do not block the runtime.
            let _ = tokio::task::spawn_blocking(move || drop((old, host))).await;
            if let Some(target) = target {
                core.use_hub(target, Some(pin));
            }
        });
        let _ = stopping.await;
    }

    pub fn set_host_settings(&self, settings: HostSettings) -> Result<(), RoomError> {
        self.host()?.set_settings(settings);
        Ok(())
    }

    pub fn host_status(&self) -> Option<HostStatus> {
        self.core.host().map(|h| h.status())
    }

    /// The names of the people on the web page, by their Wi-Fi address. Empty
    /// while this phone is not the host.
    pub fn riders_by_address(&self) -> HashMap<String, String> {
        let devices = self.core.host().map(|h| h.hub().devices());
        let devices = devices.into_iter().flatten();
        devices.map(|(ip, name)| (ip.to_string(), name)).collect()
    }

    /// Opens the web page with full rights, for a browser on this phone only.
    pub fn host_page_url(&self) -> Result<String, RoomError> {
        let host = self.host()?;
        Ok(format!(
            "{}/#token={}",
            host.url(),
            host.hub().host_token()?
        ))
    }

    /// Makes the song list match the music folders. May take minutes the first
    /// time.
    pub async fn scan_music(&self, files: Vec<MusicFile>) -> Result<ScanResult, RoomError> {
        let host = self.host()?;
        let scan = self.core.runtime.spawn_blocking(move || host.scan(files));
        scan.await.map_err(|e| RoomError::Failed {
            reason: e.to_string(),
        })
    }

    pub fn move_in_queue(&self, id: u64, to: u32) -> Result<(), RoomError> {
        self.host()?.dj().move_to(id, to as usize);
        Ok(())
    }

    pub fn clear_queue(&self) -> Result<(), RoomError> {
        self.host()?.dj().clear();
        Ok(())
    }

    /// Deletes the whole chat, on this phone and on every screen.
    pub fn clear_chat(&self) -> Result<(), RoomError> {
        self.host()?.hub().clear_chat();
        Ok(())
    }

    /// Deletes all songs that members have sent.
    pub fn clear_uploads(&self) -> Result<(), RoomError> {
        self.host()?.hub().clear_uploads();
        Ok(())
    }

    /// Sends the sound of `push_capture` instead of the queue.
    pub fn set_capture(&self, on: bool) -> Result<(), RoomError> {
        let host = self.host()?;
        host.dj().set_capture(on);
        host.apply_dj_gain(&self.core);
        Ok(())
    }

    /// Sound of another app: 48 kHz, mono, 16 bit little endian.
    pub fn push_capture(&self, pcm: Vec<u8>) {
        if let Some(host) = self.core.host() {
            host.push_capture(&from_bytes(&pcm));
        }
    }

    /// What the captured app plays, or `None` when Android does not tell.
    pub fn set_app(&self, player: Option<AppPlayer>) {
        if let Some(host) = self.core.host() {
            host.dj().set_app(player.unwrap_or_default());
        }
    }

    /// Removes a person from the voice server or from the page.
    pub fn kick(&self, member_id: String) -> Result<(), RoomError> {
        Ok(self.host()?.hub().kick(&member_id)?)
    }

    /// My rights on the hub, if one is connected.
    pub fn my_role(&self) -> Option<Role> {
        if self.core.host().is_some() {
            return Some(Role::Host);
        }
        Some(self.core.rider()?.state()?.you.role)
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        self.session.lock().take();
        self.core.set_rider(None);
        drop(self.core.set_host(None));
        if let Some(runtime) = self.runtime.lock().take() {
            runtime.shutdown_background();
        }
    }
}

fn from_bytes(pcm: &[u8]) -> Vec<i16> {
    let (pairs, _) = pcm.as_chunks::<2>();
    pairs.iter().map(|b| i16::from_le_bytes(*b)).collect()
}
