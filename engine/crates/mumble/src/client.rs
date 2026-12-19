//! One connection to a voice server.

use std::collections::BTreeMap;
use std::convert::Infallible;
use std::net::SocketAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering::Relaxed};
use std::time::{Duration, Instant};

use parking_lot::{Mutex, RwLock};
use prost::Message;
use rustls::pki_types::ServerName;
use tokio::io::{AsyncReadExt, AsyncWriteExt, ReadHalf, WriteHalf};
use tokio::net::{TcpStream, UdpSocket};
use tokio::sync::{mpsc, watch};
use tokio::task::JoinHandle;
use tokio::time::{MissedTickBehavior, interval, sleep, timeout};
use tokio_rustls::TlsConnector;
use tokio_rustls::client::TlsStream;

use crate::crypt::CryptState;
use crate::proto::{self, Control};
use crate::tls::{self, Identity};
use crate::voice::{self, Incoming, IncomingVoice};

const CONNECT_TIMEOUT: Duration = Duration::from_secs(5);
const LOGIN_TIMEOUT: Duration = Duration::from_secs(10);
const PING_INTERVAL: Duration = Duration::from_secs(3);
/// Without any control data for this long, the link is dead. The server gives up
/// after 15 s, so we notice first.
const SILENCE_LIMIT: Duration = Duration::from_secs(10);
/// Longer than the server waits for a silent client (15 s).
const GOODBYE_LIMIT: Duration = Duration::from_secs(20);
const UDP_PING_INTERVAL: Duration = Duration::from_millis(500);
/// When an answer is missing after the first time, we ask again and again in the
/// second one.
const UDP_ANSWER_WITHIN: Duration = Duration::from_millis(200);
const UDP_QUICK_PING: Duration = Duration::from_millis(100);
/// So many pings in a row without an answer mean that UDP is dead. A weak link
/// loses single ones, and there UDP is still better than TCP.
const UDP_IS_DEAD: u32 = 8;
const UDP_RETRY_INTERVAL: Duration = Duration::from_secs(2);
/// Guards against a broken or hostile server asking us to buffer gigabytes.
const MAX_FRAME: usize = 8 * 1024 * 1024;
/// 1.2.4: the newest version that still uses the classic voice format.
const PROTOCOL_VERSION: u32 = 1 << 16 | 2 << 8 | 4;
/// DSCP "expedited forwarding": Wi-Fi sends these packets in the voice queue.
const VOICE_TOS: u32 = 0xb8;

/// Receives everything that happens on a connection. Called from the network
/// task, so implementations must return quickly.
pub trait Handler: Send + Sync + 'static {
    fn on_event(&self, event: Event);
    fn on_voice(&self, voice: IncomingVoice);
}

#[derive(Clone)]
pub struct ConnectOptions {
    pub host: String,
    pub port: u16,
    pub username: String,
    pub password: String,
    /// Access tokens. uMurmur takes the admin password this way.
    pub tokens: Vec<String>,
    pub identity: Identity,
    /// The remembered certificate. `None` accepts the first one seen.
    pub pinned_fingerprint: Option<String>,
    pub force_tcp: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Channel {
    pub id: u32,
    pub parent: Option<u32>,
    pub name: String,
    pub position: i32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct User {
    pub session: u32,
    pub name: String,
    pub channel_id: u32,
    /// Muted by the user or by the server.
    pub muted: bool,
    pub deafened: bool,
}

/// What the server has told us so far.
#[derive(Debug, Clone, Default)]
pub struct Model {
    pub session: u32,
    pub max_bandwidth: u32,
    pub channels: BTreeMap<u32, Channel>,
    pub users: BTreeMap<u32, User>,
}

impl Model {
    pub fn me(&self) -> Option<&User> {
        self.users.get(&self.session)
    }
}

#[derive(Debug, Clone)]
pub enum Event {
    ChannelChanged(Channel),
    ChannelRemoved(u32),
    UserJoined(User),
    UserChanged {
        before: User,
        after: User,
    },
    UserLeft {
        user: User,
        reason: Option<String>,
        kicked: bool,
    },
    Text {
        from: Option<User>,
        private: bool,
        channels: Vec<u32>,
        html: String,
    },
    Denied(String),
    Disconnected(DisconnectReason),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DisconnectReason {
    /// We closed the connection.
    Requested,
    /// Somebody removed us from the server.
    Kicked(String),
    Lost(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RejectKind {
    WrongVersion,
    InvalidUsername,
    WrongPassword,
    UsernameInUse,
    ServerFull,
    Other,
}

#[derive(Debug, thiserror::Error)]
pub enum ConnectError {
    #[error("the server did not answer: {0}")]
    Unreachable(String),
    #[error("the secure connection failed: {0}")]
    Tls(String),
    #[error("the server certificate changed to {seen}")]
    CertificateChanged { seen: String },
    #[error("the server refused the login: {reason}")]
    Rejected { kind: RejectKind, reason: String },
}

pub enum TextTarget {
    Channel(u32),
    User(u32),
}

/// Numbers for the diagnostics screen.
#[derive(Debug, Clone, Copy, Default, PartialEq)]
pub struct LinkStats {
    pub udp: bool,
    pub tcp_ping_ms: u32,
    pub udp_ping_ms: u32,
    pub good: u32,
    pub late: u32,
    pub lost: u32,
}

/// Bits per second of packet overhead with `frame_ms` of sound per packet:
/// IP, UDP, encryption header, packet header and sequence numbers.
pub const fn frame_bandwidth(frame_ms: u32) -> u32 {
    (20 + 8 + 4 + 1 + 2 + 12 + frame_ms / 10) * 8 * (1000 / frame_ms)
}

/// The highest audio bitrate up to `wanted` that fits the server limit.
pub fn max_bitrate_for(wanted: u32, frame_ms: u32, server_limit: u32) -> u32 {
    if server_limit == 0 {
        return wanted;
    }
    wanted
        .min(server_limit.saturating_sub(frame_bandwidth(frame_ms)))
        .max(8_000)
}

struct Shared {
    model: RwLock<Model>,
    crypt: Mutex<Option<CryptState>>,
    /// A plain socket, so that audio threads can send without the async runtime.
    udp: std::net::UdpSocket,
    udp_ok: AtomicBool,
    force_tcp: bool,
    started: Instant,
    /// UDP pings since the last answer. Only an answer shows that both directions work.
    unanswered: AtomicU32,
    /// Packets come that we cannot decrypt. After more than 128 lost ones the
    /// counters of the two sides do not fit any more.
    lost_step: AtomicBool,
    tcp_ping_ms: AtomicU32,
    udp_ping_ms: AtomicU32,
    handler: Arc<dyn Handler>,
}

impl Shared {
    fn now_ms(&self) -> u64 {
        self.started.elapsed().as_millis() as u64
    }
}

/// A live connection. Dropping it disconnects.
pub struct Client {
    shared: Arc<Shared>,
    out: mpsc::UnboundedSender<Vec<u8>>,
    stop: watch::Sender<bool>,
    fingerprint: String,
    welcome: String,
}

impl Client {
    /// Connects and logs in. Returns when the server has sent its full state.
    pub async fn connect(
        options: ConnectOptions,
        handler: Arc<dyn Handler>,
    ) -> Result<Self, ConnectError> {
        let unreachable = |e: std::io::Error| ConnectError::Unreachable(e.to_string());
        let tcp = timeout(
            CONNECT_TIMEOUT,
            TcpStream::connect((options.host.as_str(), options.port)),
        )
        .await
        .map_err(|_| ConnectError::Unreachable("no answer in time".into()))?
        .map_err(unreachable)?;
        tcp.set_nodelay(true).map_err(unreachable)?;
        let peer = tcp.peer_addr().map_err(unreachable)?;

        let (config, verifier) =
            tls::client_config(&options.identity).map_err(|e| ConnectError::Tls(e.to_string()))?;
        let stream = timeout(
            CONNECT_TIMEOUT,
            TlsConnector::from(Arc::new(config)).connect(ServerName::from(peer.ip()), tcp),
        )
        .await
        .map_err(|_| ConnectError::Tls("no answer in time".into()))?
        .map_err(|e| ConnectError::Tls(e.to_string()))?;

        let seen = verifier.fingerprint().unwrap_or_default();
        if options
            .pinned_fingerprint
            .as_ref()
            .is_some_and(|pinned| *pinned != seen)
        {
            return Err(ConnectError::CertificateChanged { seen });
        }

        let (udp, udp_receiver) = open_udp(peer).map_err(unreachable)?;
        let shared = Arc::new(Shared {
            model: RwLock::default(),
            crypt: Mutex::new(None),
            udp,
            udp_ok: AtomicBool::new(false),
            force_tcp: options.force_tcp,
            started: Instant::now(),
            unanswered: AtomicU32::new(0),
            lost_step: AtomicBool::new(false),
            tcp_ping_ms: AtomicU32::new(0),
            udp_ping_ms: AtomicU32::new(0),
            handler,
        });

        let (mut reader, writer) = tokio::io::split(stream);
        let (out, out_rx) = mpsc::unbounded_channel();
        let (stop, stop_rx) = watch::channel(false);
        let writer = tokio::spawn(write_loop(writer, out_rx, stop_rx.clone()));

        let _ = out.send(version_message().to_frame());
        let login = proto::Authenticate {
            username: Some(options.username),
            password: Some(options.password).filter(|p| !p.is_empty()),
            tokens: options.tokens,
            opus: Some(true),
        };
        let _ = out.send(login.to_frame());

        let welcome = match timeout(LOGIN_TIMEOUT, log_in(&mut reader, &shared, &out)).await {
            Ok(Ok(welcome)) => welcome,
            failed => {
                let _ = stop.send(true);
                tokio::spawn(say_goodbye(reader, writer));
                return Err(match failed {
                    Ok(Err(e)) => e,
                    _ => ConnectError::Unreachable("login took too long".into()),
                });
            }
        };

        tokio::spawn(run(
            shared.clone(),
            reader,
            writer,
            udp_receiver,
            out.clone(),
            stop_rx,
        ));
        Ok(Self {
            shared,
            out,
            stop,
            fingerprint: seen,
            welcome,
        })
    }

    /// SHA-256 of the server certificate.
    pub fn fingerprint(&self) -> &str {
        &self.fingerprint
    }

    pub fn welcome(&self) -> &str {
        &self.welcome
    }

    pub fn model(&self) -> Model {
        self.shared.model.read().clone()
    }

    /// Runs `read` on the model without copying it.
    pub fn with_model<T>(&self, read: impl FnOnce(&Model) -> T) -> T {
        read(&self.shared.model.read())
    }

    /// Sends one Opus packet to the current channel. `sequence` counts 10 ms
    /// steps. May be called from any thread.
    pub fn send_voice(&self, sequence: u64, opus: &[u8], terminator: bool) {
        let packet = voice::encode_voice(sequence, opus, terminator);
        if self.shared.udp_ok.load(Relaxed) {
            let encrypted = self
                .shared
                .crypt
                .lock()
                .as_mut()
                .map(|c| c.encrypt(&packet));
            if let Some(encrypted) = encrypted {
                // A full send buffer means the radio is busy; late voice is useless.
                let _ = self.shared.udp.send(&encrypted);
                return;
            }
        }
        let _ = self.out.send(proto::frame(proto::UDP_TUNNEL, &packet));
    }

    pub fn join_channel(&self, channel_id: u32) {
        self.send(&proto::UserState {
            session: Some(self.session()),
            channel_id: Some(channel_id),
            ..Default::default()
        });
    }

    pub fn set_self_state(&self, muted: bool, deafened: bool) {
        self.send(&proto::UserState {
            session: Some(self.session()),
            self_mute: Some(muted || deafened),
            self_deaf: Some(deafened),
            ..Default::default()
        });
    }

    /// `html` must already be escaped. Never sends to a channel tree, because
    /// uMurmur refuses that.
    pub fn send_text(&self, target: TextTarget, html: &str) {
        let (session, channel_id) = match target {
            TextTarget::User(id) => (vec![id], vec![]),
            TextTarget::Channel(id) => (vec![], vec![id]),
        };
        self.send(&proto::TextMessage {
            actor: None,
            session,
            channel_id,
            message: html.into(),
        });
    }

    /// Needs admin rights on the server.
    pub fn kick(&self, session: u32, reason: &str) {
        self.send(&proto::UserRemove {
            session,
            reason: Some(reason.into()),
            actor: None,
            ban: Some(false),
        });
    }

    pub fn stats(&self) -> LinkStats {
        let crypt = self.shared.crypt.lock();
        let (good, late, lost) = crypt
            .as_ref()
            .map_or((0, 0, 0), |c| (c.good, c.late, c.lost));
        LinkStats {
            udp: self.shared.udp_ok.load(Relaxed),
            tcp_ping_ms: self.shared.tcp_ping_ms.load(Relaxed),
            udp_ping_ms: self.shared.udp_ping_ms.load(Relaxed),
            good,
            late,
            lost,
        }
    }

    pub fn session(&self) -> u32 {
        self.shared.model.read().session
    }

    fn send(&self, message: &impl Control) {
        let _ = self.out.send(message.to_frame());
    }
}

impl Drop for Client {
    fn drop(&mut self) {
        let _ = self.stop.send(true);
    }
}

fn version_message() -> proto::Version {
    proto::Version {
        version_v1: Some(PROTOCOL_VERSION),
        release: Some(concat!("WiFiVC ", env!("CARGO_PKG_VERSION")).into()),
        os: Some(std::env::consts::OS.into()),
        os_version: None,
    }
}

/// Two handles to one socket: a plain one for sending, an async one for receiving.
fn open_udp(peer: SocketAddr) -> std::io::Result<(std::net::UdpSocket, UdpSocket)> {
    use socket2::{Domain, Protocol, Socket, Type};
    let socket = Socket::new(Domain::for_address(peer), Type::DGRAM, Some(Protocol::UDP))?;
    if peer.is_ipv4()
        && let Err(e) = socket.set_tos_v4(VOICE_TOS)
    {
        tracing::debug!("no voice priority on this system: {e}");
    }
    socket.connect(&peer.into())?;
    socket.set_nonblocking(true)?;
    let socket: std::net::UdpSocket = socket.into();
    let receiver = UdpSocket::from_std(socket.try_clone()?)?;
    Ok((socket, receiver))
}

type Reader = ReadHalf<TlsStream<TcpStream>>;
type Writer = WriteHalf<TlsStream<TcpStream>>;

async fn read_frame(reader: &mut Reader) -> std::io::Result<(u16, Vec<u8>)> {
    let id = reader.read_u16().await?;
    let len = reader.read_u32().await? as usize;
    if len > MAX_FRAME {
        return Err(std::io::Error::other(
            "the server sent an oversized message",
        ));
    }
    let mut body = vec![0; len];
    reader.read_exact(&mut body).await?;
    Ok((id, body))
}

async fn write_loop(
    mut writer: Writer,
    mut out: mpsc::UnboundedReceiver<Vec<u8>>,
    mut stop: watch::Receiver<bool>,
) -> Writer {
    loop {
        let frame = tokio::select! {
            biased;
            frame = out.recv() => frame,
            _ = stop.wait_for(|s| *s) => None,
        };
        let Some(frame) = frame else { return writer };
        if writer.write_all(&frame).await.is_err() || writer.flush().await.is_err() {
            return writer;
        }
    }
}

/// Handles messages until `ServerSync`. Returns the welcome text.
async fn log_in(
    reader: &mut Reader,
    shared: &Shared,
    out: &mpsc::UnboundedSender<Vec<u8>>,
) -> Result<String, ConnectError> {
    loop {
        let (id, body) = read_frame(reader)
            .await
            .map_err(|e| ConnectError::Unreachable(e.to_string()))?;
        match id {
            proto::Reject::ID => {
                let reject = proto::Reject::decode(&body[..]).unwrap_or_default();
                return Err(ConnectError::Rejected {
                    kind: match reject.kind.unwrap_or(0) {
                        1 => RejectKind::WrongVersion,
                        2 => RejectKind::InvalidUsername,
                        3 | 4 => RejectKind::WrongPassword,
                        5 => RejectKind::UsernameInUse,
                        6 => RejectKind::ServerFull,
                        _ => RejectKind::Other,
                    },
                    reason: reject.reason.unwrap_or_default(),
                });
            }
            proto::ServerSync::ID => {
                let sync = proto::ServerSync::decode(&body[..])
                    .map_err(|e| ConnectError::Unreachable(e.to_string()))?;
                let mut model = shared.model.write();
                model.session = sync.session.unwrap_or(0);
                model.max_bandwidth = sync.max_bandwidth.unwrap_or(0);
                return Ok(sync.welcome_text.unwrap_or_default());
            }
            // State that arrives before the sync is the first picture, not news.
            _ => drop(handle_control(shared, out, id, &body)),
        }
    }
}

async fn run(
    shared: Arc<Shared>,
    mut reader: Reader,
    writer: JoinHandle<Writer>,
    udp: UdpSocket,
    out: mpsc::UnboundedSender<Vec<u8>>,
    mut stop: watch::Receiver<bool>,
) {
    let last_tcp = AtomicU64::new(shared.now_ms());

    let control = async {
        loop {
            match read_frame(&mut reader).await {
                Ok((id, body)) => {
                    last_tcp.store(shared.now_ms(), Relaxed);
                    match handle_control(&shared, &out, id, &body) {
                        Some(Outcome::Event(event)) => shared.handler.on_event(event),
                        Some(Outcome::Kicked(reason)) => break DisconnectReason::Kicked(reason),
                        None => {}
                    }
                }
                Err(e) => break DisconnectReason::Lost(e.to_string()),
            }
        }
    };

    let datagrams = async {
        let mut buf = [0; 2048];
        loop {
            match udp.recv(&mut buf).await {
                Ok(len) => handle_datagram(&shared, &buf[..len]),
                // "Port unreachable" and similar. The ping loop decides what it means.
                Err(_) => sleep(Duration::from_millis(200)).await,
            }
        }
    };

    let pings = async {
        let mut ticks = interval(PING_INTERVAL);
        ticks.set_missed_tick_behavior(MissedTickBehavior::Delay);
        loop {
            ticks.tick().await;
            let silent = shared.now_ms().saturating_sub(last_tcp.load(Relaxed));
            if silent > SILENCE_LIMIT.as_millis() as u64 {
                break DisconnectReason::Lost("the server went silent".into());
            }
            send_tcp_ping(&shared, &out);
        }
    };

    let reason = tokio::select! {
        reason = control => reason,
        reason = pings => reason,
        () = datagrams => DisconnectReason::Lost("the voice socket closed".into()),
        never = watch_udp(&shared, &out), if !shared.force_tcp => match never {},
        _ = stop.wait_for(|s| *s) => DisconnectReason::Requested,
    };
    shared.udp_ok.store(false, Relaxed);
    shared.handler.on_event(Event::Disconnected(reason));
    say_goodbye(reader, writer).await;
}

/// Ends the connection, but lets the server close the socket. uMurmur 0.2.20
/// crashes when it writes to a closed socket while it tells the others that
/// somebody has left.
async fn say_goodbye(reader: Reader, writer: JoinHandle<Writer>) {
    let Ok(writer) = writer.await else { return };
    let mut stream = reader.unsplit(writer);
    stream.get_mut().1.send_close_notify();
    let mut rest = [0; 1024];
    let read_all = async {
        if stream.flush().await.is_ok() {
            while matches!(stream.read(&mut rest).await, Ok(1..)) {}
        }
    };
    let _ = timeout(GOODBYE_LIMIT, read_all).await;
}

fn send_tcp_ping(shared: &Shared, out: &mpsc::UnboundedSender<Vec<u8>>) {
    let (good, late, lost) = shared
        .crypt
        .lock()
        .as_ref()
        .map_or((0, 0, 0), |c| (c.good, c.late, c.lost));
    let ping = proto::Ping {
        timestamp: Some(shared.now_ms()),
        good: Some(good),
        late: Some(late),
        lost: Some(lost),
    };
    let _ = out.send(ping.to_frame());
}

/// Keeps voice on UDP while that works, and in the TCP connection otherwise.
async fn watch_udp(shared: &Shared, out: &mpsc::UnboundedSender<Vec<u8>>) -> Infallible {
    loop {
        if let Some(crypt) = shared.crypt.lock().as_mut() {
            let _ = shared
                .udp
                .send(&crypt.encrypt(&voice::encode_ping(shared.now_ms())));
        }
        let is_first = shared.unanswered.fetch_add(1, Relaxed) == 0;
        sleep(if is_first {
            UDP_ANSWER_WITHIN
        } else {
            UDP_QUICK_PING
        })
        .await;
        match shared.unanswered.load(Relaxed) {
            0 => sleep(UDP_PING_INTERVAL - UDP_ANSWER_WITHIN).await,
            1..UDP_IS_DEAD => {}
            _ => {
                use_tcp(shared, out);
                sleep(UDP_RETRY_INTERVAL).await;
            }
        }
    }
}

fn use_tcp(shared: &Shared, out: &mpsc::UnboundedSender<Vec<u8>>) {
    if shared.udp_ok.swap(false, Relaxed) {
        tracing::warn!("UDP stopped working, voice now uses TCP");
    }
    if shared.lost_step.swap(false, Relaxed) {
        // An empty message asks the server for its nonce.
        let _ = out.send(proto::CryptSetup::default().to_frame());
    }
    // A server sends voice the way it got the last packet, and that was the
    // ping. So who only listens has to say something over TCP after it.
    let _ = out.send(proto::frame(proto::UDP_TUNNEL, &voice::encode_loopback()));
}

fn handle_datagram(shared: &Shared, data: &[u8]) {
    let result = shared.crypt.lock().as_mut().map(|c| c.decrypt(data));
    let plain = match result {
        Some(Ok(plain)) => plain,
        Some(Err(e)) => {
            tracing::trace!("dropped a voice packet: {e:?}");
            shared.lost_step.store(true, Relaxed);
            return;
        }
        None => return,
    };
    match voice::decode(&plain) {
        Some(Incoming::Ping(sent)) => {
            let now = shared.now_ms();
            shared.unanswered.store(0, Relaxed);
            shared
                .udp_ping_ms
                .store(now.saturating_sub(sent) as u32, Relaxed);
            if !shared.udp_ok.swap(true, Relaxed) {
                tracing::info!("voice uses UDP");
            }
        }
        Some(Incoming::Voice(v)) => hear(shared, v),
        None => {}
    }
}

/// Passes voice on, but not what came back from `encode_loopback`.
fn hear(shared: &Shared, voice: IncomingVoice) {
    if voice.session != shared.model.read().session {
        shared.handler.on_voice(voice);
    }
}

enum Outcome {
    Event(Event),
    Kicked(String),
}

fn parse<M: Control>(body: &[u8]) -> Option<M> {
    M::decode(body)
        .inspect_err(|e| tracing::warn!("bad message {}: {e}", M::ID))
        .ok()
}

fn handle_control(
    shared: &Shared,
    out: &mpsc::UnboundedSender<Vec<u8>>,
    id: u16,
    body: &[u8],
) -> Option<Outcome> {
    let event = match id {
        proto::UDP_TUNNEL => {
            if let Some(Incoming::Voice(v)) = voice::decode(body) {
                hear(shared, v);
            }
            return None;
        }
        proto::Ping::ID => {
            let sent = parse::<proto::Ping>(body)?.timestamp?;
            shared
                .tcp_ping_ms
                .store(shared.now_ms().saturating_sub(sent) as u32, Relaxed);
            return None;
        }
        proto::CryptSetup::ID => {
            set_up_crypt(shared, out, parse(body)?);
            return None;
        }
        proto::ChannelState::ID => {
            let m: proto::ChannelState = parse(body)?;
            let id = m.channel_id?;
            let mut model = shared.model.write();
            let channel = model.channels.entry(id).or_insert_with(|| Channel {
                id,
                parent: None,
                name: String::new(),
                position: 0,
            });
            // The root channel names itself as its parent on some servers.
            channel.parent = m.parent.filter(|p| *p != id).or(channel.parent);
            if let Some(name) = m.name {
                channel.name = name;
            }
            channel.position = m.position.unwrap_or(channel.position);
            Event::ChannelChanged(channel.clone())
        }
        proto::ChannelRemove::ID => {
            let m: proto::ChannelRemove = parse(body)?;
            shared.model.write().channels.remove(&m.channel_id)?;
            Event::ChannelRemoved(m.channel_id)
        }
        proto::UserState::ID => apply_user_state(&mut shared.model.write(), parse(body)?)?,
        proto::UserRemove::ID => {
            let m: proto::UserRemove = parse(body)?;
            let mut model = shared.model.write();
            let user = model.users.remove(&m.session)?;
            if m.session == model.session {
                return Some(Outcome::Kicked(m.reason.unwrap_or_default()));
            }
            Event::UserLeft {
                user,
                reason: m.reason,
                kicked: m.actor.is_some(),
            }
        }
        proto::TextMessage::ID => {
            let m: proto::TextMessage = parse(body)?;
            let from = m
                .actor
                .and_then(|a| shared.model.read().users.get(&a).cloned());
            Event::Text {
                from,
                private: !m.session.is_empty(),
                channels: m.channel_id,
                html: m.message,
            }
        }
        proto::PermissionDenied::ID => {
            let m: proto::PermissionDenied = parse(body)?;
            Event::Denied(m.reason.unwrap_or_default())
        }
        _ => return None,
    };
    Some(Outcome::Event(event))
}

fn set_up_crypt(shared: &Shared, out: &mpsc::UnboundedSender<Vec<u8>>, m: proto::CryptSetup) {
    let array = |v: &Option<Vec<u8>>| v.as_deref().and_then(|v| <[u8; 16]>::try_from(v).ok());
    let mut crypt = shared.crypt.lock();
    match (
        array(&m.key),
        array(&m.client_nonce),
        array(&m.server_nonce),
    ) {
        (Some(key), Some(client), Some(server)) => {
            *crypt = Some(CryptState::new(&key, client, server));
        }
        // Only a new server nonce: the two sides lost step.
        (_, _, Some(server)) => {
            if let Some(c) = crypt.as_mut() {
                c.set_decrypt_nonce(server);
            }
        }
        // An empty message asks for our nonce.
        _ => {
            if let Some(c) = crypt.as_ref() {
                let answer = proto::CryptSetup {
                    client_nonce: Some(c.encrypt_nonce().to_vec()),
                    ..Default::default()
                };
                let _ = out.send(answer.to_frame());
            }
        }
    }
}

fn apply_user_state(model: &mut Model, m: proto::UserState) -> Option<Event> {
    let session = m.session?;
    let before = model.users.get(&session).cloned();
    let old = before.clone().unwrap_or(User {
        session,
        name: String::new(),
        channel_id: 0,
        muted: false,
        deafened: false,
    });
    // Server mute and self mute arrive as separate changes. Either one is
    // enough to call the user muted; the last change wins.
    let flag = |a: Option<bool>, b: Option<bool>, old: bool| match (a, b) {
        (None, None) => old,
        (a, b) => a.unwrap_or(false) || b.unwrap_or(false),
    };
    let after = User {
        session,
        name: m.name.unwrap_or(old.name),
        channel_id: m.channel_id.unwrap_or(old.channel_id),
        muted: flag(m.self_mute, m.mute.or(m.suppress), old.muted),
        deafened: flag(m.self_deaf, m.deaf, old.deafened),
    };
    model.users.insert(session, after.clone());
    match before {
        Some(before) if before == after => None,
        Some(before) => Some(Event::UserChanged { before, after }),
        None => Some(Event::UserJoined(after)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bitrate_fits_the_server_limit() {
        // The numbers of the product plan: 20 ms packets cost 19,600 bit/s.
        assert_eq!(frame_bandwidth(20), 19_600);
        assert_eq!(max_bitrate_for(96_000, 20, 128_000), 96_000);
        assert_eq!(max_bitrate_for(96_000, 20, 48_000), 28_400);
        assert_eq!(max_bitrate_for(32_000, 20, 0), 32_000);
    }

    #[test]
    fn user_changes_are_merged() {
        let mut model = Model::default();
        let join = proto::UserState {
            session: Some(3),
            name: Some("Mina".into()),
            channel_id: Some(1),
            ..Default::default()
        };
        assert!(matches!(
            apply_user_state(&mut model, join),
            Some(Event::UserJoined(_))
        ));
        let mute = proto::UserState {
            session: Some(3),
            self_mute: Some(true),
            ..Default::default()
        };
        let Some(Event::UserChanged { after, .. }) = apply_user_state(&mut model, mute.clone())
        else {
            panic!("no change")
        };
        assert!(after.muted && after.name == "Mina" && after.channel_id == 1);
        assert!(
            apply_user_state(&mut model, mute).is_none(),
            "nothing changed"
        );
    }
}
