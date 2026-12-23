//! The shared middle of the engine: who is connected, what the screens show,
//! and how news reach the app.

use std::collections::{BTreeSet, HashMap};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use parking_lot::Mutex;
use tokio::runtime::Handle;
use tokio::sync::Notify;
use wifivc_common::model::{
    ChatMessage, ChatPage, ChatSource, ErrorCode, HubState, Member, MemberKind, RangeChange, Role,
    Telemetry,
};
use wifivc_common::text::{MAX_CHAT_CHARS, clean, escape_html};
use wifivc_hub::marker::HubMarker;
use wifivc_hub::{VoiceView, build_members, parse_voice_id, sort_members, voice_id};
use wifivc_mumble::{Identity, TextTarget};

use crate::host::{Host, Stage};
use crate::names;
use crate::pins::Pins;
use crate::rider::RiderHub;
use crate::riders::Riders;
use crate::signal::SignalWatch;
use crate::types::{HubView, Link, Listener, Notice, RoomError, RoomState, ServerProfile};
use crate::voice::Voice;

/// The screens get at most 20 updates per second.
const PUBLISH_EVERY: Duration = Duration::from_millis(50);
const LOCAL_CHAT: usize = 500;

pub(crate) struct Core {
    pub runtime: Handle,
    pub listener: Arc<dyn Listener>,
    pub folder: PathBuf,
    pub identity: Identity,
    pub voice: Voice,
    pub riders: Mutex<Riders>,
    pub signal: Mutex<SignalWatch>,
    /// Battery and signal of this phone.
    pub telemetry: Mutex<Option<Telemetry>>,
    pub pins: Pins,
    /// The voice server of this connection, and my name there.
    pub profile: Mutex<Option<ServerProfile>>,
    pub fingerprint: Mutex<Option<String>>,
    link: Mutex<Link>,
    gains: Mutex<HashMap<String, f32>>,
    host: Mutex<Option<Arc<Host>>>,
    rider: Mutex<Option<Arc<RiderHub>>>,
    /// Hubs that were announced while this phone already had one.
    offers: Mutex<Vec<HubMarker>>,
    /// Chat without a hub.
    chat: Mutex<Vec<ChatMessage>>,
    changed: Notify,
}

impl Core {
    pub fn new(
        runtime: Handle,
        listener: Arc<dyn Listener>,
        folder: PathBuf,
        identity: Identity,
    ) -> Arc<Self> {
        let pins = Pins::load(folder.join("pins.json"));
        let core = Arc::new(Self {
            runtime: runtime.clone(),
            listener,
            folder,
            identity,
            voice: Voice::new(),
            riders: Mutex::default(),
            signal: Mutex::new(SignalWatch::new()),
            telemetry: Mutex::default(),
            pins,
            offers: Mutex::default(),
            profile: Mutex::default(),
            fingerprint: Mutex::default(),
            link: Mutex::new(Link::Offline),
            gains: Mutex::default(),
            host: Mutex::default(),
            rider: Mutex::default(),
            chat: Mutex::default(),
            changed: Notify::new(),
        });
        runtime.spawn(publish(core.clone()));
        core
    }

    /// Asks for a fresh state on the screens.
    pub fn changed(&self) {
        self.changed.notify_one();
    }

    pub fn notify(&self, notice: Notice) {
        match &notice {
            Notice::PrivateText { .. } => tracing::info!("a private text"),
            notice => tracing::info!("{notice:?}"),
        }
        self.listener.on_notice(notice);
        self.changed();
    }

    pub fn set_link(&self, link: Link) {
        *self.link.lock() = link;
        self.changed();
    }

    pub fn my_name(&self) -> String {
        let profile = self.profile.lock();
        profile
            .as_ref()
            .map_or_else(String::new, |p| p.name.clone())
    }

    pub fn host(&self) -> Option<Arc<Host>> {
        self.host.lock().clone()
    }

    /// Brings the DJ of this phone into my channel, or off the server.
    pub fn lead_dj(&self) {
        let Some(host) = self.host() else { return };
        let stage = self.voice.client().and_then(|client| {
            let profile = self.profile.lock().clone()?;
            Some(Stage {
                host: profile.host,
                port: profile.port,
                password: profile.password,
                fingerprint: client.fingerprint().into(),
                channel_id: client.with_model(|m| m.me().map(|u| u.channel_id))?,
            })
        });
        host.lead_dj(stage);
    }

    /// Returns the old host, so that the caller drops it without any lock.
    #[must_use]
    pub fn set_host(&self, host: Option<Arc<Host>>) -> Option<Arc<Host>> {
        let old = std::mem::replace(&mut *self.host.lock(), host);
        self.changed();
        old
    }

    pub fn rider(&self) -> Option<Arc<RiderHub>> {
        self.rider.lock().clone()
    }

    pub fn set_rider(&self, rider: Option<Arc<RiderHub>>) {
        let old = std::mem::replace(&mut *self.rider.lock(), rider);
        if let Some(old) = old {
            old.stop();
        }
        self.changed();
    }

    /// Remembers a volume by name, because sessions come and go.
    pub fn set_gain(&self, name: &str, gain: f32) {
        self.gains.lock().insert(name.into(), gain);
        let Some(client) = self.voice.client() else {
            return;
        };
        let sessions: Vec<u32> = client.with_model(|m| {
            let mut users = Vec::from_iter(m.users.values());
            users.retain(|u| names::display(&u.name) == name);
            users.iter().map(|u| u.session).collect()
        });
        for session in sessions {
            self.apply_gain(session, name);
        }
    }

    pub fn apply_gain(&self, session: u32, name: &str) {
        // While another app's music is captured, the host hears it directly.
        let captured = self
            .host()
            .is_some_and(|h| h.dj().is_capturing() && h.dj_session() == Some(session));
        let gain = self.gains.lock().get(name).copied().unwrap_or(1.0);
        self.voice
            .set_gain(session, if captured { 0.0 } else { gain });
    }

    /// Call it after anything on the voice server changed.
    pub fn voice_changed(&self) {
        if let Some(host) = self.host() {
            host.hub().set_voice(self.view(Some(&host)));
        }
        self.changed();
    }

    fn view(&self, host: Option<&Arc<Host>>) -> VoiceView {
        let Some(client) = self.voice.client() else {
            return VoiceView::default();
        };
        let host = host.map(|h| names::HostView {
            dj: h.dj_session(),
            telemetry: self.telemetry.lock().clone(),
        });
        client.with_model(|m| names::view(m, host))
    }

    fn hub_state(&self) -> Option<HubState> {
        if let Some(host) = self.host() {
            return Some(host.hub().state(host.hub().host()));
        }
        self.rider()?.state()
    }

    fn hub_view(&self, state: Option<&HubState>) -> Option<HubView> {
        let is_mine = self.host().is_some();
        let (host_name, url) = match (state, self.rider()) {
            (Some(state), _) => (state.hub.host_name.clone(), state.hub.url.clone()),
            (None, Some(rider)) => (rider.host_name.clone(), rider.url.clone()),
            (None, None) => return None,
        };
        Some(HubView {
            host_name,
            url,
            short_url: state.and_then(|s| s.hub.short_url.clone()),
            is_mine,
            role: state.map(|s| s.you.role),
            my_id: state.map(|s| s.you.id.clone()),
            riders_control: state.is_some_and(|s| s.hub.riders_control),
        })
    }

    fn room(&self, talking: &BTreeSet<u32>) -> RoomState {
        let client = self.voice.client();
        let view = self.view(self.host().as_ref());
        let mut members = build_members(&view, &[], talking, Instant::now());
        let my_id = client.as_ref().map(|c| voice_id(c.session()));
        if let Some(me) = members.iter_mut().find(|m| Some(&m.id) == my_id.as_ref()) {
            me.kind = MemberKind::App;
        }
        let hub = self.hub_state();
        if let Some(hub) = &hub {
            add_hub_knowledge(&mut members, &hub.members);
        }
        let (muted, deafened, on_air, mic_wanted) = self.voice.mic_state();
        RoomState {
            link: self.link.lock().clone(),
            fingerprint: self.fingerprint.lock().clone(),
            my_id,
            channel_id: client.and_then(|c| c.with_model(|m| m.me().map(|u| u.channel_id))),
            channels: view.channels,
            members,
            talking: on_air,
            mic_wanted,
            muted,
            deafened,
            hub: self.hub_view(hub.as_ref()),
            player: hub.as_ref().map(|h| h.player.clone()),
            queue: hub.as_ref().map(|h| h.queue.clone()).unwrap_or_default(),
            race: hub.as_ref().and_then(|h| h.race.clone()),
            races: hub.as_ref().map(|h| h.races.clone()).unwrap_or_default(),
            app: hub.and_then(|h| h.app),
            signal: self.signal.lock().level(),
        }
    }

    // Chat.

    /// A message from the voice channel, already as plain text.
    pub fn chat_received(&self, name: &str, text: &str) {
        if text.is_empty() {
            return;
        }
        if let Some(host) = self.host() {
            host.hub().chat_from_voice(name, text);
        } else if !self.hub_hears_my_channel() {
            self.add_local_chat(name, text);
        }
    }

    pub async fn send_chat(&self, text: &str) -> Result<(), RoomError> {
        let text = clean(text, MAX_CHAT_CHARS);
        if text.is_empty() {
            return Ok(());
        }
        if let Some(host) = self.host() {
            return Ok(host.hub().send_chat(&host.hub().host(), &text)?);
        }
        // The hub hears the voice channel and shows the message to everybody.
        let hub_hears = self.hub_hears_my_channel();
        let said = self.say(&escape_html(&text));
        match self.member_hub() {
            _ if hub_hears => Ok(()),
            Some(hub) => hub.send_chat(&text).await,
            None if said => {
                self.add_local_chat(&self.my_name(), &text);
                Ok(())
            }
            None => Err(RoomError::Refused {
                code: ErrorCode::Offline,
            }),
        }
    }

    pub async fn chat_history(&self, before: Option<u64>) -> Result<ChatPage, RoomError> {
        if let Some(host) = self.host() {
            return Ok(host.hub().chat_page(before, 50));
        }
        if let Some(hub) = self.member_hub() {
            return hub.chat_page(before).await;
        }
        Ok(ChatPage {
            messages: self.chat.lock().clone(),
            has_more: false,
        })
    }

    /// Writes HTML into my voice channel. Returns false without a connection.
    pub fn say(&self, html: &str) -> bool {
        let Some(client) = self.voice.client() else {
            return false;
        };
        let channel = client.with_model(|m| m.me().map(|u| u.channel_id));
        if let Some(channel) = channel {
            client.send_text(TextTarget::Channel(channel), html);
        }
        channel.is_some()
    }

    fn member_hub(&self) -> Option<Arc<RiderHub>> {
        let hub = self.rider()?;
        let is_member = hub.state().is_some_and(|s| s.you.role >= Role::Member);
        is_member.then_some(hub)
    }

    /// True when the host is in my channel, so that its hub sees my messages.
    fn hub_hears_my_channel(&self) -> bool {
        let Some(state) = self.member_hub().and_then(|hub| hub.state()) else {
            return false;
        };
        let host = state.members.iter().find(|m| m.is_host);
        let Some(session) = host.and_then(|m| parse_voice_id(&m.id)) else {
            return false;
        };
        self.voice.client().is_some_and(|client| {
            client.with_model(|m| {
                let host = m.users.get(&session).map(|u| u.channel_id);
                host.is_some() && host == m.me().map(|u| u.channel_id)
            })
        })
    }

    fn add_local_chat(&self, name: &str, text: &str) {
        let message = {
            let mut chat = self.chat.lock();
            let now = SystemTime::now()
                .duration_since(UNIX_EPOCH)
                .unwrap_or_default()
                .as_millis() as u64;
            let message = ChatMessage {
                id: chat.last().map_or(now, |m| now.max(m.id + 1)),
                at: now,
                from: name.into(),
                text: text.into(),
                source: ChatSource::Voice,
            };
            chat.push(message.clone());
            if chat.len() > LOCAL_CHAT {
                chat.remove(0);
            }
            message
        };
        self.listener.on_chat(message);
    }

    // The hub of another phone.

    /// Anybody can announce a hub. So this takes one only while there is none,
    /// and leaves the rest to the rider. An offer also gets its chance when the
    /// current hub stays away.
    pub fn hub_announced(self: &Arc<Self>, marker: HubMarker) {
        let rider = self.rider();
        let (url, connected) = match (self.host(), &rider) {
            (Some(host), _) => (host.url().to_string(), true),
            (None, Some(rider)) => (rider.url.clone(), rider.state().is_some()),
            (None, None) => return self.use_hub(marker, None),
        };
        if url == marker.url {
            return;
        }
        {
            let mut offers = self.offers.lock();
            offers.retain(|o| o.host != marker.host);
            offers.push(marker.clone());
        }
        if connected {
            self.notify(Notice::OtherHost {
                host_name: marker.host,
                url: marker.url,
            });
        }
    }

    /// `pin` comes from a hub that this phone trusts and that sent it here. It
    /// counts only when the new hub proves the id of `marker`.
    pub fn use_hub(self: &Arc<Self>, marker: HubMarker, pin: Option<String>) {
        if self.host().is_some() || self.rider().is_some_and(|r| r.url == marker.url) {
            return;
        }
        self.notify(Notice::HubFound {
            host_name: marker.host.clone(),
        });
        self.set_rider(Some(RiderHub::start(self, marker, pin)));
    }

    /// Finds out what is known about the hub at an address. The name counts only
    /// when the voice server has confirmed the sender, see `names`. Two hubs
    /// that claim one address are both nothing.
    pub fn look_up_hub(&self, url: String, id: Option<String>) -> HubMarker {
        let offers = self.offers.lock();
        let mut fitting = offers
            .iter()
            .filter(|o| o.url == url && (id.is_none() || o.id == id));
        match (fitting.next(), fitting.next()) {
            (Some(offer), None) => offer.clone(),
            _ => HubMarker {
                host: url.trim_start_matches("http://").into(),
                url,
                id,
            },
        }
    }

    /// Forgets everything about hubs, for another voice server.
    pub fn leave_hub(&self) {
        self.set_rider(None);
        self.offers.lock().clear();
    }

    /// Takes another hub when the current one stays away.
    pub fn next_offer(&self, instead_of: &str) -> Option<HubMarker> {
        let mut offers = self.offers.lock();
        offers.retain(|o| o.url != instead_of);
        offers.pop()
    }

    /// Tells the app about another rider, unless it heard the same just now.
    pub fn rider_alert(&self, name: &str, change: RangeChange) {
        let change = self.riders.lock().alert(name, change, Instant::now());
        if let Some(change) = change {
            self.notify(Notice::Rider {
                name: name.into(),
                change,
            });
        }
    }
}

/// Adds what only the hub knows to what this phone sees by itself.
fn add_hub_knowledge(members: &mut Vec<Member>, from_hub: &[Member]) {
    for theirs in from_hub {
        if parse_voice_id(&theirs.id).is_none() {
            members.push(theirs.clone());
        } else if let Some(mine) = members.iter_mut().find(|m| m.id == theirs.id) {
            mine.kind = theirs.kind;
            mine.is_host = theirs.is_host;
            mine.listening = theirs.listening;
            mine.battery = theirs.battery;
            mine.signal_dbm = theirs.signal_dbm;
            mine.at_risk = theirs.at_risk;
            mine.run = theirs.run;
            mine.run_since = theirs.run_since;
        }
    }
    sort_members(members);
}

/// Sends the state to the screens. Sleeps while nothing happens.
async fn publish(core: Arc<Core>) {
    let mut last: Option<RoomState> = None;
    let mut last_talking = BTreeSet::new();
    loop {
        let talking = core.voice.talking();
        if talking != last_talking {
            if let Some(host) = core.host() {
                host.hub().set_talking(talking.clone());
            }
            last_talking.clone_from(&talking);
        }
        let state = core.room(&talking);
        if last.as_ref() != Some(&state) {
            core.listener.on_state(state.clone());
            last = Some(state);
        }
        if talking.is_empty() {
            core.changed.notified().await;
        }
        tokio::time::sleep(PUBLISH_EVERY).await;
    }
}
