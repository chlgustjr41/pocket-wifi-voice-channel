//! Host mode: the music DJ and the hub on this phone.

use std::fs::File;
use std::net::IpAddr;
use std::path::PathBuf;
use std::sync::atomic::{AtomicU32, Ordering::Relaxed};
use std::sync::{Arc, OnceLock, Weak};
use std::time::Duration;

use parking_lot::{Mutex, RwLock};
use tokio::sync::{mpsc, watch};
use tokio::time::MissedTickBehavior;
use wifivc_audio::{FRAME, FRAME_MS, Resampler, SAMPLE_RATE, to_f32, to_i16};
use wifivc_common::model::{
    BUS_MUSIC, BUS_VOICE, ChatSource, LibraryPage, MUSIC_RATE, PlayerAction, ServerEvent, Track,
    VOICE_RATE, VoiceServer,
};
use wifivc_common::proof::Signer;
use wifivc_common::text::escape_html;
use wifivc_dj::{Dj, DjOutput, DjSettings, DjSnapshot, FoundFile, Library, SongError, TrackOpener};
use wifivc_hub::{Backend, Hub, HubConfig, HubSettings, Shared, marker};
use wifivc_mumble::{
    Client, ConnectError, ConnectOptions, Event, Handler, IncomingVoice, RejectKind, TextTarget,
    max_bitrate_for,
};

use crate::names;
use crate::state::Core;
use crate::types::{
    HostSettings, HostStatus, Listener, MusicFile, MusicSettings, Notice, RoomError, ScanResult,
};

const VOICE_FRAME: usize = (VOICE_RATE * FRAME_MS / 1000) as usize;
const MUSIC_FRAME: usize = (MUSIC_RATE * FRAME_MS / 1000) as usize;
const DJ_BACKOFF_S: [u64; 4] = [1, 2, 5, 10];

/// Where the DJ has to play.
#[derive(Clone, PartialEq, Eq)]
pub struct Stage {
    pub host: String,
    pub port: u16,
    pub password: String,
    pub fingerprint: String,
    pub channel_id: u32,
}

pub struct Host {
    hub: Hub,
    dj: Arc<Dj>,
    library: Arc<Library>,
    output: Arc<Output>,
    stage: watch::Sender<Option<Stage>>,
    settings: Mutex<HostSettings>,
}

impl Host {
    /// Slow: reads the song list from disk. Must run inside the runtime.
    pub async fn start(core: &Arc<Core>, settings: HostSettings) -> Result<Arc<Self>, RoomError> {
        let failed = |reason: String| RoomError::Failed { reason };
        let bind: IpAddr = settings
            .bind
            .parse()
            .map_err(|_| failed(format!("{} is not an address", settings.bind)))?;
        let folder = core.folder.join("host");
        let opener = Arc::new(Opener(core.listener.clone()));
        let library = Arc::new(Library::load(folder.join("library.json"), opener));
        let output = Arc::new(Output {
            core: Arc::downgrade(core),
            client: RwLock::new(None),
            hub: OnceLock::new(),
            server_limit: AtomicU32::new(0),
            browser: Mutex::new(ToBrowser::new(MUSIC_RATE, MUSIC_FRAME)),
        });
        let dj = Dj::start(
            library.clone(),
            output.clone(),
            folder.join("queue.json"),
            dj_settings(&settings.music),
        );
        let dj = Arc::new(dj.map_err(|e| failed(e.to_string()))?);
        let backend = Arc::new(HubBackend(Arc::downgrade(core)));
        let signer = Signer::new(&core.identity.private_key_der);
        let config = HubConfig {
            bind,
            folder,
            host_name: settings.name.clone(),
            signer: signer.ok_or_else(|| failed("this phone has no key".into()))?,
            voice: voice_server(&settings),
            short_url: settings.short_url.clone(),
            app_file: settings.app_file.clone().map(PathBuf::from),
            settings: hub_settings(&settings),
        };
        let hub = Hub::start(config, dj.clone(), library.clone(), backend).await;
        let hub = hub.map_err(|e| failed(e.to_string()))?;
        let _ = output.hub.set(Arc::downgrade(hub.shared()));

        let (stage, on_stage) = watch::channel(None);
        let dj_task = DjConnection {
            core: Arc::downgrade(core),
            output: output.clone(),
            name: names::dj_name(&settings.name),
            stage: on_stage,
        };
        tokio::spawn(dj_task.run());
        tokio::spawn(feed_voices(
            Arc::downgrade(core),
            Arc::downgrade(hub.shared()),
        ));
        Ok(Arc::new(Self {
            hub,
            dj,
            library,
            output,
            stage,
            settings: Mutex::new(settings),
        }))
    }

    pub fn hub(&self) -> &Arc<Shared> {
        self.hub.shared()
    }

    pub fn url(&self) -> &str {
        self.hub.url()
    }

    pub fn pin(&self) -> String {
        self.settings.lock().pin.clone()
    }

    pub fn dj(&self) -> &Dj {
        &self.dj
    }

    pub fn dj_session(&self) -> Option<u32> {
        self.output.client.read().as_ref().map(|c| c.session())
    }

    /// Sends the DJ to a channel, or off the voice server.
    pub fn lead_dj(&self, stage: Option<Stage>) {
        self.stage.send_if_modified(|old| {
            let new = *old != stage;
            *old = stage;
            new
        });
    }

    /// Sends the address of the page to one rider.
    pub fn announce_to(&self, client: &Client, session: u32) {
        let html = marker::hub_message(self.url(), &self.settings.lock().name, &self.hub().id());
        client.send_text(TextTarget::User(session), &html);
    }

    pub fn announce_to_all(&self, client: &Client) {
        let people: Vec<u32> = client.with_model(|m| {
            let mut users = Vec::from_iter(m.users.values());
            users.retain(|u| u.session != m.session && !names::is_dj(&u.name));
            users.iter().map(|u| u.session).collect()
        });
        for session in people {
            self.announce_to(client, session);
        }
    }

    /// Changes everything except the name and the address, which need a restart.
    pub fn set_settings(&self, settings: HostSettings) {
        self.hub().set_settings(hub_settings(&settings));
        self.hub()
            .set_voice_server(voice_server(&settings), settings.short_url.clone());
        self.dj.set_settings(dj_settings(&settings.music));
        *self.settings.lock() = settings;
        self.output.fit_bitrate();
    }

    /// Makes the song list match the files. Slow.
    pub fn scan(&self, files: Vec<MusicFile>) -> ScanResult {
        let found = files
            .into_iter()
            .map(|f| FoundFile {
                location: f.location,
                file_name: f.file_name,
                size: f.size,
                modified: f.modified,
            })
            .collect();
        let mut unreadable = 0;
        self.library
            .scan(found, |progress| unreadable = progress.unreadable);
        ScanResult {
            songs: self.library.len() as u32,
            unreadable: unreadable as u32,
        }
    }

    pub fn push_capture(&self, samples: &[i16]) {
        self.dj.push_capture(samples.iter().map(|s| to_f32(*s)));
    }

    pub fn search(&self, query: &str, page: u32) -> LibraryPage {
        self.library.search(query, page)
    }

    /// Mutes the DJ on this phone while it already plays the captured sound.
    pub fn apply_dj_gain(&self, core: &Core) {
        if let Some(session) = self.dj_session() {
            core.apply_gain(session, &names::dj_name(&self.settings.lock().name));
        }
    }

    pub fn status(&self) -> HostStatus {
        let stats = self.dj.stats();
        HostStatus {
            url: self.url().into(),
            songs: self.library.len() as u32,
            listeners: self.hub().listeners(),
            dj_online: self.output.client.read().is_some(),
            music_bitrate: stats.bitrate,
            server_limit: self.output.server_limit.load(Relaxed),
            missed_frames: stats.missed_frames,
            load_percent: stats.load_percent,
        }
    }
}

impl Drop for Host {
    fn drop(&mut self) {
        // Takes the DJ off the voice server.
        self.stage.send_replace(None);
        self.dj.stop();
    }
}

fn dj_settings(music: &MusicSettings) -> DjSettings {
    DjSettings {
        bitrate: music.bitrate,
        duck: music.duck,
        duck_percent: music.duck_percent,
    }
}

fn hub_settings(settings: &HostSettings) -> HubSettings {
    HubSettings {
        pin: settings.pin.clone(),
        max_upload_mb: settings.limits.max_upload_mb,
        max_uploads_total_mb: settings.limits.max_uploads_total_mb,
        max_listeners: settings.limits.max_listeners,
        riders_control: settings.riders_control,
        chat_keep: settings.chat_keep,
    }
}

fn voice_server(settings: &HostSettings) -> VoiceServer {
    VoiceServer {
        address: settings.voice_address.clone(),
        port: settings.voice_port,
        password: settings.voice_password.clone(),
    }
}

/// Songs from the music folders come from Android, uploads are plain files.
struct Opener(Arc<dyn Listener>);

impl TrackOpener for Opener {
    fn open(&self, location: &str) -> std::io::Result<File> {
        if !location.starts_with("content:") {
            return File::open(location);
        }
        let descriptor = self.0.open_song(location.into());
        if descriptor < 0 {
            return Err(std::io::ErrorKind::NotFound.into());
        }
        adopt(descriptor)
    }
}

#[cfg(unix)]
fn adopt(descriptor: i32) -> std::io::Result<File> {
    use std::os::fd::FromRawFd;
    // SAFETY: the app detached this descriptor for us, so nobody else owns it.
    Ok(unsafe { File::from_raw_fd(descriptor) })
}

#[cfg(not(unix))]
fn adopt(_: i32) -> std::io::Result<File> {
    Err(std::io::ErrorKind::Unsupported.into())
}

/// Turns 48 kHz sound into frames for browsers.
struct ToBrowser {
    resampler: Resampler,
    ready: Vec<f32>,
    frame: usize,
}

impl ToBrowser {
    fn new(rate: u32, frame: usize) -> Self {
        Self {
            resampler: Resampler::new(SAMPLE_RATE, rate),
            ready: Vec::new(),
            frame,
        }
    }

    fn push(&mut self, sound: &[f32], mut send: impl FnMut(&[i16])) {
        self.resampler.process(sound, &mut self.ready);
        while self.ready.len() >= self.frame {
            let frame: Vec<i16> = self.ready.drain(..self.frame).map(to_i16).collect();
            send(&frame);
        }
    }
}

/// Takes the sound of the DJ to the voice server and to the browsers.
struct Output {
    core: Weak<Core>,
    client: RwLock<Option<Arc<Client>>>,
    hub: OnceLock<Weak<Shared>>,
    server_limit: AtomicU32,
    browser: Mutex<ToBrowser>,
}

impl Output {
    /// Lowers the music bitrate when the voice server does not allow more.
    fn fit_bitrate(&self) {
        let Some(host) = self.core.upgrade().and_then(|c| c.host()) else {
            return;
        };
        let wanted = host.settings.lock().music.bitrate;
        let limit = self.server_limit.load(Relaxed);
        let bitrate = max_bitrate_for(wanted, FRAME_MS, limit);
        host.dj.set_bitrate(bitrate);
        if bitrate < wanted
            && let Some(core) = self.core.upgrade()
        {
            core.notify(Notice::MusicLimited { bitrate });
        }
    }
}

impl DjOutput for Output {
    fn send(&self, sequence: u64, opus: &[u8], terminator: bool) {
        if let Some(client) = &*self.client.read() {
            client.send_voice(sequence, opus, terminator);
        }
    }

    fn music(&self, frame: &[f32; FRAME]) {
        let Some(hub) = self.hub.get().and_then(Weak::upgrade) else {
            return;
        };
        if hub.has_listeners() {
            let mut browser = self.browser.lock();
            browser.push(frame, |frame| hub.push_sound(BUS_MUSIC, frame));
        }
    }

    fn someone_talks(&self) -> bool {
        self.core.upgrade().is_some_and(|c| c.voice.someone_talks())
    }

    fn changed(&self, snapshot: DjSnapshot) {
        if let Some(hub) = self.hub.get().and_then(Weak::upgrade) {
            hub.set_music(snapshot);
        }
    }

    fn failed(&self, track: &Track, error: &SongError) {
        tracing::warn!("cannot play a song: {error}");
        if let Some(core) = self.core.upgrade() {
            core.notify(Notice::MusicFailed {
                title: track.title.clone(),
            });
        }
    }

    fn ask_app(&self, action: PlayerAction) {
        if let Some(core) = self.core.upgrade() {
            core.listener.ask_app(action);
        }
    }
}

/// What the hub needs from the voice side.
struct HubBackend(Weak<Core>);

impl Backend for HubBackend {
    fn relay_chat(&self, source: ChatSource, name: &str, text: &str) {
        let Some(core) = self.0.upgrade() else { return };
        // Closed tags, because some Mumble apps read this as XML.
        let (name, text) = (escape_html(name), escape_html(text).replace('\n', "<br/>"));
        core.say(&match source {
            ChatSource::Voice => text,
            ChatSource::Web => format!("[Web] {name}: {text}"),
            ChatSource::System => format!("* {text}"),
            ChatSource::Race | ChatSource::Info => card_html(&text),
        });
    }

    fn kick(&self, session: u32) {
        if let Some(client) = self.0.upgrade().and_then(|c| c.voice.client()) {
            client.kick(session, "Removed by the host");
        }
    }

    fn on_event(&self, event: &ServerEvent) {
        let Some(core) = self.0.upgrade() else { return };
        match event {
            ServerEvent::Chat { message } => core.listener.on_chat(message.clone()),
            ServerEvent::ChatRemoved { until } => core.listener.on_chat_removed(*until),
            ServerEvent::Range { name, change } => core.rider_alert(name, *change),
            _ => core.changed(),
        }
    }
}

/// The second login that plays the music.
struct DjConnection {
    core: Weak<Core>,
    output: Arc<Output>,
    name: String,
    stage: watch::Receiver<Option<Stage>>,
}

/// A DJ does not listen. It only wants to know when its connection ends.
struct DjEars(mpsc::UnboundedSender<Event>);

impl Handler for DjEars {
    fn on_event(&self, event: Event) {
        if matches!(event, Event::Disconnected(_)) {
            let _ = self.0.send(event);
        }
    }

    fn on_voice(&self, _: IncomingVoice) {}
}

impl DjConnection {
    /// Ends when the host is gone, because that closes `stage`.
    async fn run(mut self) {
        let (mut tries, mut name_tries) = (0, 0);
        loop {
            let Ok(stage) = self
                .stage
                .wait_for(Option::is_some)
                .await
                .map(|s| s.clone())
            else {
                return;
            };
            let Some(stage) = stage else { continue };
            let (sender, mut ended) = mpsc::unbounded_channel();
            match self.connect(&stage, name_tries, sender).await {
                Some(Ok(client)) => {
                    (tries, name_tries) = (0, 0);
                    self.play(Arc::new(client), stage, &mut ended).await;
                    continue;
                }
                Some(Err(ConnectError::Rejected {
                    kind: RejectKind::UsernameInUse,
                    ..
                })) if name_tries < 4 => {
                    name_tries += 1;
                    continue;
                }
                Some(Err(e)) => tracing::warn!("the DJ cannot connect: {e}"),
                None => return,
            }
            name_tries = 0;
            let delay = DJ_BACKOFF_S[tries.min(DJ_BACKOFF_S.len() - 1)];
            tries += 1;
            tokio::select! {
                () = tokio::time::sleep(Duration::from_secs(delay)) => {}
                changed = self.stage.changed() => if changed.is_err() { return },
            }
        }
    }

    async fn connect(
        &self,
        stage: &Stage,
        name_tries: u32,
        ended: mpsc::UnboundedSender<Event>,
    ) -> Option<Result<Client, ConnectError>> {
        let options = ConnectOptions {
            host: stage.host.clone(),
            port: stage.port,
            username: names::attempt(&self.name, name_tries),
            password: stage.password.clone(),
            tokens: vec![],
            identity: self.core.upgrade()?.identity.clone(),
            pinned_fingerprint: Some(stage.fingerprint.clone()),
            force_tcp: false,
        };
        Some(Client::connect(options, Arc::new(DjEars(ended))).await)
    }

    async fn play(
        &mut self,
        client: Arc<Client>,
        mut stage: Stage,
        ended: &mut mpsc::UnboundedReceiver<Event>,
    ) {
        client.join_channel(stage.channel_id);
        let limit = client.with_model(|m| m.max_bandwidth);
        self.output.server_limit.store(limit, Relaxed);
        self.output.fit_bitrate();
        *self.output.client.write() = Some(client.clone());
        self.tell_core();
        loop {
            tokio::select! {
                _ = ended.recv() => break,
                changed = self.stage.changed() => {
                    let new = self.stage.borrow_and_update().clone();
                    match new {
                        Some(new) if changed.is_ok() && new.fingerprint == stage.fingerprint => {
                            if new.channel_id != stage.channel_id {
                                client.join_channel(new.channel_id);
                            }
                            stage = new;
                        }
                        _ => break,
                    }
                }
            }
        }
        *self.output.client.write() = None;
        self.tell_core();
    }

    fn tell_core(&self) {
        let Some(core) = self.core.upgrade() else {
            return;
        };
        if let Some(host) = core.host() {
            host.apply_dj_gain(&core);
        }
        core.voice_changed();
    }
}

/// Sends all voices to the browsers that listen.
async fn feed_voices(core: Weak<Core>, hub: Weak<Shared>) {
    let mut browser = ToBrowser::new(VOICE_RATE, VOICE_FRAME);
    let mut timer = tokio::time::interval(Duration::from_millis(FRAME_MS.into()));
    timer.set_missed_tick_behavior(MissedTickBehavior::Burst);
    loop {
        {
            let (Some(core), Some(hub)) = (core.upgrade(), hub.upgrade()) else {
                return;
            };
            let listening = hub.has_listeners();
            core.voice.open_tap(listening);
            if listening {
                if let Some(frame) = core.voice.take_tap() {
                    browser.push(&frame.map(to_f32), |f| hub.push_sound(BUS_VOICE, f));
                }
            } else {
                timer.reset_after(Duration::from_millis(300));
            }
        }
        timer.tick().await;
    }
}

/// The first line of a card is its title.
fn card_html(html: &str) -> String {
    match html.split_once("<br/>") {
        Some((title, rest)) => format!("<b>{title}</b><br/>{rest}"),
        None => format!("<b>{html}</b>"),
    }
}
