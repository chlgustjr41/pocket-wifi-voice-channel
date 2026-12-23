//! The state of the hub, and everything people can do with it. The web API and
//! the host's own screens use the same functions.

use std::collections::{BTreeSet, HashMap};
use std::net::{IpAddr, Ipv4Addr};
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::{AtomicU32, Ordering::Relaxed};
use std::time::{Instant, SystemTime, UNIX_EPOCH};

use axum::extract::ws::Utf8Bytes;
use bytes::{BufMut, Bytes, BytesMut};
use parking_lot::Mutex;
use tokio::sync::{broadcast, watch};
use wifivc_common::model::*;
use wifivc_common::proof::Signer;
use wifivc_common::text::{MAX_CHAT_CHARS, clean, clean_name};
use wifivc_dj::{Dj, DjError, DjSnapshot, Library};

use crate::chat::Chat;
use crate::command::{self, Command, ONE_ANSWER_WITHIN, Skip};
use crate::marker::HubMarker;
use crate::members::{self, VoiceView};
use crate::race::{COURSE_M, Runs};
use crate::sessions::{Action, HOST_ID, Sessions};
use crate::upload::Storage;
use crate::{Backend, HubConfig, HubSettings};

const EVENT_BUFFER: usize = 256;
/// The voice names of all DJs start like this.
pub const DJ_PREFIX: &str = "DJ_";
/// Who speaks when the hub itself writes into the chat.
const HUB_NAME: &str = "WiFiVC";
const MAX_SLOPE_CHARS: usize = 40;
const DAY_MS: u64 = 24 * 60 * 60 * 1000;
/// One second of both sound streams.
const SOUND_BUFFER: usize = 100;

/// An action that the hub refuses.
#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)]
#[error("{0:?}")]
pub struct Failure(pub ErrorCode);

/// What goes to the open connections.
#[derive(Clone)]
pub(crate) enum Live {
    /// Every connection builds its own `state`, because `you` differs.
    State,
    Event {
        json: Utf8Bytes,
        /// What somebody without the PIN gets instead, if anything.
        for_guests: Option<Utf8Bytes>,
    },
    /// This session has ended.
    Closed(String),
}

#[derive(Clone)]
pub(crate) struct Sound {
    pub bus: u8,
    pub frame: Bytes,
}

struct Inner {
    settings: HubSettings,
    voice_server: VoiceServer,
    short_url: Option<String>,
    sessions: Sessions,
    chat: Chat,
    voice: VoiceView,
    talking: BTreeSet<u32>,
    members: Vec<Member>,
    music: DjSnapshot,
    /// When `music` was true.
    music_at: Instant,
    runs: Runs,
    /// The last command that got an answer.
    answered: Option<(Command, Instant)>,
}

pub struct Shared {
    pub(crate) url: String,
    pub(crate) host_name: String,
    signer: Signer,
    pub(crate) app_file: Option<PathBuf>,
    pub(crate) uploads: PathBuf,
    pub(crate) storage: Storage,
    pub(crate) library: Arc<Library>,
    dj: Arc<Dj>,
    backend: Arc<dyn Backend>,
    inner: Mutex<Inner>,
    saving: Mutex<()>,
    pub(crate) live: broadcast::Sender<Live>,
    pub(crate) sound: broadcast::Sender<Sound>,
    sound_sequence: [AtomicU32; 2],
    closed: watch::Sender<bool>,
}

impl Shared {
    pub(crate) fn new(
        config: HubConfig,
        url: String,
        dj: Arc<Dj>,
        library: Arc<Library>,
        backend: Arc<dyn Backend>,
    ) -> std::io::Result<Arc<Self>> {
        let uploads = config.folder.join("uploads");
        std::fs::create_dir_all(&uploads)?;
        let mut chat = Chat::load(config.folder.join("chat.json"));
        if config.settings.chat_keep == ChatKeep::Session {
            chat.clear();
        }
        let runs = Runs::load(config.folder.join("races.json"), now_ms());
        Ok(Arc::new(Self {
            url,
            host_name: config.host_name,
            signer: config.signer,
            app_file: config.app_file.filter(|f| f.is_file()),
            storage: Storage::measure(&uploads)?,
            uploads,
            library,
            inner: Mutex::new(Inner {
                settings: config.settings,
                voice_server: config.voice,
                short_url: config.short_url,
                sessions: Sessions::new(),
                chat,
                voice: VoiceView::default(),
                talking: BTreeSet::new(),
                members: Vec::new(),
                music: dj.snapshot(),
                music_at: Instant::now(),
                runs,
                answered: None,
            }),
            saving: Mutex::new(()),
            dj,
            backend,
            live: broadcast::channel(EVENT_BUFFER).0,
            sound: broadcast::channel(SOUND_BUFFER).0,
            sound_sequence: [AtomicU32::new(0), AtomicU32::new(0)],
            closed: watch::Sender::new(false),
        }))
    }

    // What the app around the hub reports.

    pub fn set_voice(&self, voice: VoiceView) {
        let big_change = {
            let mut inner = self.inner.lock();
            let big = inner.voice.online != voice.online || inner.voice.channels != voice.channels;
            inner
                .talking
                .retain(|s| voice.users.iter().any(|u| u.session == *s));
            inner.voice = voice;
            big
        };
        self.refresh_members();
        if big_change {
            self.send_state();
        }
    }

    pub fn set_talking(&self, talking: BTreeSet<u32>) {
        {
            let mut inner = self.inner.lock();
            if inner.talking == talking {
                return;
            }
            for member in &mut inner.members {
                member.talking = members::parse_voice_id(&member.id)
                    .is_some_and(|session| talking.contains(&session));
            }
            inner.talking.clone_from(&talking);
        }
        self.send(&ServerEvent::Talk {
            talking: talking.into_iter().map(members::voice_id).collect(),
        });
    }

    pub fn set_music(&self, music: DjSnapshot) {
        let (app, player, queue) = {
            let mut inner = self.inner.lock();
            let app = (inner.music.app != music.app).then(|| music.app.clone());
            let player = (inner.music.player != music.player).then(|| music.player.clone());
            let queue = (inner.music.queue != music.queue).then(|| music.queue.clone());
            inner.music = music;
            inner.music_at = Instant::now();
            (app, player, queue)
        };
        if let Some(app) = app {
            self.send(&ServerEvent::App { app });
        }
        if let Some(queue) = queue {
            self.send(&ServerEvent::Queue { queue });
        }
        if let Some(player) = player {
            self.send(&ServerEvent::Player { player });
        }
    }

    /// `text` must be plain text already.
    pub fn chat_from_voice(&self, name: &str, text: &str) {
        self.add_chat(name, text, ChatSource::Voice);
        self.hear(name, text, false);
    }

    pub fn announce_range(&self, name: &str, change: RangeChange) {
        self.send(&ServerEvent::Range {
            name: name.into(),
            change,
        });
    }

    /// Sends everybody to the hub of another phone.
    pub fn announce_move(&self, to: &HubMarker) {
        self.send(&ServerEvent::HubMoved {
            url: to.url.clone(),
            host: to.host.clone(),
            id: to.id.clone(),
        });
    }

    /// What rider phones remember this hub by.
    pub fn id(&self) -> String {
        self.signer.id()
    }

    /// True when at least one browser plays sound.
    pub fn has_listeners(&self) -> bool {
        self.sound.receiver_count() > 0
    }

    pub fn listeners(&self) -> u32 {
        self.inner.lock().sessions.listeners()
    }

    /// Who is here, by the address of their device.
    pub fn devices(&self) -> HashMap<IpAddr, String> {
        self.inner.lock().sessions.devices()
    }

    /// 20 ms of mono sound: `VOICE_RATE` or `MUSIC_RATE`, depending on the bus.
    pub fn push_sound(&self, bus: u8, samples: &[i16]) {
        if !self.has_listeners() {
            return;
        }
        let sequence = &self.sound_sequence[usize::from(bus == BUS_MUSIC)];
        let mut frame = BytesMut::with_capacity(5 + samples.len() * 2);
        frame.put_u8(bus);
        frame.put_u32_le(sequence.fetch_add(1, Relaxed));
        for s in samples {
            frame.put_i16_le(*s);
        }
        // Fails only when the last listener has just left.
        let _ = self.sound.send(Sound {
            bus,
            frame: frame.freeze(),
        });
    }

    pub fn settings(&self) -> HubSettings {
        self.inner.lock().settings.clone()
    }

    /// A new PIN ends all member sessions, so only people who know it stay. When the
    /// PIN is turned off, the guests come in again, as members.
    pub fn set_settings(&self, settings: HubSettings) {
        let ended = {
            let mut inner = self.inner.lock();
            let new_pin = inner.settings.pin != settings.pin;
            inner.settings = settings;
            if new_pin && inner.settings.pin.is_empty() {
                inner.sessions.remove_all(Role::Guest)
            } else if new_pin {
                inner.sessions.remove_all(Role::Member)
            } else {
                Vec::new()
            }
        };
        self.end_sessions(ended);
        self.send_state();
        self.remove_old_chat();
    }

    pub fn set_voice_server(&self, server: VoiceServer, short_url: Option<String>) {
        {
            let mut inner = self.inner.lock();
            inner.voice_server = server;
            inner.short_url = short_url;
        }
        self.send_state();
    }

    /// Deletes the whole chat, here and on every screen.
    pub fn clear_chat(&self) {
        let removed = self.inner.lock().chat.clear();
        self.chat_removed(removed);
        self.save_now();
    }

    fn remove_old_chat(&self) {
        let removed = {
            let mut inner = self.inner.lock();
            if inner.settings.chat_keep != ChatKeep::Day {
                return;
            }
            inner.chat.remove_before(now_ms().saturating_sub(DAY_MS))
        };
        self.chat_removed(removed);
    }

    pub(crate) fn needs_pin(&self) -> bool {
        !self.inner.lock().settings.pin.is_empty()
    }

    fn chat_removed(&self, until: Option<u64>) {
        if let Some(until) = until {
            self.send(&ServerEvent::ChatRemoved { until });
        }
    }

    /// One at a time, so that a slow save never brings back what was deleted.
    fn save_now(&self) {
        let _saving = self.saving.lock();
        let (chat, races) = {
            let mut inner = self.inner.lock();
            (inner.chat.take_unsaved(), inner.runs.take_unsaved())
        };
        if let Some((path, messages)) = chat {
            save_chat(&path, &messages);
        }
        if let Some((path, races)) = races
            && let Err(e) = wifivc_common::store::save(&path, &races)
        {
            tracing::warn!("cannot save the races: {e}");
        }
    }

    /// Deletes all songs that members have sent, also from the queue.
    pub fn clear_uploads(&self) {
        for location in self.library.remove_uploads() {
            let size = std::fs::metadata(&location).map_or(0, |m| m.len());
            match std::fs::remove_file(&location) {
                Ok(()) => self.storage.give_back(size),
                Err(e) => tracing::warn!("cannot delete an upload: {e}"),
            }
        }
        for item in self.dj.snapshot().queue {
            if self.library.get(&item.track.id).is_none() {
                self.dj.remove(item.id);
            }
        }
    }

    /// A session with full rights, for the page on the host phone itself.
    pub fn host_token(&self) -> Result<String, Failure> {
        let opened = self.inner.lock().sessions.open(
            &self.host_name,
            Role::Host,
            ClientKind::Web,
            Ipv4Addr::LOCALHOST.into(),
            Instant::now(),
        );
        let opened = opened.map_err(Failure)?;
        self.end_sessions(opened.ended);
        Ok(opened.token)
    }

    /// The host as it appears in the checks below.
    pub fn host(&self) -> You {
        You {
            id: HOST_ID.into(),
            name: self.host_name.clone(),
            role: Role::Host,
        }
    }

    // What people can do.

    pub(crate) fn may_request(&self, from: IpAddr) -> bool {
        let mut inner = self.inner.lock();
        inner.sessions.may(from, Action::Request, Instant::now())
    }

    pub(crate) fn open_session(
        &self,
        request: &SessionRequest,
        from: IpAddr,
    ) -> Result<SessionResponse, Failure> {
        let name = clean_name(&request.name).ok_or(Failure(ErrorCode::BadRequest))?;
        let reserved = name.to_lowercase() == self.host_name.to_lowercase()
            || name.to_uppercase().starts_with(DJ_PREFIX);
        let now = Instant::now();
        let opened = {
            let mut inner = self.inner.lock();
            let Inner {
                sessions, settings, ..
            } = &mut *inner;
            sessions
                .check_pin(from, request.pin.as_deref(), &settings.pin, now)
                .and_then(|role| match role {
                    Role::Member if reserved => Err(ErrorCode::NameTaken),
                    role => sessions.open(&name, role, request.client, from, now),
                })
                .map_err(Failure)?
        };
        self.end_sessions(opened.ended);
        Ok(SessionResponse {
            token: opened.token,
            you: opened.you,
        })
    }

    pub(crate) fn who(&self, token: &str) -> Result<You, Failure> {
        let mut inner = self.inner.lock();
        let session = inner
            .sessions
            .touch(token, Instant::now())
            .ok_or(Failure(ErrorCode::Unauthorized))?;
        Ok(session.you.clone())
    }

    pub(crate) fn limit(&self, token: &str, action: Action) -> Result<(), Failure> {
        let now = Instant::now();
        let mut inner = self.inner.lock();
        let session = inner.sessions.touch(token, now);
        let from = session.ok_or(Failure(ErrorCode::Unauthorized))?.address;
        if inner.sessions.may(from, action, now) {
            Ok(())
        } else {
            Err(Failure(ErrorCode::RateLimited))
        }
    }

    pub fn state(&self, you: You) -> HubState {
        let inner = self.inner.lock();
        let (app, race) = (inner.music.app.as_ref(), inner.runs.race());
        let (app, race, races) = if you.role >= Role::Member {
            (app.cloned(), race, inner.runs.older().to_vec())
        } else {
            let race = race.as_ref().map(Race::for_guests);
            (app.map(OtherApp::for_guests), race, Vec::new())
        };
        HubState {
            hub: HubInfo {
                host_name: self.host_name.clone(),
                version: env!("CARGO_PKG_VERSION").into(),
                url: self.url.clone(),
                short_url: inner.short_url.clone(),
                voice_address: inner.voice_server.address.clone(),
                voice_port: inner.voice_server.port,
                online: inner.voice.online,
                app_download: self.app_file.is_some(),
                needs_pin: !inner.settings.pin.is_empty(),
                max_upload_mb: inner.settings.max_upload_mb,
                riders_control: inner.settings.riders_control,
            },
            you,
            channels: inner.voice.channels.clone(),
            members: inner.members.clone(),
            player: inner.music.player.clone(),
            queue: inner.music.queue.clone(),
            app,
            race,
            races,
            now: now_ms(),
        }
    }

    pub(crate) fn identity(&self, nonce: &str) -> Result<HubIdentity, Failure> {
        if nonce.len() > 64 {
            return Err(Failure(ErrorCode::BadRequest));
        }
        let identity = self.signer.prove(&self.url, nonce);
        identity.ok_or(Failure(ErrorCode::Internal))
    }

    pub fn voice_server(&self) -> VoiceServer {
        self.inner.lock().voice_server.clone()
    }

    pub fn chat_page(&self, before: Option<u64>, limit: usize) -> ChatPage {
        self.inner.lock().chat.page(before, limit)
    }

    pub fn send_chat(&self, you: &You, text: &str) -> Result<(), Failure> {
        let text = clean(text, MAX_CHAT_CHARS);
        if text.is_empty() {
            return Err(Failure(ErrorCode::BadRequest));
        }
        // Only the host's own session may speak without the `[Web]` mark.
        let source = if you.role == Role::Host {
            ChatSource::Voice
        } else {
            ChatSource::Web
        };
        self.add_chat(&you.name, &text, source);
        self.backend.relay_chat(source, &you.name, &text);
        self.hear(&you.name, &text, you.role == Role::Host);
        Ok(())
    }

    /// Starts the race again from zero. Everybody gets the rules in the chat.
    pub fn start_race(
        &self,
        slope: Option<String>,
        course_m: Option<u32>,
        korean: bool,
    ) -> Result<(), Failure> {
        if course_m.is_some_and(|m| !COURSE_M.contains(&m)) {
            return Err(Failure(ErrorCode::BadRequest));
        }
        let slope = slope
            .map(|name| clean(&name, MAX_SLOPE_CHARS))
            .filter(|name| !name.is_empty());
        let rules = {
            let runs = &mut self.inner.lock().runs;
            runs.start(slope, course_m, korean, now_ms())
        };
        self.race_changed();
        self.older_races_changed();
        self.tell_all(ChatSource::Race, &rules);
        Ok(())
    }

    /// The slope of the race that is on, when the host knows it only now. `id` is the race that
    /// the host means, so a late answer cannot change a newer one.
    pub fn set_race_slope(&self, id: u64, name: &str, course_m: u32) -> Result<(), Failure> {
        let name = clean(name, MAX_SLOPE_CHARS);
        if name.is_empty() || !COURSE_M.contains(&course_m) {
            return Err(Failure(ErrorCode::BadRequest));
        }
        let news = self.inner.lock().runs.set_slope(id, name, course_m);
        if let Some(news) = news {
            self.race_changed();
            self.tell_all(ChatSource::Race, &news);
        }
        Ok(())
    }

    pub fn stop_race(&self) {
        let result = self.inner.lock().runs.stop();
        if let Some(result) = result {
            self.race_changed();
            self.older_races_changed();
            self.tell_all(ChatSource::Race, &result);
        }
    }

    /// The race goes on with an empty ranking. The old one is kept.
    pub fn reset_race(&self) {
        let result = self.inner.lock().runs.reset(now_ms());
        if let Some(result) = result {
            self.race_changed();
            self.older_races_changed();
            self.tell_all(ChatSource::Race, &result);
        }
    }

    pub fn delete_race(&self, id: u64) {
        if self.inner.lock().runs.delete(id) {
            self.older_races_changed();
        }
    }

    /// The host stands at the bottom and records the run of a rider.
    pub fn mark_run(&self, member_id: &str, mark: RunMark) -> Result<(), Failure> {
        let name = {
            let inner = self.inner.lock();
            let member = inner.members.iter().find(|m| m.id == member_id);
            let member = member.ok_or(Failure(ErrorCode::NotFound))?;
            if member.kind == MemberKind::Dj {
                return Err(Failure(ErrorCode::Forbidden));
            }
            member.name.clone()
        };
        self.mark(&name, mark);
        Ok(())
    }

    fn mark(&self, name: &str, mark: RunMark) {
        let now = Instant::now();
        let answer = self.inner.lock().runs.mark(name, mark, now, now_ms());
        self.refresh_members();
        if let Some(answer) = answer {
            self.race_changed();
            self.tell_all(ChatSource::Race, &answer);
        }
    }

    /// Looks for a command in what somebody has written, and answers it for everybody.
    fn hear(&self, name: &str, text: &str, is_host: bool) {
        let Some((command, korean)) = command::parse(text) else {
            return;
        };
        match command {
            Command::Go => return self.mark(name, RunMark::Go),
            Command::Goal => return self.mark(name, RunMark::Goal),
            Command::Cancel => {
                let answer = self.inner.lock().runs.cancel(name);
                self.refresh_members();
                return self.tell_all(ChatSource::Race, &answer);
            }
            _ => {}
        }
        let (answer, skips) = {
            let inner = &mut *self.inner.lock();
            let now = Instant::now();
            // Two riders often have the same idea. That must not skip two songs.
            if inner
                .answered
                .is_some_and(|(last, at)| last == command && now - at < ONE_ANSWER_WITHIN)
            {
                return;
            }
            inner.answered = Some((command, now));
            let korean = korean || inner.runs.is_korean();
            let (player, app) = (&inner.music.player, inner.music.app.as_ref());
            match command {
                Command::Rank => (inner.runs.rank(korean), false),
                Command::Help => (command::help(korean), false),
                Command::CurrentTrack => {
                    let since = now - inner.music_at;
                    (command::current_track(player, app, since, korean), false)
                }
                Command::NextTrack => {
                    let can = app.is_none_or(|app| app.name.is_some());
                    let skip = match &player.item {
                        _ if !is_host && !inner.settings.riders_control => Skip::NotAllowed,
                        Some(item) if can => Skip::Done {
                            skipped: item.track.title.clone(),
                        },
                        _ => Skip::Impossible,
                    };
                    let done = matches!(skip, Skip::Done { .. });
                    (command::next_track(&skip, korean), done)
                }
                Command::Go | Command::Goal | Command::Cancel | Command::Unknown => {
                    (command::unknown(korean), false)
                }
            }
        };
        if skips {
            self.dj.act(PlayerAction::Next);
        }
        self.tell_all(ChatSource::Info, &answer);
    }

    fn race_changed(&self) {
        let race = self.inner.lock().runs.race();
        self.send(&ServerEvent::Race { race });
        self.refresh_members();
    }

    fn older_races_changed(&self) {
        let races = self.inner.lock().runs.older().to_vec();
        self.send(&ServerEvent::Races { races });
    }

    /// Writes into the chat of the hub and into the voice channel.
    fn tell_all(&self, source: ChatSource, text: &str) {
        self.add_chat(HUB_NAME, text, source);
        self.backend.relay_chat(source, HUB_NAME, text);
    }

    pub fn queue(&self) -> Vec<QueueItem> {
        self.inner.lock().music.queue.clone()
    }

    pub fn add_to_queue(&self, you: &You, track_id: &str) -> Result<QueueItem, Failure> {
        self.dj
            .add(track_id, &you.name, &you.id)
            .map_err(|e| match e {
                DjError::NotFound => Failure(ErrorCode::NotFound),
                DjError::QueueFull => Failure(ErrorCode::QueueFull),
            })
    }

    pub fn remove_from_queue(&self, you: &You, id: u64) -> Result<(), Failure> {
        let item = self.dj.queue_item(id).ok_or(Failure(ErrorCode::NotFound))?;
        if you.role != Role::Host && item.added_by_id != you.id {
            return Err(Failure(ErrorCode::Forbidden));
        }
        self.dj.remove(id);
        Ok(())
    }

    pub fn move_in_queue(&self, change: &MoveInQueue) -> Result<(), Failure> {
        if self.dj.move_to(change.id, change.to as usize) {
            Ok(())
        } else {
            Err(Failure(ErrorCode::NotFound))
        }
    }

    pub fn player(&self, you: &You, action: PlayerAction) -> Result<(), Failure> {
        {
            let inner = self.inner.lock();
            let for_members =
                inner.settings.riders_control && !matches!(action, PlayerAction::Volume { .. });
            if you.role != Role::Host && !(for_members && you.role == Role::Member) {
                return Err(Failure(ErrorCode::Forbidden));
            }
            // The other app gets nothing but songs that it has offered itself.
            if let PlayerAction::Jump { song } = &action {
                let mut offered = inner.music.app.iter().flat_map(|a| &a.playlist);
                if !offered.any(|s| s.id == *song) {
                    return Err(Failure(ErrorCode::NotFound));
                }
            }
        }
        self.dj.act(action);
        Ok(())
    }

    pub(crate) fn vote_skip(&self, token: &str) {
        let voter = self.inner.lock().sessions.voter_for(token);
        if let Some(voter) = voter {
            self.dj.vote_skip(&voter);
        }
    }

    pub(crate) fn set_telemetry(&self, token: &str, telemetry: Telemetry) {
        if let Some(session) = self.inner.lock().sessions.get(token) {
            session.telemetry = Some(telemetry);
            session.left = false;
        }
        self.refresh_members();
    }

    pub(crate) fn goodbye(&self, token: &str) {
        if let Some(session) = self.inner.lock().sessions.get(token) {
            session.left = true;
        }
        self.refresh_members();
    }

    /// Removes a person from the voice server or from the page.
    pub fn kick(&self, member_id: &str) -> Result<(), Failure> {
        let (session, name) = {
            let inner = self.inner.lock();
            let member = inner.members.iter().find(|m| m.id == member_id);
            let member = member.ok_or(Failure(ErrorCode::NotFound))?;
            if member.is_host || member.kind == MemberKind::Dj {
                return Err(Failure(ErrorCode::Forbidden));
            }
            (members::parse_voice_id(member_id), member.name.clone())
        };
        if let Some(session) = session {
            self.backend.kick(session);
        }
        let ended = self
            .inner
            .lock()
            .sessions
            .remove_name(&name, Instant::now());
        self.end_sessions(ended);
        self.refresh_members();
        Ok(())
    }

    // Live connections.

    pub(crate) fn attach(&self, token: &str) -> Result<You, Failure> {
        let you = {
            let mut inner = self.inner.lock();
            let session = inner
                .sessions
                .touch(token, Instant::now())
                .ok_or(Failure(ErrorCode::Unauthorized))?;
            session.sockets += 1;
            session.left = false;
            session.you.clone()
        };
        self.refresh_members();
        Ok(you)
    }

    pub(crate) fn detach(&self, token: &str, was_listening: bool) {
        if let Some(session) = self.inner.lock().sessions.get(token) {
            session.sockets = session.sockets.saturating_sub(1);
            session.listening = session.listening.saturating_sub(u32::from(was_listening));
        }
        self.refresh_members();
    }

    /// Starts or stops the sound for one connection. The caller makes sure that
    /// `on` really changes. Everybody is told when a person starts.
    pub(crate) fn set_listening(&self, token: &str, on: bool) -> Result<(), Failure> {
        let now = Instant::now();
        let started = {
            let mut inner = self.inner.lock();
            let listeners = inner.sessions.listeners();
            let limit = inner.settings.max_listeners;
            let session = inner.sessions.touch(token, now);
            let session = session.ok_or(Failure(ErrorCode::Unauthorized))?;
            if !on {
                session.listening = session.listening.saturating_sub(1);
                None
            } else if session.you.role < Role::Member {
                return Err(Failure(ErrorCode::Forbidden));
            } else {
                let (you, from) = (session.you.clone(), session.address);
                // Nobody may listen unannounced, so the limit stops the start
                // itself and not only the message about it.
                if listeners >= limit || !inner.sessions.may(from, Action::Listen, now) {
                    return Err(Failure(ErrorCode::RateLimited));
                }
                if let Some(session) = inner.sessions.get(token) {
                    session.listening += 1;
                }
                inner.sessions.announce(&you.id, now).then_some(you.name)
            }
        };
        self.refresh_members();
        if let Some(name) = started {
            let text = format!("{name} started listening");
            self.add_chat(&name, &text, ChatSource::System);
            self.backend.relay_chat(ChatSource::System, HUB_NAME, &text);
        }
        Ok(())
    }

    pub(crate) fn housekeeping(self: &Arc<Self>) {
        self.remove_old_chat();
        let unsaved = {
            let mut inner = self.inner.lock();
            inner.sessions.forget_old(Instant::now());
            inner.runs.forget_old(Instant::now());
            inner.chat.is_unsaved() || inner.runs.is_unsaved()
        };
        self.refresh_members();
        if unsaved {
            let hub = self.clone();
            tokio::task::spawn_blocking(move || hub.save_now());
        }
    }

    pub(crate) fn close(&self) {
        if self.settings().chat_keep == ChatKeep::Session {
            self.clear_chat();
        }
        self.closed.send_replace(true);
        self.save_now();
    }

    /// Returns when the hub has stopped. Everything that holds a connection has
    /// to wait for this too, or browsers stay with a hub that nobody sees.
    pub(crate) async fn closed(&self) {
        let _ = self.closed.subscribe().wait_for(|closed| *closed).await;
    }

    fn add_chat(&self, from: &str, text: &str, source: ChatSource) {
        let message = self
            .inner
            .lock()
            .chat
            .add(now_ms(), from, text.into(), source);
        self.send(&ServerEvent::Chat { message });
    }

    fn refresh_members(&self) {
        let (changed, ranges, voters) = {
            let mut inner = self.inner.lock();
            let people = inner.sessions.presences();
            let mut fresh = members::build(&inner.voice, &people, &inner.talking, Instant::now());
            for member in &mut fresh {
                (member.run, member.run_since) = inner.runs.of(&member.name);
            }
            let ranges: Vec<_> = fresh
                .iter()
                .filter_map(|new| {
                    let old = inner.members.iter().find(|old| old.id == new.id)?;
                    (old.at_risk != new.at_risk).then(|| (new.name.clone(), new.at_risk))
                })
                .collect();
            let voters = inner.sessions.voters();
            let changed = inner.members != fresh;
            if changed {
                inner.members.clone_from(&fresh);
            }
            (changed.then_some(fresh), ranges, voters)
        };
        self.dj.set_people(voters);
        if let Some(members) = changed {
            self.send(&ServerEvent::Members { members });
        }
        for (name, at_risk) in ranges {
            self.announce_range(
                &name,
                if at_risk {
                    RangeChange::AtRisk
                } else {
                    RangeChange::Back
                },
            );
        }
    }

    fn end_sessions(&self, tokens: Vec<String>) {
        for token in tokens {
            let _ = self.live.send(Live::Closed(token));
        }
    }

    fn send_state(&self) {
        self.backend.on_event(&ServerEvent::State {
            state: Box::new(self.state(self.host())),
        });
        let _ = self.live.send(Live::State);
    }

    fn send(&self, event: &ServerEvent) {
        self.backend.on_event(event);
        let Some(json) = write(event) else { return };
        let for_guests = match event {
            ServerEvent::Chat { .. }
            | ServerEvent::ChatRemoved { .. }
            | ServerEvent::Races { .. } => None,
            ServerEvent::Race { race } => write(&ServerEvent::Race {
                race: race.as_ref().map(Race::for_guests),
            }),
            ServerEvent::App { app } => write(&ServerEvent::App {
                app: app.as_ref().map(OtherApp::for_guests),
            }),
            _ => Some(json.clone()),
        };
        // Sending fails only when nobody is connected.
        let _ = self.live.send(Live::Event { json, for_guests });
    }
}

fn write(event: &ServerEvent) -> Option<Utf8Bytes> {
    serde_json::to_string(event)
        .inspect_err(|e| tracing::error!("cannot write an event: {e}"))
        .ok()
        .map(Utf8Bytes::from)
}

fn now_ms() -> u64 {
    let now = SystemTime::now().duration_since(UNIX_EPOCH);
    now.unwrap_or_default().as_millis() as u64
}

fn save_chat(path: &std::path::Path, messages: &impl serde::Serialize) {
    if let Err(e) = wifivc_common::store::save(path, messages) {
        tracing::warn!("cannot save the chat: {e}");
    }
}
