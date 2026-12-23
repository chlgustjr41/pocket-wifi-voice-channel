//! The connection of a rider phone to the hub on the host phone.

use std::sync::atomic::{AtomicBool, AtomicI64, Ordering::Relaxed};
use std::sync::{Arc, Weak};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use futures_util::{SinkExt, StreamExt};
use parking_lot::Mutex;
use reqwest::redirect::Policy;
use reqwest::{Method, StatusCode};
use serde::Serialize;
use serde::de::DeserializeOwned;
use serde_json::json;
use tokio::net::TcpStream;
use tokio::sync::{Notify, watch};
use tokio::time::{MissedTickBehavior, interval, timeout};
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{MaybeTlsStream, WebSocketStream, connect_async};
use wifivc_common::model::*;
use wifivc_common::proof;
use wifivc_hub::marker::{self, HubMarker};

use crate::RoomError;
use crate::state::Core;
use crate::types::Notice;

const ANSWER_WITHIN: Duration = Duration::from_secs(8);
const PING_EVERY: Duration = Duration::from_secs(5);
const TELEMETRY_EVERY: Duration = Duration::from_secs(15);
/// The hub answers every ping, so this much silence means it is gone.
const DEAD_AFTER: Duration = Duration::from_secs(12);
const BACKOFF_S: [u64; 4] = [1, 2, 4, 8];
/// Then a hub that somebody else has announced gets its chance.
const TRIES_BEFORE_ANOTHER: usize = 3;

type Socket = WebSocketStream<MaybeTlsStream<TcpStream>>;

pub struct RiderHub {
    pub url: String,
    pub host_name: String,
    http: reqwest::Client,
    token: Mutex<Option<String>>,
    state: Mutex<Option<HubState>>,
    /// How many milliseconds the clock of this phone is ahead of the host.
    clock_ahead: AtomicI64,
    stop: watch::Sender<bool>,
    new_pin: Notify,
    asked_for_pin: AtomicBool,
    /// The hub must prove exactly this, if it is known.
    expected_id: Option<String>,
    /// Known after the hub has proved who it is.
    id: Mutex<Option<String>>,
    /// The PIN of the hub that sent this phone here.
    inherited_pin: Mutex<Option<String>>,
}

impl RiderHub {
    pub fn start(core: &Arc<Core>, marker: HubMarker, pin: Option<String>) -> Arc<Self> {
        let http = reqwest::Client::builder()
            .timeout(ANSWER_WITHIN)
            .no_proxy()
            // The hub never redirects, and nobody may send us elsewhere.
            .redirect(Policy::none())
            .build()
            .expect("a client without TLS needs nothing from the system");
        let hub = Arc::new(Self {
            url: marker.url,
            host_name: marker.host,
            http,
            token: Mutex::default(),
            state: Mutex::default(),
            clock_ahead: AtomicI64::new(0),
            stop: watch::channel(false).0,
            new_pin: Notify::new(),
            asked_for_pin: AtomicBool::new(false),
            inherited_pin: Mutex::new(pin.filter(|_| marker.id.is_some())),
            expected_id: marker.id,
            id: Mutex::default(),
        });
        core.runtime.spawn(hub.clone().run(Arc::downgrade(core)));
        hub
    }

    pub fn stop(&self) {
        self.stop.send_replace(true);
    }

    /// Joins again with the PIN that the rider has just typed for `hub_id`.
    pub fn new_pin(&self, hub_id: &str) {
        if self.id.lock().as_deref() == Some(hub_id) {
            self.new_pin.notify_one();
        }
    }

    /// Asks again, for a rider who has put the question off.
    pub fn ask_for_pin(&self, core: &Core) {
        if let Some(hub_id) = self.id.lock().clone() {
            let host_name = self.host_name.clone();
            core.notify(Notice::PinNeeded { host_name, hub_id });
        }
    }

    /// `None` while the hub does not answer.
    pub fn state(&self) -> Option<HubState> {
        self.state.lock().clone()
    }

    async fn run(self: Arc<Self>, core: Weak<Core>) {
        let mut stopped = self.stop.subscribe();
        let mut tries = 0;
        loop {
            let visited = tokio::select! {
                visited = self.visit(&core) => visited,
                _ = stopped.wait_for(|s| *s) => return,
            };
            let was_open = self.state.lock().take().is_some();
            match core.upgrade() {
                Some(core) => core.changed(),
                None => return,
            }
            if was_open {
                tries = 0;
            }
            if visited.is_ok() {
                continue;
            }
            if tries >= TRIES_BEFORE_ANOTHER
                && let Some(core) = core.upgrade()
                && let Some(offer) = core.next_offer(&self.url)
            {
                return core.use_hub(offer, None);
            }
            let delay = BACKOFF_S[tries.min(BACKOFF_S.len() - 1)];
            tries += 1;
            tokio::select! {
                () = tokio::time::sleep(Duration::from_secs(delay)) => {}
                () = self.new_pin.notified() => {}
                _ = stopped.wait_for(|s| *s) => return,
            }
        }
    }

    /// One visit to the hub. `Ok` means: come back at once.
    async fn visit(&self, core: &Weak<Core>) -> Result<(), RoomError> {
        let session = {
            let core = core.upgrade().ok_or(RoomError::NoHub)?;
            self.open_session(&core).await?
        };
        *self.token.lock() = Some(session.token.clone());
        let address = format!("{}/ws", self.url.replacen("http", "ws", 1));
        let unreachable = |_| RoomError::Unreachable;
        let (mut socket, _) = timeout(ANSWER_WITHIN, connect_async(address))
            .await
            .map_err(unreachable)?
            .map_err(|_| RoomError::Unreachable)?;
        let hello = ClientEvent::Hello {
            token: session.token,
        };
        send(&mut socket, &hello).await?;

        let mut pings = interval(PING_EVERY);
        let mut telemetry = interval(TELEMETRY_EVERY);
        pings.set_missed_tick_behavior(MissedTickBehavior::Delay);
        telemetry.set_missed_tick_behavior(MissedTickBehavior::Delay);
        let mut last_heard = Instant::now();
        loop {
            tokio::select! {
                message = socket.next() => {
                    let Some(Ok(message)) = message else { return Err(RoomError::Unreachable) };
                    last_heard = Instant::now();
                    if let Message::Text(text) = message
                        && let Ok(event) = serde_json::from_str(&text)
                    {
                        self.handle(&core.upgrade().ok_or(RoomError::NoHub)?, event);
                    }
                }
                _ = pings.tick() => {
                    if last_heard.elapsed() > DEAD_AFTER {
                        return Err(RoomError::Unreachable);
                    }
                    send(&mut socket, &ClientEvent::Ping).await?;
                }
                _ = telemetry.tick() => {
                    let mine = core.upgrade().and_then(|c| c.telemetry.lock().clone());
                    if let (Some(mine), Role::Member) = (mine, session.you.role) {
                        // Not important enough to end the visit.
                        let _ = self.none(Method::POST, "/api/telemetry", Some(&mine)).await;
                    }
                }
                () = self.new_pin.notified() => return Ok(()),
            }
        }
    }

    /// Asks the hub to prove who it is. Returns its id.
    async fn identify(&self) -> Result<String, RoomError> {
        let nonce = proof::new_nonce();
        let path = format!("/api/identity?nonce={nonce}");
        let answer = self.json(Method::GET, &path, None::<&()>).await?;
        let id = proof::verify(&answer, &self.url, &nonce)
            .filter(|id| self.expected_id.as_ref().is_none_or(|known| known == id))
            .ok_or_else(|| {
                tracing::warn!("a hub could not prove who it is");
                RoomError::Unreachable
            })?;
        *self.id.lock() = Some(id.clone());
        Ok(id)
    }

    /// Joins with the PIN for exactly this hub, else as a guest.
    async fn open_session(&self, core: &Core) -> Result<SessionResponse, RoomError> {
        // Nothing secret goes out before the hub has proved who it is.
        *self.token.lock() = None;
        let hub_id = self.identify().await?;
        let host_name = self.host_name.clone();
        let inherited = self.inherited_pin.lock().take();
        let request = |pin| SessionRequest {
            name: core.my_name(),
            pin,
            client: ClientKind::App,
        };
        if let Some(pin) = core.pins.get(&hub_id).or(inherited) {
            let body = request(Some(pin.clone()));
            let answer = self.json(Method::POST, "/api/session", Some(&body)).await;
            match answer {
                Ok(session) => {
                    core.pins.set(&hub_id, Some(pin));
                    return Ok(session);
                }
                Err(RoomError::Refused {
                    code: ErrorCode::WrongPin,
                }) => {
                    core.pins.set(&hub_id, None);
                    self.asked_for_pin.store(true, Relaxed);
                    let hub_id = hub_id.clone();
                    core.notify(Notice::PinWrong { host_name, hub_id });
                }
                Err(RoomError::Refused { code }) => core.notify(Notice::HubRefused { code }),
                Err(e) => return Err(e),
            }
        }
        let guest = request(None);
        let session: Result<SessionResponse, _> =
            self.json(Method::POST, "/api/session", Some(&guest)).await;
        // Once is enough. The hub may come and go many times.
        if session.as_ref().is_ok_and(|s| s.you.role == Role::Guest)
            && !self.asked_for_pin.swap(true, Relaxed)
        {
            let (host_name, hub_id) = (self.host_name.clone(), hub_id);
            core.notify(Notice::PinNeeded { host_name, hub_id });
        }
        session
    }

    fn handle(&self, core: &Arc<Core>, event: ServerEvent) {
        match event {
            ServerEvent::Chat { message } => return core.listener.on_chat(message),
            ServerEvent::ChatRemoved { until } => return core.listener.on_chat_removed(until),
            ServerEvent::Range { name, change } => return core.rider_alert(&name, change),
            ServerEvent::HubMoved { url, id, .. } => match marker::local_url(&url) {
                Some(url) => {
                    // Only to the very hub that the old one names.
                    let own = self.id.lock().clone().filter(|_| id.is_some());
                    let pin = own.and_then(|own| core.pins.get(&own));
                    return core.use_hub(core.look_up_hub(url, id), pin);
                }
                None => return tracing::warn!("the hub wants to move to a strange address"),
            },
            ServerEvent::State { mut state } => {
                let ahead = clock_ms() - state.now as i64;
                self.clock_ahead.store(ahead, Relaxed);
                self.on_my_clock(&mut state.members);
                *self.state.lock() = Some(*state);
            }
            ServerEvent::Members { mut members } => {
                self.on_my_clock(&mut members);
                self.change(|s| s.members = members);
            }
            ServerEvent::Queue { queue } => self.change(|s| s.queue = queue),
            ServerEvent::Player { player } => self.change(|s| s.player = player),
            ServerEvent::App { app } => self.change(|s| s.app = app),
            ServerEvent::Race { race } => self.change(|s| s.race = race),
            ServerEvent::Races { races } => self.change(|s| s.races = races),
            // My own ears are faster than the talk events of the hub.
            ServerEvent::Talk { .. } | ServerEvent::ListenRefused { .. } | ServerEvent::Pong => {
                return;
            }
        }
        core.changed();
    }

    /// The timer of a run counts on the clock of this phone.
    fn on_my_clock(&self, members: &mut [Member]) {
        let ahead = self.clock_ahead.load(Relaxed);
        for since in members.iter_mut().filter_map(|m| m.run_since.as_mut()) {
            *since = since.saturating_add_signed(ahead);
        }
    }

    fn change(&self, apply: impl FnOnce(&mut HubState)) {
        if let Some(state) = &mut *self.state.lock() {
            apply(state);
        }
    }

    // Requests.

    pub async fn json<T: DeserializeOwned>(
        &self,
        method: Method,
        path: &str,
        body: Option<&impl Serialize>,
    ) -> Result<T, RoomError> {
        let answer = self.send(method, path, body).await?;
        answer.json().await.map_err(|_| RoomError::Unreachable)
    }

    pub async fn none(
        &self,
        method: Method,
        path: &str,
        body: Option<&impl Serialize>,
    ) -> Result<(), RoomError> {
        self.send(method, path, body).await.map(|_| ())
    }

    async fn send(
        &self,
        method: Method,
        path: &str,
        body: Option<&impl Serialize>,
    ) -> Result<reqwest::Response, RoomError> {
        let mut request = self.http.request(method, format!("{}{path}", self.url));
        if let Some(token) = &*self.token.lock() {
            request = request.bearer_auth(token);
        }
        if let Some(body) = body {
            request = request.json(body);
        }
        let answer = request.send().await.map_err(|_| RoomError::Unreachable)?;
        if answer.status().is_success() {
            return Ok(answer);
        }
        let fallback = match answer.status() {
            StatusCode::UNAUTHORIZED => ErrorCode::Unauthorized,
            _ => ErrorCode::Internal,
        };
        let code = answer.json::<ApiError>().await.map_or(fallback, |e| e.code);
        Err(RoomError::Refused { code })
    }

    pub async fn send_chat(&self, text: &str) -> Result<(), RoomError> {
        let body = json!({ "text": text });
        self.none(Method::POST, "/api/chat", Some(&body)).await
    }

    pub async fn chat_page(&self, before: Option<u64>) -> Result<ChatPage, RoomError> {
        let path = match before {
            Some(id) => format!("/api/chat?before={id}"),
            None => "/api/chat".into(),
        };
        self.json(Method::GET, &path, None::<&()>).await
    }

    pub async fn search(&self, query: &str, page: u32) -> Result<LibraryPage, RoomError> {
        let query: String = query.bytes().map(|b| format!("%{b:02X}")).collect();
        let path = format!("/api/library?query={query}&page={page}");
        self.json(Method::GET, &path, None::<&()>).await
    }

    pub async fn goodbye(&self) {
        // The rider leaves anyway, so a failure does not matter.
        let _ = self.none(Method::POST, "/api/goodbye", None::<&()>).await;
    }
}

fn clock_ms() -> i64 {
    let now = SystemTime::now().duration_since(UNIX_EPOCH);
    now.unwrap_or_default().as_millis() as i64
}

async fn send(socket: &mut Socket, event: &ClientEvent) -> Result<(), RoomError> {
    let text = serde_json::to_string(event).map_err(|_| RoomError::Unreachable)?;
    let sent = timeout(ANSWER_WITHIN, socket.send(Message::Text(text.into()))).await;
    match sent {
        Ok(Ok(())) => Ok(()),
        _ => Err(RoomError::Unreachable),
    }
}
