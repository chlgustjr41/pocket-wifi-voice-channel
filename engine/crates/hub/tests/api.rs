//! Every route and role, over real HTTP on this computer.

use std::collections::BTreeSet;
use std::fs::File;
use std::net::{IpAddr, Ipv4Addr};
use std::sync::Arc;
use std::sync::atomic::{AtomicU8, AtomicU32, Ordering::Relaxed};
use std::time::Duration;

use futures_util::{SinkExt, StreamExt};
use parking_lot::Mutex;
use reqwest::{Client, Method, StatusCode, multipart};
use serde_json::{Value, json};
use tokio::net::TcpStream;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{MaybeTlsStream, WebSocketStream, connect_async};
use wifivc_common::model::*;
use wifivc_common::proof::{Signer, verify};
use wifivc_dj::{Dj, DjOutput, DjSettings, DjSnapshot, Library, SongError, TrackOpener};
use wifivc_hub::{Backend, Hub, HubConfig, HubSettings, VoiceUser, VoiceView};
use wifivc_mumble::Identity;

struct PathOpener;

impl TrackOpener for PathOpener {
    fn open(&self, location: &str) -> std::io::Result<File> {
        File::open(location)
    }
}

/// Test data: takes the music and throws it away.
#[derive(Default)]
struct FakeOutput {
    asked: Mutex<Vec<PlayerAction>>,
}

impl DjOutput for FakeOutput {
    fn send(&self, _: u64, _: &[u8], _: bool) {}
    fn music(&self, _: &[f32; 960]) {}
    fn someone_talks(&self) -> bool {
        false
    }
    fn changed(&self, _: DjSnapshot) {}
    fn failed(&self, _: &Track, _: &SongError) {}
    fn ask_app(&self, action: PlayerAction) {
        self.asked.lock().push(action);
    }
}

#[derive(Default)]
struct FakeBackend {
    chat: Mutex<Vec<(String, String)>>,
    kicked: AtomicU32,
}

impl Backend for FakeBackend {
    fn relay_chat(&self, _: ChatSource, name: &str, text: &str) {
        self.chat.lock().push((name.into(), text.into()));
    }
    fn kick(&self, session: u32) {
        self.kicked.store(session, Relaxed);
    }
    fn on_event(&self, _: &ServerEvent) {}
}

struct Setup {
    hub: Hub,
    dj: Arc<Dj>,
    output: Arc<FakeOutput>,
    backend: Arc<FakeBackend>,
    http: Client,
    folder: tempfile::TempDir,
}

type Socket = WebSocketStream<MaybeTlsStream<TcpStream>>;

/// Every test has its own address of this computer, so no test takes a port from another one.
fn own_address() -> IpAddr {
    static NEXT: AtomicU8 = AtomicU8::new(2);
    Ipv4Addr::new(127, 0, 0, NEXT.fetch_add(1, Relaxed)).into()
}

impl Setup {
    async fn new() -> Self {
        Self::with_chat(ChatKeep::Always, &[]).await
    }

    /// Starts with messages from these times on the disk.
    async fn with_chat(chat_keep: ChatKeep, times: &[u64]) -> Self {
        let folder = tempfile::tempdir().unwrap();
        let old = times.iter().enumerate().map(|(i, at)| ChatMessage {
            id: i as u64 + 1,
            at: *at,
            from: "Joon".into(),
            text: "old".into(),
            source: ChatSource::Voice,
        });
        let old = serde_json::to_string(&old.collect::<Vec<_>>()).unwrap();
        std::fs::create_dir_all(folder.path().join("hub")).unwrap();
        std::fs::write(folder.path().join("hub/chat.json"), old).unwrap();
        let app = folder.path().join("base.apk");
        std::fs::write(&app, vec![7; 200_000]).unwrap();
        let library = Arc::new(Library::load(
            folder.path().join("library.json"),
            Arc::new(PathOpener),
        ));
        let output = Arc::new(FakeOutput::default());
        let dj = Arc::new(
            Dj::start(
                library.clone(),
                output.clone(),
                folder.path().join("queue.json"),
                DjSettings::default(),
            )
            .unwrap(),
        );
        let backend = Arc::new(FakeBackend::default());
        let config = HubConfig {
            bind: own_address(),
            folder: folder.path().join("hub"),
            host_name: "Jacob".into(),
            signer: test_signer(),
            voice: VoiceServer {
                address: "192.168.8.1".into(),
                port: 64738,
                password: "test-voice".into(),
            },
            short_url: None,
            app_file: Some(app),
            settings: HubSettings {
                pin: "2468".into(),
                max_upload_mb: 1,
                max_uploads_total_mb: 2,
                max_listeners: 1,
                riders_control: false,
                chat_keep,
            },
        };
        let hub = Hub::start(config, dj.clone(), library, backend.clone())
            .await
            .unwrap();
        let user = |session, name: &str| VoiceUser {
            session,
            name: name.into(),
            channel_id: 1,
            muted: false,
            deafened: false,
            is_host: session == 1,
            is_dj: session == 2,
        };
        hub.shared().set_voice(VoiceView {
            online: true,
            host_telemetry: None,
            channels: vec![Channel {
                id: 1,
                parent_id: None,
                name: "Slope".into(),
            }],
            users: vec![user(1, "Jacob"), user(2, "DJ_Jacob"), user(3, "Mina")],
        });
        Self {
            hub,
            dj,
            output,
            backend,
            http: Client::new(),
            folder,
        }
    }

    async fn call(
        &self,
        method: Method,
        path: &str,
        token: Option<&str>,
        body: Option<Value>,
    ) -> (StatusCode, Value) {
        let mut request = self
            .http
            .request(method, format!("{}{path}", self.hub.url()));
        if let Some(token) = token {
            request = request.bearer_auth(token);
        }
        if let Some(body) = body {
            request = request.json(&body);
        }
        let answer = request.send().await.unwrap();
        let status = answer.status();
        (status, answer.json().await.unwrap_or(Value::Null))
    }

    async fn join(&self, name: &str, pin: Option<&str>) -> String {
        let (status, answer) = self.try_join(name, pin, name.len() as u8).await;
        assert_eq!(status, StatusCode::OK, "{answer}");
        answer["token"].as_str().unwrap().into()
    }

    /// Every device has its own loopback address, like phones on a Wi-Fi.
    async fn try_join(&self, name: &str, pin: Option<&str>, device: u8) -> (StatusCode, Value) {
        let http = Client::builder()
            .local_address(IpAddr::from([127, 0, 1, device]))
            .build()
            .unwrap();
        let body = json!({ "name": name, "pin": pin, "client": "web" });
        let url = format!("{}/api/session", self.hub.url());
        let answer = http.post(url).json(&body).send().await.unwrap();
        (answer.status(), answer.json().await.unwrap())
    }

    async fn connect(&self, token: &str) -> Socket {
        let url = format!("{}/ws", self.hub.url().replace("http", "ws"));
        let (mut socket, _) = connect_async(url).await.unwrap();
        socket
            .send(text(&json!({ "type": "hello", "token": token })))
            .await
            .unwrap();
        socket
    }

    async fn until_app_is_known(&self) -> DjSnapshot {
        loop {
            let snapshot = self.dj.snapshot();
            if snapshot.app.as_ref().is_some_and(|a| a.name.is_some()) {
                return snapshot;
            }
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
    }

    async fn upload(&self, token: &str, name: &str, bytes: Vec<u8>) -> (StatusCode, Value) {
        let part = multipart::Part::bytes(bytes).file_name(name.to_string());
        let answer = self
            .http
            .post(format!("{}/api/upload", self.hub.url()))
            .bearer_auth(token)
            .multipart(multipart::Form::new().part("file", part))
            .send()
            .await
            .unwrap();
        (answer.status(), answer.json().await.unwrap())
    }
}

fn text(value: &Value) -> Message {
    Message::Text(value.to_string().into())
}

/// Waits for an event of this kind and skips others.
async fn event(socket: &mut Socket, kind: &str) -> Value {
    let wait = async {
        loop {
            match socket.next().await.expect("the connection ended").unwrap() {
                Message::Text(text) => {
                    let value: Value = serde_json::from_str(&text).unwrap();
                    if value["type"] == kind {
                        return value;
                    }
                }
                Message::Close(frame) => panic!("closed while waiting for {kind}: {frame:?}"),
                _ => {}
            }
        }
    };
    tokio::time::timeout(Duration::from_secs(5), wait)
        .await
        .unwrap_or_else(|_| panic!("no {kind} event"))
}

/// Test data: a short quiet tone.
fn tone() -> Vec<u8> {
    let spec = hound::WavSpec {
        channels: 1,
        sample_rate: 8000,
        bits_per_sample: 16,
        sample_format: hound::SampleFormat::Int,
    };
    let mut bytes = std::io::Cursor::new(Vec::new());
    let mut file = hound::WavWriter::new(&mut bytes, spec).unwrap();
    for i in 0..8000 {
        file.write_sample(if i % 16 < 8 { 900i16 } else { -900 })
            .unwrap();
    }
    file.finalize().unwrap();
    bytes.into_inner()
}

fn test_signer() -> Signer {
    let identity = Identity::generate().unwrap();
    Signer::new(&identity.private_key_der).unwrap()
}

#[tokio::test]
async fn the_hub_proves_who_it_is() {
    let s = Setup::new().await;
    let url = s.hub.url();
    let ask = |nonce: &str| reqwest::get(format!("{url}/api/identity?nonce={nonce}"));
    let answer: HubIdentity = ask("12ab").await.unwrap().json().await.unwrap();
    assert!(verify(&answer, url, "12ab").is_some());
    assert_eq!(
        ask(&"x".repeat(65)).await.unwrap().status(),
        StatusCode::BAD_REQUEST
    );
}

/// The router only sends riders to a hub that answers here. Its script is the other half.
#[tokio::test]
async fn the_router_finds_the_hub() {
    let script = include_str!("../../../../router/portal");
    let question = script.split_once("\"$hub/").unwrap().1;
    let path = question.split_once('"').unwrap().0;
    let s = Setup::new().await;
    let ask = async || {
        let answer = reqwest::get(format!("{}/{path}", s.hub.url())).await;
        answer.unwrap().text().await.unwrap()
    };
    assert_eq!(ask().await, "on");
    // The voice password hides at once when the PIN is back, also without the router.
    set_pin(&s, "");
    assert_eq!(ask().await, "open");
    set_pin(&s, "1357");
    assert_eq!(ask().await, "on");
}

fn set_pin(s: &Setup, pin: &str) {
    let settings = s.hub.shared().settings();
    s.hub.shared().set_settings(HubSettings {
        pin: pin.into(),
        ..settings
    });
}

#[tokio::test]
async fn without_a_pin_everybody_is_a_member() {
    let s = Setup::new().await;
    let guest = s.join("Guest", None).await;
    let state = async |token: &str| {
        let (_, state) = s.call(Method::GET, "/api/state", Some(token), None).await;
        (
            state["hub"]["needsPin"].clone(),
            state["you"]["role"].clone(),
        )
    };
    assert_eq!(state(&guest).await, (json!(true), json!("guest")));

    set_pin(&s, "");
    let chat = async |token: &str| s.call(Method::GET, "/api/chat", Some(token), None).await.0;
    assert_eq!(chat(&guest).await, StatusCode::UNAUTHORIZED, "comes again");
    for pin in [None, Some("2468"), Some("9999")] {
        let token = s.join("Guest", pin).await;
        assert_eq!(state(&token).await, (json!(false), json!("member")));
    }
    // Nobody gets the name of the host.
    let (status, _) = s.try_join("Jacob", None, 9).await;
    assert_eq!(status, StatusCode::CONFLICT);

    let token = s.join("Mina", None).await;
    set_pin(&s, "1357");
    assert_eq!(chat(&token).await, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn every_route_checks_the_role() {
    let s = Setup::new().await;
    let guest = s.join("Guest", None).await;
    let member = s.join("Mina", Some("2468")).await;
    let host = s.hub.shared().host_token().unwrap();

    // Route, body, and what nobody, a guest, a member and the host get.
    let (get, post, delete) = (Method::GET, Method::POST, Method::DELETE);
    let routes = [
        (get.clone(), "/api/state", Value::Null, [200, 200, 200, 200]),
        (get.clone(), "/api/queue", Value::Null, [200, 200, 200, 200]),
        (
            get.clone(),
            "/api/voice-server",
            Value::Null,
            [401, 403, 200, 200],
        ),
        (get.clone(), "/api/chat", Value::Null, [401, 403, 200, 200]),
        (
            post.clone(),
            "/api/chat",
            json!({ "text": "hi" }),
            [401, 403, 204, 204],
        ),
        (
            get.clone(),
            "/api/library?query=x",
            Value::Null,
            [401, 403, 200, 200],
        ),
        (
            post.clone(),
            "/api/queue",
            json!({ "trackId": "x" }),
            [401, 403, 404, 404],
        ),
        (delete, "/api/queue/5", Value::Null, [401, 403, 404, 404]),
        (
            post.clone(),
            "/api/queue/move",
            json!({ "id": 1, "to": 0 }),
            [401, 403, 403, 404],
        ),
        (
            post.clone(),
            "/api/player/play",
            json!({}),
            [401, 403, 403, 204],
        ),
        (
            post.clone(),
            "/api/player/pause",
            Value::Null,
            [401, 403, 403, 204],
        ),
        (
            post.clone(),
            "/api/player/seek",
            json!({}),
            [401, 403, 400, 400],
        ),
        (
            post.clone(),
            "/api/player/volume",
            json!({ "volume": 30 }),
            [401, 403, 403, 204],
        ),
        (
            post.clone(),
            "/api/player/other",
            json!({}),
            [401, 403, 404, 404],
        ),
        (
            post.clone(),
            "/api/player/vote-skip",
            Value::Null,
            [401, 403, 204, 204],
        ),
        (
            post.clone(),
            "/api/telemetry",
            json!({ "battery": 5 }),
            [401, 403, 204, 204],
        ),
        (
            post.clone(),
            "/api/admin/kick",
            json!({ "memberId": "m:9" }),
            [401, 403, 403, 404],
        ),
        (get, "/api/app.apk", Value::Null, [401, 403, 200, 200]),
        (post, "/api/goodbye", Value::Null, [401, 204, 204, 204]),
    ];
    let callers = [None, Some(guest.as_str()), Some(&member), Some(&host)];
    for (method, path, body, expected) in routes {
        for (caller, expected) in callers.iter().zip(expected) {
            let body = (!body.is_null()).then(|| body.clone());
            let (status, answer) = s.call(method.clone(), path, *caller, body).await;
            assert_eq!(status, expected, "{method} {path} as {caller:?}: {answer}");
            if status.is_client_error() {
                assert!(
                    answer["code"].is_string() && answer["message"].is_string(),
                    "{answer}"
                );
            }
        }
    }
}

#[tokio::test]
async fn members_control_the_other_app_only_when_they_may() {
    let s = Setup::new().await;
    let guest = s.join("Guest", None).await;
    let member = s.join("Mina", Some("2468")).await;
    let mut socket = s.connect(&member).await;
    let mut guest_socket = s.connect(&guest).await;
    for socket in [&mut socket, &mut guest_socket] {
        assert_eq!(event(socket, "state").await["state"]["app"], Value::Null);
    }

    let song = |id: &str, title: &str| AppSong {
        id: id.into(),
        title: title.into(),
        artist: None,
    };
    s.dj.set_capture(true);
    s.dj.set_app(AppPlayer {
        app: OtherApp {
            name: Some("Test Player".into()),
            can_seek: true,
            playlist: vec![song("11", "Powder"), song("12", "Après")],
            current: Some("11".into()),
        },
        playing: true,
        title: Some("Powder".into()),
        ..AppPlayer::default()
    });
    s.hub.shared().set_music(s.until_app_is_known().await);
    let app = &event(&mut socket, "app").await["app"];
    assert_eq!(
        app["playlist"][1],
        json!({ "id": "12", "title": "Après", "artist": null })
    );
    // Without the PIN there is only the song that plays, never the songs of the host.
    let for_guests = json!({
        "name": "Test Player", "canSeek": true, "playlist": [], "current": null
    });
    assert_eq!(event(&mut guest_socket, "app").await["app"], for_guests);
    for (who, songs) in [(&guest, 0), (&member, 2)] {
        let state = s.call(Method::GET, "/api/state", Some(who), None).await.1;
        assert_eq!(state["app"]["playlist"].as_array().unwrap().len(), songs);
    }
    for socket in [&mut socket, &mut guest_socket] {
        let player = &event(socket, "player").await["player"];
        assert_eq!(player["item"]["track"]["title"], "Powder");
        assert_eq!(player["status"], "playing");
    }

    let ask = async |who: &str, action: &str, body: Value| {
        let path = format!("/api/player/{action}");
        s.call(Method::POST, &path, Some(who), Some(body)).await.0
    };
    let jump = || json!({ "song": "12" });
    assert_eq!(ask(&member, "jump", jump()).await, StatusCode::FORBIDDEN);
    assert_eq!(ask(&member, "next", json!({})).await, StatusCode::FORBIDDEN);

    let settings = s.hub.shared().settings();
    s.hub.shared().set_settings(HubSettings {
        riders_control: true,
        ..settings
    });
    let state = &event(&mut socket, "state").await["state"];
    assert_eq!(state["hub"]["ridersControl"], true);
    assert_eq!(state["app"]["name"], "Test Player");
    assert_eq!(ask(&guest, "next", json!({})).await, StatusCode::FORBIDDEN);
    assert_eq!(ask(&member, "jump", jump()).await, StatusCode::NO_CONTENT);
    assert_eq!(
        ask(&member, "next", json!({})).await,
        StatusCode::NO_CONTENT
    );
    let louder = json!({ "volume": 100 });
    assert_eq!(ask(&member, "volume", louder).await, StatusCode::FORBIDDEN);
    let unknown = json!({ "song": "99" });
    assert_eq!(ask(&member, "jump", unknown).await, StatusCode::NOT_FOUND);
    assert_eq!(
        *s.output.asked.lock(),
        [PlayerAction::Jump { song: "12".into() }, PlayerAction::Next]
    );
}

#[tokio::test]
async fn pins_names_and_bad_input() {
    let s = Setup::new().await;
    let session = |name: &str, pin: &str| json!({ "name": name, "pin": pin, "client": "web" });
    let (status, answer) = s
        .call(
            Method::POST,
            "/api/session",
            None,
            Some(session("<>", "2468")),
        )
        .await;
    assert_eq!(
        (status.as_u16(), &answer["code"]),
        (400, &json!("badRequest"))
    );
    let (status, answer) = s
        .call(Method::POST, "/api/session", None, Some(json!("x")))
        .await;
    assert_eq!(
        (status.as_u16(), &answer["code"]),
        (400, &json!("badRequest"))
    );
    let huge = json!({ "name": "x".repeat(20_000), "client": "web" });
    let (status, answer) = s.call(Method::POST, "/api/session", None, Some(huge)).await;
    assert_eq!(
        (status.as_u16(), &answer["code"]),
        (413, &json!("tooLarge"))
    );

    for _ in 0..5 {
        let (_, answer) = s
            .call(Method::POST, "/api/session", None, Some(session("A", "1")))
            .await;
        assert_eq!(answer["code"], "wrongPin");
    }
    let (_, answer) = s
        .call(
            Method::POST,
            "/api/session",
            None,
            Some(session("A", "2468")),
        )
        .await;
    assert_eq!(answer["code"], "blocked");
}

#[tokio::test]
async fn the_host_clears_the_chat_for_everybody() {
    let s = Setup::new().await;
    let member = s.join("Mina", Some("2468")).await;
    let guest = s.join("Guest", None).await;
    let (mut socket, mut guest_socket) = (s.connect(&member).await, s.connect(&guest).await);
    let hub = s.hub.shared();
    hub.chat_from_voice("Joon", "one");
    hub.chat_from_voice("Joon", "two");
    event(&mut socket, "chat").await;
    let last = event(&mut socket, "chat").await["message"]["id"].clone();
    hub.clear_chat();
    assert_eq!(event(&mut socket, "chatRemoved").await["until"], last);
    let left = async || {
        let page = s
            .call(Method::GET, "/api/chat", Some(&member), None)
            .await
            .1;
        page["messages"].as_array().unwrap().len()
    };
    assert_eq!(left().await, 0);
    let file = s.folder.path().join("hub/chat.json");
    assert_eq!(std::fs::read_to_string(&file).unwrap().trim(), "[]");

    // A new message is not taken for one of the old ones.
    hub.chat_from_voice("Joon", "three");
    let next = event(&mut socket, "chat").await["message"]["id"].clone();
    assert!(next.as_u64() > last.as_u64());

    // Nothing is older than a day, so nothing goes.
    hub.set_settings(HubSettings {
        chat_keep: ChatKeep::Day,
        ..hub.settings()
    });
    assert_eq!(left().await, 1);

    // With one chat per session, nothing stays on the phone after the end.
    hub.set_settings(HubSettings {
        chat_keep: ChatKeep::Session,
        ..hub.settings()
    });
    assert_eq!(left().await, 1);
    // A guest hears nothing about the chat.
    hub.set_talking(BTreeSet::from([3]));
    loop {
        match guest_socket.next().await.unwrap().unwrap() {
            Message::Text(text) if text.contains("\"chat") => panic!("a guest got {text}"),
            Message::Text(text) if text.contains("\"talk\"") => break,
            _ => {}
        }
    }
    let folder = s.folder;
    drop(s.hub);
    let file = folder.path().join("hub/chat.json");
    assert_eq!(std::fs::read_to_string(&file).unwrap().trim(), "[]");
}

#[tokio::test]
async fn old_chats_go_by_the_rule_of_the_host() {
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH);
    let now = now.unwrap().as_millis() as u64;
    let hour = 60 * 60 * 1000;
    let times = [now - 25 * hour, now - 23 * hour, now - hour];
    for (keep, left) in [
        (ChatKeep::Always, 3),
        (ChatKeep::Day, 2),
        (ChatKeep::Session, 0),
    ] {
        let s = Setup::with_chat(keep, &times).await;
        let file = s.folder.path().join("hub/chat.json");
        let on_disk = || {
            let text = std::fs::read_to_string(&file).unwrap();
            serde_json::from_str::<Vec<ChatMessage>>(&text).map_or(99, |m| m.len())
        };
        for _ in 0..100 {
            if on_disk() == left {
                break;
            }
            tokio::time::sleep(Duration::from_millis(30)).await;
        }
        assert_eq!(on_disk(), left, "{keep:?} on the disk");
        let member = s.join("Mina", Some("2468")).await;
        let page = s.call(Method::GET, "/api/chat", Some(&member), None).await;
        let messages = page.1["messages"].as_array().unwrap().len();
        assert_eq!(messages, left, "{keep:?}");
    }
}

#[tokio::test]
async fn chat_goes_both_ways_as_plain_text() {
    let s = Setup::new().await;
    let member = s.join("Sora", Some("2468")).await;
    let guest = s.join("Look", None).await;
    let mut socket = s.connect(&member).await;
    let mut other = s.connect(&guest).await;
    event(&mut socket, "state").await;
    event(&mut other, "state").await;

    let nasty = "<img src=x onerror=alert(1)>";
    s.call(
        Method::POST,
        "/api/chat",
        Some(&member),
        Some(json!({ "text": nasty })),
    )
    .await;
    let message = event(&mut socket, "chat").await["message"].clone();
    assert_eq!(
        (&message["text"], &message["from"]),
        (&json!(nasty), &json!("Sora"))
    );
    assert_eq!(*s.backend.chat.lock(), [("Sora".into(), nasty.into())]);

    s.hub.shared().chat_from_voice("Mina", "hello");
    assert_eq!(
        event(&mut socket, "chat").await["message"]["source"],
        "voice"
    );
    let (_, page) = s
        .call(Method::GET, "/api/chat?limit=1", Some(&member), None)
        .await;
    assert_eq!(
        (&page["messages"][0]["text"], &page["hasMore"]),
        (&json!("hello"), &json!(true))
    );

    // The guest must have seen nothing of it.
    s.hub.shared().set_talking(BTreeSet::from([3]));
    loop {
        match other.next().await.unwrap().unwrap() {
            Message::Text(text) if text.contains("\"chat\"") => panic!("a guest got {text}"),
            Message::Text(text) if text.contains("\"talk\"") => break,
            _ => {}
        }
    }

    let mut refused = 0;
    for _ in 0..10 {
        let body = Some(json!({ "text": "spam" }));
        let (status, _) = s.call(Method::POST, "/api/chat", Some(&member), body).await;
        refused += u32::from(status == StatusCode::TOO_MANY_REQUESTS);
    }
    assert!(
        refused >= 5,
        "only {refused} of 10 fast messages were refused"
    );
}

#[tokio::test]
async fn members_talk_and_range_events() {
    let s = Setup::new().await;
    let token = s.join("Sora", Some("2468")).await;
    let mut socket = s.connect(&token).await;
    let state = event(&mut socket, "state").await["state"].clone();
    assert_eq!(state["you"]["role"], "member");
    let names: Vec<_> = state["members"]
        .as_array()
        .unwrap()
        .iter()
        .map(|m| m["name"].clone())
        .collect();
    assert_eq!(names, ["Jacob", "Mina", "Sora", "DJ_Jacob"]);
    assert!(
        !state.to_string().contains("test-voice"),
        "the password must not be in the state"
    );

    s.hub.shared().set_talking(BTreeSet::from([3]));
    assert_eq!(event(&mut socket, "talk").await["talking"], json!(["m:3"]));
    s.hub.shared().announce_range("Mina", RangeChange::Left);
    assert_eq!(event(&mut socket, "range").await["change"], "left");
    s.hub.shared().set_voice(VoiceView::default());
    let state = event(&mut socket, "state").await["state"].clone();
    assert_eq!(state["hub"]["online"], false);

    socket.send(text(&json!({ "type": "ping" }))).await.unwrap();
    event(&mut socket, "pong").await;
}

#[tokio::test]
async fn listening_is_limited_and_announced() {
    let s = Setup::new().await;
    let (a, b) = (
        s.join("Sora", Some("2468")).await,
        s.join("Mina", Some("2468")).await,
    );
    let guest = s.join("Look", None).await;
    let listen = text(&json!({ "type": "listen", "voice": true, "music": false }));

    let mut nobody = s.connect(&guest).await;
    nobody.send(listen.clone()).await.unwrap();
    assert_eq!(
        event(&mut nobody, "listenRefused").await["code"],
        "forbidden"
    );

    let mut first = s.connect(&a).await;
    first.send(listen.clone()).await.unwrap();
    let chat = event(&mut first, "chat").await;
    assert_eq!(chat["message"]["from"], "Sora");
    assert_eq!(chat["message"]["text"], "Sora started listening");
    assert_eq!(
        *s.backend.chat.lock(),
        [("WiFiVC".into(), "Sora started listening".into())]
    );

    // A second window of the same person counts too.
    let mut window = s.connect(&a).await;
    window.send(listen.clone()).await.unwrap();
    let refused = event(&mut window, "listenRefused").await;
    assert_eq!(refused["code"], "rateLimited");
    window.close(None).await.unwrap();

    let mut second = s.connect(&b).await;
    second.send(listen.clone()).await.unwrap();
    assert_eq!(
        event(&mut second, "listenRefused").await["code"],
        "rateLimited"
    );

    s.hub.shared().push_sound(BUS_MUSIC, &[1; 640]);
    s.hub.shared().push_sound(BUS_VOICE, &[-2; 320]);
    let frame = loop {
        if let Message::Binary(frame) = first.next().await.unwrap().unwrap() {
            break frame;
        }
    };
    assert_eq!(frame.len(), 5 + 640, "only the bus that was asked for");
    assert_eq!(frame[..7], [BUS_VOICE, 0, 0, 0, 0, 0xfe, 0xff]);

    first.close(None).await.unwrap();
    drop(first);
    for _ in 0..100 {
        if !s.hub.shared().has_listeners() {
            break;
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    second.send(listen).await.unwrap();
    event(&mut second, "chat").await;
    assert!(s.hub.shared().has_listeners(), "the place is free again");
}

#[tokio::test]
async fn uploads_are_checked_and_can_be_queued() {
    let s = Setup::new().await;
    let token = s.join("Sora", Some("2468")).await;
    let other = s.join("Alex", Some("2468")).await;

    let (status, answer) = s
        .upload(&token, "virus.mp3", b"MZ not music at all".to_vec())
        .await;
    assert_eq!(
        (status.as_u16(), &answer["code"]),
        (415, &json!("notAudio"))
    );
    let (status, _) = s.upload(&token, "../../up.wav", tone()).await;
    assert_eq!(status, 400);
    let (status, answer) = s
        .upload(&token, "fake.mp3", [b"ID3".as_slice(), &[0; 500]].concat())
        .await;
    assert_eq!(
        (status.as_u16(), &answer["code"]),
        (415, &json!("notAudio"))
    );
    let big = [b"ID3".as_slice(), &vec![0; 1_100_000]].concat();
    let (status, _) = s.upload(&token, "big.mp3", big).await;
    assert_eq!(status, 413);
    let files = || {
        std::fs::read_dir(s.folder.path().join("hub/uploads"))
            .unwrap()
            .count()
    };
    assert_eq!(files(), 0, "refused files are removed");

    let (status, track) = s.upload(&token, "First snow.wav", tone()).await;
    assert_eq!(
        (status.as_u16(), &track["title"]),
        (200, &json!("First snow"))
    );
    assert_eq!(files(), 1);

    let body = Some(json!({ "trackId": track["id"] }));
    let (status, item) = s.call(Method::POST, "/api/queue", Some(&token), body).await;
    assert_eq!((status.as_u16(), &item["addedBy"]), (200, &json!("Sora")));
    let path = format!("/api/queue/{}", item["id"]);
    assert_eq!(
        s.call(Method::DELETE, &path, Some(&other), None).await.0,
        403
    );
    assert_eq!(
        s.call(Method::DELETE, &path, Some(&token), None).await.0,
        204
    );
    assert!(s.dj.queue_item(item["id"].as_u64().unwrap()).is_none());
}

#[tokio::test]
async fn names_belong_to_the_person_who_is_here() {
    let s = Setup::new().await;
    for name in ["Jacob", "jacob", "dj_jacob"] {
        let (status, answer) = s.try_join(name, Some("2468"), 9).await;
        assert_eq!(
            (status.as_u16(), &answer["code"]),
            (409, &json!("nameTaken")),
            "{name}"
        );
    }
    let (_, sora) = s.try_join("Sora", Some("2468"), 1).await;
    let mut socket = s.connect(sora["token"].as_str().unwrap()).await;
    event(&mut socket, "state").await;
    let (status, _) = s.try_join("sora", Some("2468"), 2).await;
    assert_eq!(status, 409, "from another phone");
    let (status, again) = s.try_join("Sora", Some("2468"), 1).await;
    assert_eq!(status, 200, "from a second browser on the same phone");
    assert_eq!(again["you"]["id"], sora["you"]["id"]);
}

#[tokio::test]
async fn kicks_and_new_pins_end_sessions() {
    let s = Setup::new().await;
    let token = s.join("Sora", Some("2468")).await;
    let host = s.hub.shared().host_token().unwrap();
    let mut socket = s.connect(&token).await;
    let state = event(&mut socket, "state").await["state"].clone();
    let id = state["you"]["id"].clone();

    let kick = |id: Value| Some(json!({ "memberId": id }));
    let (status, _) = s
        .call(
            Method::POST,
            "/api/admin/kick",
            Some(&host),
            kick(json!("m:1")),
        )
        .await;
    assert_eq!(status, 403, "nobody kicks the host");
    let (status, _) = s
        .call(
            Method::POST,
            "/api/admin/kick",
            Some(&host),
            kick(json!("m:3")),
        )
        .await;
    assert_eq!((status.as_u16(), s.backend.kicked.load(Relaxed)), (204, 3));
    s.call(Method::POST, "/api/admin/kick", Some(&host), kick(id))
        .await;
    assert_eq!(closed_with(&mut socket).await, CLOSE_UNAUTHORIZED);

    let (status, answer) = s.try_join("Sora", Some("2468"), 4).await;
    assert_eq!((status.as_u16(), &answer["code"]), (403, &json!("removed")));
    let (_, again) = s.try_join("Sora", Some("2468"), 77).await;
    let again = again["token"].as_str().unwrap().to_string();
    let mut socket = s.connect(&again).await;
    event(&mut socket, "state").await;
    let mut settings = s.hub.shared().settings();
    settings.pin = "1357".into();
    s.hub.shared().set_settings(settings);
    assert_eq!(closed_with(&mut socket).await, CLOSE_UNAUTHORIZED);
    assert_eq!(
        s.call(Method::GET, "/api/chat", Some(&again), None).await.0,
        401
    );
    assert_eq!(
        s.call(Method::GET, "/api/chat", Some(&host), None).await.0,
        200
    );

    let mut stranger = s.connect("0123").await;
    assert_eq!(closed_with(&mut stranger).await, CLOSE_UNAUTHORIZED);
}

#[tokio::test]
async fn a_stopped_hub_lets_everybody_go() {
    let s = Setup::new().await;
    let token = s.join("Mina", Some("2468")).await;
    let mut socket = s.connect(&token).await;
    event(&mut socket, "state").await;
    // This client keeps its connection for the next request.
    let chat = format!("{}/api/chat", s.hub.url());
    let ask = || s.http.get(&chat).bearer_auth(&token).send();
    assert_eq!(ask().await.unwrap().status(), 200);

    let dj = Arc::downgrade(&s.dj);
    drop((s.hub, s.dj));
    let end = async { while let Some(Ok(_)) = socket.next().await {} };
    let soon = Duration::from_secs(2);
    let ended = tokio::time::timeout(soon, end).await;
    assert!(ended.is_ok(), "the live connection goes on");
    assert!(ask().await.is_err(), "the old hub still answers");
    let gone = async {
        while dj.upgrade().is_some() {
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
    };
    let gone = tokio::time::timeout(soon, gone).await;
    assert!(gone.is_ok(), "somebody still holds the DJ");
}

#[tokio::test]
async fn commands_get_one_answer_for_everybody() {
    let s = Setup::new().await;
    let hub = s.hub.shared();
    let last = || s.backend.chat.lock().last().unwrap().clone();
    let told = || s.backend.chat.lock().len();
    let mina = s.join("Mina", Some("2468")).await;
    let mut socket = s.connect(&mina).await;
    event(&mut socket, "state").await;

    // From Mumble, from the page, and from the host.
    hub.chat_from_voice("Joon", "/rank");
    assert_eq!(last().0, "WiFiVC");
    assert!(last().1.starts_with("No race is on\n"));
    assert_eq!(event(&mut socket, "chat").await["message"]["from"], "Joon");
    let answer = &event(&mut socket, "chat").await["message"];
    assert_eq!(
        (&answer["source"], &answer["from"]),
        (&json!("info"), &json!("WiFiVC"))
    );
    let body = json!({ "text": "/help" });
    s.call(Method::POST, "/api/chat", Some(&mina), Some(body))
        .await;
    assert!(last().1.contains("\n/nextTrack"));
    hub.send_chat(&hub.host(), "/currentTrack").unwrap();
    assert!(last().1.starts_with("Nothing is playing\n"));

    // The same question at once is answered already.
    let before = told();
    hub.chat_from_voice("Joon", "/currentTrack");
    assert_eq!(told(), before);

    // Only who may use the buttons can skip.
    let settings = hub.settings();
    hub.set_settings(HubSettings {
        riders_control: false,
        ..settings
    });
    hub.chat_from_voice("Joon", "/nextTrack");
    assert!(last().1.starts_with("Only the host can skip\n"));
    hub.chat_from_voice("Joon", "/tmp/file is no command");
    assert_eq!(told(), before + 1);
}

#[tokio::test]
async fn the_host_records_the_run_of_a_rider() {
    let s = Setup::new().await;
    let hub = s.hub.shared();
    let joon = VoiceUser {
        session: 7,
        name: "Joon".into(),
        channel_id: 1,
        muted: false,
        deafened: false,
        is_host: false,
        is_dj: false,
    };
    hub.set_voice(VoiceView {
        online: true,
        channels: vec![],
        host_telemetry: None,
        users: vec![joon],
    });
    let mina = s.join("Mina", Some("2468")).await;
    let mut socket = s.connect(&mina).await;
    assert!(event(&mut socket, "state").await["state"]["now"].as_u64() > Some(0));
    hub.start_race(None, Some(500), false).unwrap();
    hub.mark_run("m:7", RunMark::Go).unwrap();
    let state = hub.state(hub.host());
    let since = state
        .members
        .iter()
        .find(|m| m.id == "m:7")
        .unwrap()
        .run_since;
    assert!(since.is_some_and(|at| at <= state.now && state.now - at < 5_000));
    hub.mark_run("m:7", RunMark::Goal).unwrap();
    let race = hub.state(hub.host()).race.unwrap();
    assert_eq!(
        (race.ranking.len(), race.ranking[0].name.as_str()),
        (1, "Joon")
    );
    assert!(
        s.backend
            .chat
            .lock()
            .last()
            .unwrap()
            .1
            .starts_with("Joon · 0:00.")
    );
    assert!(
        hub.mark_run("m:99", RunMark::Go).is_err(),
        "nobody like that"
    );
}

async fn closed_with(socket: &mut Socket) -> u16 {
    loop {
        if let Message::Close(Some(frame)) = socket.next().await.unwrap().unwrap() {
            return frame.code.into();
        }
    }
}

#[tokio::test]
async fn answers_carry_safety_headers_and_the_app_file_is_whole() {
    let s = Setup::new().await;
    let answer = s
        .http
        .get(format!("{}/nothing", s.hub.url()))
        .send()
        .await
        .unwrap();
    assert_eq!(answer.status(), 404);
    let policy = answer.headers()["content-security-policy"]
        .to_str()
        .unwrap()
        .to_string();
    assert!(policy.contains("default-src 'self'") && policy.contains("frame-ancestors 'none'"));
    assert!(!answer.headers().contains_key("access-control-allow-origin"));

    let token = s.join("Alex", Some("2468")).await;
    let url = format!("{}/api/app.apk", s.hub.url());
    let answer = s.http.get(url).bearer_auth(&token).send().await.unwrap();
    assert_eq!(answer.headers()["content-length"], "200000");
    assert_eq!(answer.bytes().await.unwrap().len(), 200_000);
}

#[tokio::test]
async fn a_race_listens_to_every_chat() {
    let s = Setup::new().await;
    let hub = s.hub.shared();
    let mina = s.join("Mina", Some("2468")).await;
    let mut socket = s.connect(&mina).await;
    event(&mut socket, "state").await;
    let user = VoiceUser {
        session: 7,
        name: "Joon".into(),
        channel_id: 1,
        muted: false,
        deafened: false,
        is_host: false,
        is_dj: false,
    };
    let host = VoiceUser {
        session: 1,
        name: "Jacob".into(),
        is_host: true,
        ..user.clone()
    };
    hub.set_voice(VoiceView {
        online: true,
        channels: vec![],
        host_telemetry: None,
        users: vec![host, user],
    });

    assert!(hub.start_race(None, Some(5), false).is_err(), "too short");
    let name = Some("Powder\n".into());
    hub.start_race(name, Some(500), false).unwrap();
    let guest = s.join("Look", None).await;
    let mut guest_socket = s.connect(&guest).await;
    let race = &event(&mut socket, "race").await["race"];
    assert_eq!(
        (&race["courseM"], &race["slope"]),
        (&json!(500), &json!("Powder"))
    );
    let rules = event(&mut socket, "chat").await;
    assert_eq!(rules["message"]["source"], "race");
    assert_eq!(rules["message"]["from"], "WiFiVC");

    // The host corrects the slope. A wrong length and an answer for another race change nothing.
    let id = hub.state(hub.host()).race.unwrap().id;
    assert!(hub.set_race_slope(id, "Ridge", 5).is_err());
    assert!(hub.set_race_slope(id, " \n", 500).is_err());
    hub.set_race_slope(id + 1, "Ridge", 700).unwrap();
    hub.set_race_slope(id, "Ridge\n", 800).unwrap();
    let race = &event(&mut socket, "race").await["race"];
    assert_eq!(
        (&race["courseM"], &race["slope"]),
        (&json!(800), &json!("Ridge"))
    );

    // One rider writes in the voice app, one on the page, and the host in the app.
    let run = |name: &str| {
        let members = hub.state(hub.host()).members;
        members.into_iter().find(|m| m.name == name).unwrap().run
    };
    hub.chat_from_voice("Joon", "/Go!");
    assert_eq!(run("Joon"), RunState::Running);
    hub.chat_from_voice("Joon", "/cancel");
    assert_eq!(run("Joon"), RunState::None);
    hub.chat_from_voice("Joon", "/go");
    for word in ["/go", "/goal"] {
        let body = json!({ "text": word });
        let (status, _) = s
            .call(Method::POST, "/api/chat", Some(&mina), Some(body))
            .await;
        assert_eq!(status, StatusCode::NO_CONTENT);
        hub.send_chat(&hub.host(), word).unwrap();
    }
    hub.chat_from_voice("Joon", "/goal");
    assert_eq!(run("Joon"), RunState::Down);
    assert_eq!(run("Mina"), RunState::Down);
    assert_eq!(run("Jacob"), RunState::Down);

    let race = hub.state(hub.host()).race.unwrap();
    assert_eq!(race.ranking.len(), 3);
    assert!(race.ranking.iter().all(|r| r.runs == 1 && r.kmh.is_some()));
    // The voice channel sees the results too.
    let told = s.backend.chat.lock().clone();
    let results = told.iter().filter(|(_, text)| text.contains("Rank"));
    assert_eq!(results.count(), 3);
    assert_eq!(race.tries.len(), 3);
    hub.reset_race();
    let now = hub.state(hub.host());
    assert!(now.race.unwrap().ranking.is_empty());
    assert_eq!(now.races, std::slice::from_ref(&race));
    loop {
        let races = event(&mut socket, "races").await["races"].clone();
        if races[0]["ranking"].as_array().is_some_and(|r| r.len() == 3) {
            break;
        }
    }
    // A guest sees the ranking, but no list of runs and no older leaderboards.
    let (_, look) = s.call(Method::GET, "/api/state", Some(&guest), None).await;
    assert_eq!(look["races"], json!([]));
    let mut most = 0;
    loop {
        let next = tokio::time::timeout(Duration::from_secs(5), guest_socket.next()).await;
        let Message::Text(text) = next.unwrap().unwrap().unwrap() else {
            continue;
        };
        let event: Value = serde_json::from_str(&text).unwrap();
        assert_ne!(event["type"], "races");
        if event["type"] == "race" {
            assert_eq!(event["race"]["tries"], json!([]));
            let ranked = event["race"]["ranking"].as_array().unwrap().len();
            if most == 3 && ranked == 0 {
                break;
            }
            most = most.max(ranked);
        }
    }
    hub.delete_race(race.id);
    assert!(hub.state(hub.host()).races.is_empty());
    hub.chat_from_voice("Joon", "/go");
    hub.chat_from_voice("Joon", "/goal");
    hub.stop_race();
    assert!(hub.state(hub.host()).race.is_none());
    assert_eq!(hub.state(hub.host()).races.len(), 1);
    let last = s.backend.chat.lock().last().unwrap().1.clone();
    assert!(
        last.starts_with("The race is over\nRidge · 800 m\n\n1. "),
        "{last}"
    );
}
