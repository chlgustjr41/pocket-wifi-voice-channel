//! Whole engines against real voice servers, with test bots as plain Mumble
//! users. Start the servers first:
//!   docker compose -f tools/test-server/compose.yaml up -d
//! Then: cargo test -p wifivc-core --test live_room -- --ignored --test-threads=1

use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::Arc;
use std::time::{Duration, Instant};

use parking_lot::Mutex;
use tempfile::TempDir;
use tokio::time::sleep;
use wifivc::*;
use wifivc_common::model::{
    AppPlayer, AppSong, ChatKeep, ChatMessage, ChatSource, ErrorCode, MemberKind, OtherApp,
    PlayerAction, PlayerStatus, RangeChange, Role,
};
use wifivc_mumble::{Event, TextTarget};
use wifivc_testbot::{Bot, BotOptions, Recording};

const UMURMUR: u16 = 64738;
const UMURMUR_LOW: u16 = 64739;
const SECOND: Duration = Duration::from_secs(1);
/// Not the PIN of the example host, so that an open browser page stays out.
const PIN: &str = "7351";

#[derive(Default)]
struct Seen {
    state: Mutex<Option<RoomState>>,
    notices: Mutex<Vec<Notice>>,
    chat: Mutex<Vec<ChatMessage>>,
    asked: Mutex<Vec<PlayerAction>>,
}

impl Listener for Seen {
    fn on_state(&self, state: RoomState) {
        *self.state.lock() = Some(state);
    }

    fn on_notice(&self, notice: Notice) {
        self.notices.lock().push(notice);
    }

    fn on_chat(&self, message: ChatMessage) {
        self.chat.lock().push(message);
    }

    fn on_chat_removed(&self, until: u64) {
        self.chat.lock().retain(|m| m.id > until);
    }

    fn open_song(&self, _: String) -> i32 {
        -1
    }

    fn ask_app(&self, action: PlayerAction) {
        self.asked.lock().push(action);
    }
}

/// One phone: the engine with everything it told the app.
struct Phone {
    engine: Arc<Engine>,
    seen: Arc<Seen>,
    folder: TempDir,
}

impl Phone {
    fn new() -> Self {
        let folder = tempfile::tempdir().unwrap();
        let seen = Arc::new(Seen::default());
        let path = folder.path().to_str().unwrap().to_string();
        let engine = Engine::new(path, seen.clone()).unwrap();
        Self {
            engine,
            seen,
            folder,
        }
    }

    async fn join(port: u16, name: &str) -> Self {
        let phone = Self::new();
        phone.engine.connect(profile(port, name));
        phone
            .until("connected", |s| s.link == Link::Connected)
            .await;
        phone
    }

    /// A rider who types the PIN when the app asks for it.
    async fn join_with_pin(port: u16, name: &str, host: &str) -> Self {
        let phone = Self::join(port, name).await;
        phone.asked_for_pin(host).await;
        // Whoever puts the question off can have it again.
        phone.seen.notices.lock().clear();
        phone.engine.ask_for_pin();
        let hub_id = phone.asked_for_pin(host).await;
        phone.engine.set_pin(hub_id, Some(PIN.into()));
        phone.until("the hub", is_member).await;
        phone
    }

    async fn asked_for_pin(&self, host: &str) -> String {
        let asked = || {
            let notices = self.seen.notices.lock();
            notices.iter().find_map(|n| match n {
                Notice::PinNeeded { host_name, hub_id } if host_name == host => {
                    Some(hub_id.clone())
                }
                _ => None,
            })
        };
        wait("the question for the PIN", || asked().is_some()).await;
        asked().unwrap()
    }

    /// A phone in host mode with these songs.
    async fn host(port: u16, name: &str, songs: &[PathBuf]) -> Self {
        let phone = Self::join(port, name).await;
        phone
            .engine
            .start_host(host_settings(port, name))
            .await
            .unwrap();
        let files = songs.iter().map(|path| music_file(path)).collect();
        let result = phone.engine.scan_music(files).await.unwrap();
        assert_eq!((result.songs as usize, result.unreadable), (songs.len(), 0));
        let engine = phone.engine.clone();
        wait("the DJ", || {
            engine.host_status().is_some_and(|s| s.dj_online)
        })
        .await;
        phone
    }

    fn state(&self) -> RoomState {
        self.seen.state.lock().clone().expect("a state")
    }

    async fn until(&self, what: &str, test: impl Fn(&RoomState) -> bool) {
        wait(what, || self.seen.state.lock().as_ref().is_some_and(&test)).await;
    }

    async fn hears_of(&self, notice: Notice) {
        wait(&format!("{notice:?}"), || {
            self.seen.notices.lock().contains(&notice)
        })
        .await;
    }

    async fn chat_says(&self, from: &str, text: &str) -> ChatMessage {
        wait(text, || self.find_chat(from, text).is_some()).await;
        self.find_chat(from, text).unwrap()
    }

    fn find_chat(&self, from: &str, text: &str) -> Option<ChatMessage> {
        let chat = self.seen.chat.lock();
        chat.iter()
            .find(|m| m.from == from && m.text == text)
            .cloned()
    }

    async fn speak(&self, freq: f32, length: Duration) {
        self.sound_at_mic(freq, 0.4, length).await;
    }

    /// Plays a tone into the microphone at real speed, like the app does.
    async fn sound_at_mic(&self, freq: f32, amplitude: f32, length: Duration) {
        let mut ticks = tokio::time::interval(Duration::from_millis(10));
        for n in 0..length.as_millis() as usize / 10 {
            ticks.tick().await;
            let sound = (0..480).map(|i| sine(freq, n * 480 + i, amplitude));
            self.engine
                .push_mic(sound.flat_map(i16::to_le_bytes).collect());
        }
    }

    /// Runs the speaker of this phone and keeps what it plays.
    async fn listen(&self, length: Duration) -> Recording {
        let mut samples = Vec::new();
        let mut ticks = tokio::time::interval(Duration::from_millis(10));
        for _ in 0..length.as_millis() / 10 {
            ticks.tick().await;
            let sound = self.engine.pull_speaker();
            if sound.is_empty() {
                samples.extend([0; 480]);
            }
            samples.extend(
                sound
                    .as_chunks::<2>()
                    .0
                    .iter()
                    .map(|b| i16::from_le_bytes(*b)),
            );
        }
        Recording { samples }
    }
}

fn is_member(state: &RoomState) -> bool {
    let hub = state.hub.as_ref();
    hub.is_some_and(|h| h.role == Some(Role::Member))
}

fn sine(freq: f32, n: usize, amplitude: f32) -> i16 {
    let angle = f64::from(freq) * n as f64 / 48_000.0 * std::f64::consts::TAU;
    (angle.sin() * f64::from(amplitude) * 32_767.0) as i16
}

fn profile(port: u16, name: &str) -> ServerProfile {
    ServerProfile {
        host: "127.0.0.1".into(),
        port,
        name: name.into(),
        password: "test-voice".into(),
        admin_password: (name == "Jacob").then(|| "test-admin".into()),
        fingerprint: None,
    }
}

fn host_settings(port: u16, name: &str) -> HostSettings {
    HostSettings {
        name: name.into(),
        pin: PIN.into(),
        bind: "127.0.0.1".into(),
        voice_address: "127.0.0.1".into(),
        voice_port: port,
        voice_password: "test-voice".into(),
        short_url: None,
        app_file: None,
        limits: HubLimits {
            max_upload_mb: 10,
            max_uploads_total_mb: 50,
            max_listeners: 4,
        },
        music: MusicSettings {
            bitrate: 96_000,
            duck: true,
            duck_percent: 25,
        },
        riders_control: true,
        chat_keep: ChatKeep::Always,
    }
}

fn music_file(path: &Path) -> MusicFile {
    MusicFile {
        location: path.to_str().unwrap().into(),
        file_name: path.file_name().unwrap().to_str().unwrap().into(),
        size: path.metadata().unwrap().len(),
        modified: 0,
    }
}

/// Writes a test tone that glides from one frequency to another.
fn write_song(folder: &Path, name: &str, seconds: f64, from: f64, to: f64) -> PathBuf {
    let path = folder.join(name);
    let spec = hound::WavSpec {
        channels: 1,
        sample_rate: 48_000,
        bits_per_sample: 16,
        sample_format: hound::SampleFormat::Int,
    };
    let mut file = hound::WavWriter::create(&path, spec).unwrap();
    let count = (seconds * 48_000.0) as usize;
    let mut angle = 0.0f64;
    for n in 0..count {
        let freq = from + (to - from) * n as f64 / count as f64;
        angle += freq / 48_000.0 * std::f64::consts::TAU;
        file.write_sample((angle.sin() * 0.5 * 32_767.0) as i16)
            .unwrap();
    }
    file.finalize().unwrap();
    path
}

async fn wait(what: &str, test: impl Fn() -> bool) {
    let end = Instant::now() + 10 * SECOND;
    while !test() {
        assert!(Instant::now() < end, "waited too long for: {what}");
        sleep(Duration::from_millis(5)).await;
    }
}

async fn bot(port: u16, name: &str) -> Bot {
    Bot::join(BotOptions::local(port, name))
        .await
        .expect("is the test server running?")
}

async fn next_text(bot: &Bot, part: &str) -> String {
    let text = bot.wait_for_event(5 * SECOND, |e| match e {
        Event::Text { html, .. } if html.contains(part) => Some(html.clone()),
        _ => None,
    });
    text.await.unwrap_or_else(|| panic!("no text with {part}"))
}

fn slice(sound: &Recording, from: Duration, to: Duration) -> Recording {
    let at = |t: Duration| (t.as_millis() as usize * 48).min(sound.samples.len());
    Recording {
        samples: sound.samples[at(from)..at(to)].to_vec(),
    }
}

/// Finds the song by name and plays it. Returns when music is on its way.
async fn play(host: &Phone, song: &str) {
    let page = host.engine.search_songs(song.into(), 0).await.unwrap();
    assert_eq!(page.total, 1, "{song}");
    host.engine
        .add_to_queue(page.tracks[0].id.clone())
        .await
        .unwrap();
    host.engine
        .player(PlayerAction::Volume { percent: 100 })
        .await
        .unwrap();
    host.engine.player(PlayerAction::Play).await.unwrap();
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn phones_talk_and_know_each_other() {
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let bot = bot(UMURMUR, "Alex").await;

    // The rider finds the hub alone, and everybody sees everybody.
    host.engine.report(Some(80), Some(-50));
    mina.engine.report(Some(60), Some(-65));
    for phone in [&host, &mina] {
        phone.until("four members", |s| s.members.len() == 4).await;
        let names: Vec<_> = phone
            .state()
            .members
            .iter()
            .map(|m| (m.name.clone(), m.kind, m.is_host))
            .collect();
        let expected = [
            ("Jacob", MemberKind::App, true),
            ("Alex", MemberKind::Mumble, false),
            ("Mina", MemberKind::App, false),
            ("DJ_Jacob", MemberKind::Dj, false),
        ];
        assert_eq!(names, expected.map(|(n, k, h)| (n.to_string(), k, h)));
    }
    mina.until("the battery of the host", |s| {
        s.members[0].battery == Some(80)
    })
    .await;

    // Nothing is sent before the talk key is down.
    mina.speak(1000.0, Duration::from_millis(200)).await;
    assert!(!mina.state().talking && !mina.state().mic_wanted);
    mina.engine.talk_key(true);
    mina.until("the microphone", |s| s.mic_wanted).await;
    let (_, at_host, at_bot) = tokio::join!(
        async {
            mina.speak(1000.0, 2 * SECOND).await;
            mina.engine.talk_key(false);
        },
        host.listen(3 * SECOND),
        bot.record(3 * SECOND),
    );
    for (who, heard) in [("host", at_host), ("bot", at_bot)] {
        let (length, gap) = heard.sound_and_gap();
        let first = heard.first_sound().unwrap_or_default();
        println!("{who}: first sound {first:?}, {length:?} long, gap {gap:?}");
        assert!(first < Duration::from_millis(300), "{who}: {first:?}");
        assert!(gap <= Duration::from_millis(60), "{who}: {gap:?}");
        assert!(heard.tone(1000.0) > 0.2, "{who}");
    }
    let notices = mina.seen.notices.lock().clone();
    assert!(notices.contains(&Notice::TalkStarted) && notices.contains(&Notice::TalkStopped));

    // The earwear button starts and stops, although the key must be held.
    mina.engine.talk_button();
    mina.until("the microphone", |s| s.mic_wanted).await;
    mina.engine.talk_button();
    mina.until("no microphone", |s| !s.mic_wanted).await;

    // Muted people cannot talk, and everybody sees it.
    mina.engine.set_silence(true, false);
    mina.engine.talk_key(true);
    mina.hears_of(Notice::TalkRefused).await;
    host.until("the mute sign", |s| s.members[2].muted).await;
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn speech_opens_the_microphone_and_a_quiet_room_does_not() {
    let mina = Phone::join(UMURMUR, "Mina").await;
    let bot = bot(UMURMUR, "Alex").await;
    mina.engine.set_talk(TalkSettings {
        mode: TalkMode::Voice,
        threshold_db: -42.0,
        hold_ms: 400,
        tap_limit_s: 60,
        bitrate: 32_000,
    });
    mina.until("the microphone", |s| s.mic_wanted).await;
    let quiet = async |length| mina.sound_at_mic(300.0, 0.003, length).await;

    quiet(2 * SECOND).await;
    assert!(!mina.state().talking && bot.arrivals().is_empty());

    let (heard, ()) = tokio::join!(bot.record(3 * SECOND), async {
        mina.speak(1000.0, SECOND).await;
        quiet(SECOND).await;
    });
    let (length, gap) = heard.sound_and_gap();
    println!("{length:?} of 1 s arrived, gap {gap:?}");
    assert!(
        length >= Duration::from_millis(980),
        "the first word is whole"
    );
    assert!(gap <= Duration::from_millis(20), "{gap:?}");
    let last = bot.arrivals().last().copied();
    assert!(last.is_some_and(|(_, _, is_end)| is_end), "{last:?}");
    assert!(!mina.state().talking);
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn everybody_sees_who_speaks_and_how_loud() {
    let mina = Phone::join(UMURMUR, "Mina").await;
    let joon = Phone::join(UMURMUR, "Joon").await;
    let mina_id = mina.state().my_id.unwrap();
    assert!(joon.engine.voice_levels().is_empty());

    // Speaks for a second. The levels are from the middle of it.
    let speak = async |gain: f32| {
        mina.engine.set_mic_volume(gain);
        mina.engine.talk_key(true);
        let look = async {
            tokio::time::sleep(SECOND * 7 / 10).await;
            (mina.engine.voice_levels(), joon.engine.voice_levels())
        };
        let sound = mina.sound_at_mic(500.0, 0.05, SECOND);
        let (_, _, (own, other)) = tokio::join!(sound, joon.listen(SECOND), look);
        mina.engine.talk_key(false);
        tokio::time::sleep(SECOND).await;
        println!("gain {gain}: own {own:?}, other {other:?}");
        assert_eq!(own.len(), 1);
        assert_eq!(other.len(), 1);
        (own[&mina_id], other[&mina_id])
    };
    let (own, other) = speak(1.0).await;
    assert!(own > 0.2 && (own - other).abs() < 0.1);
    let (own_loud, other_loud) = speak(4.0).await;
    assert!(own_loud > own + 0.2 && other_loud > other + 0.2);
    assert!(mina.engine.voice_levels().is_empty() && joon.engine.voice_levels().is_empty());
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn chat_reaches_everybody_once() {
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    // A-8: the address comes on connect and when somebody asks.
    let bot = bot(UMURMUR, "Alex").await;
    let hub = host.state().hub.unwrap().url;
    assert!(next_text(&bot, "wifivc-hub").await.contains(&hub));
    bot.forget_events();
    let channel = bot.client.with_model(|m| m.me().unwrap().channel_id);
    bot.client.send_text(TextTarget::Channel(channel), "!hub");
    next_text(&bot, "wifivc-hub").await;

    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;

    // A-9: from the page into the voice channel.
    let http = reqwest::Client::builder().no_proxy().build().unwrap();
    let session: serde_json::Value = http
        .post(format!("{hub}/api/session"))
        .json(&serde_json::json!({ "name": "Sora", "pin": PIN, "client": "web" }))
        .send()
        .await
        .unwrap()
        .json()
        .await
        .unwrap();
    let answer = http
        .post(format!("{hub}/api/chat"))
        .bearer_auth(session["token"].as_str().unwrap())
        .json(&serde_json::json!({ "text": "left <b>run</b>?" }))
        .send()
        .await
        .unwrap();
    assert_eq!(answer.status(), 204);
    let text = next_text(&bot, "[Web]").await;
    assert_eq!(text, "[Web] Sora: left &lt;b&gt;run&lt;/b&gt;?");

    bot.client
        .send_text(TextTarget::Channel(channel), "yes &amp; now");
    mina.engine.send_chat("wait for me".into()).await.unwrap();
    host.engine.send_chat("ok".into()).await.unwrap();
    next_text(&bot, "wait for me").await;
    for phone in [&host, &mina] {
        let from_web = phone.chat_says("Sora", "left <b>run</b>?").await;
        assert_eq!(from_web.source, ChatSource::Web);
        phone.chat_says("Alex", "yes & now").await;
        phone.chat_says("Mina", "wait for me").await;
        phone.chat_says("Jacob", "ok").await;
        sleep(SECOND / 2).await;
        let chat = phone.seen.chat.lock().clone();
        assert_eq!(chat.len(), 4, "nothing comes twice: {chat:#?}");
        let page = phone.engine.chat_history(None).await.unwrap();
        assert_eq!(page.messages.len(), 4);
    }

    assert!(mina.engine.clear_chat().is_err(), "only the host clears");
    host.engine.clear_chat().unwrap();
    for phone in [&host, &mina] {
        wait("the empty chat", || phone.seen.chat.lock().is_empty()).await;
        let page = phone.engine.chat_history(None).await.unwrap();
        assert_eq!(page.messages.len(), 0);
    }
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn music_plays_cleanly_and_gives_way_to_voices() {
    let folder = tempfile::tempdir().unwrap();
    let songs = [
        write_song(folder.path(), "sweep.wav", 60.0, 200.0, 4000.0),
        write_song(folder.path(), "steady.wav", 30.0, 440.0, 440.0),
    ];
    let host = Phone::host(UMURMUR, "Jacob", &songs).await;
    let bot = bot(UMURMUR, "Bot1").await;
    let talker = crate::bot(UMURMUR, "Bot2").await;
    for b in [&bot, &talker] {
        assert!(b.wait_for_udp(2 * SECOND).await);
    }

    // A-3: one minute without a gap and with an even level.
    let (_, heard) = tokio::join!(play(&host, "sweep"), bot.record(62 * SECOND));
    let (length, gap) = heard.sound_and_gap();
    println!(
        "sweep: {length:?} long, gap {gap:?}, {:?}",
        host.engine.host_status()
    );
    assert!(length.abs_diff(60 * SECOND) < Duration::from_millis(300));
    assert!(gap <= Duration::from_millis(40));
    let start = heard.first_sound().unwrap() + SECOND / 2;
    let levels = slice(&heard, start, start + 58 * SECOND).levels();
    let (low, high) = levels
        .iter()
        .fold((1.0f32, 0.0f32), |(l, h), v| (l.min(*v), h.max(*v)));
    println!("sweep level from {low:.3} to {high:.3}");
    assert!(high / low < 1.6, "the level is not steady");

    // A-4: a voice makes the music quieter, and silence brings it back.
    let (_, _, heard) = tokio::join!(
        play(&host, "steady"),
        async {
            sleep(3 * SECOND).await;
            talker.say_tone(1500.0, 2 * SECOND, 32_000).await;
        },
        bot.record(9 * SECOND),
    );
    let music = |from_ms: u64| {
        let from = Duration::from_millis(from_ms);
        slice(&heard, from, from + Duration::from_millis(100)).tone(440.0)
    };
    let full = music(2500);
    let ducked = music(4200) / full;
    let quiet_at = (3000..4200).step_by(20).find(|ms| music(*ms) < full * 0.3);
    let after = music(8500) / full;
    println!("ducking: {ducked:.3} of {full:.3}, quiet at {quiet_at:?}, after {after:.2}");
    assert!((0.20..=0.30).contains(&ducked));
    assert!((0.95..=1.05).contains(&after));
    // The voice starts at 3000. Both ways through the server and the jitter
    // buffers are in this number, and the window is 100 ms long.
    assert!(quiet_at.is_some_and(|ms| ms < 3500));

    // A-5: pause ends the transmission at once.
    bot.forget_events();
    host.engine.player(PlayerAction::Pause).await.unwrap();
    let paused = Instant::now();
    let dj = bot.client.with_model(|m| {
        m.users
            .values()
            .find(|u| u.name == "DJ_Jacob")
            .unwrap()
            .session
    });
    let ended = bot.wait(SECOND, |b| {
        b.arrivals().iter().any(|a| a.1 == dj && a.2).then_some(())
    });
    ended.await.expect("an end marker");
    println!("end marker after {:?}", paused.elapsed());
    assert!(paused.elapsed() < Duration::from_millis(300));
    host.until("pause", |s| {
        s.player
            .as_ref()
            .is_some_and(|p| p.status == PlayerStatus::Paused)
    })
    .await;
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn a_low_server_limit_lowers_the_music_quality() {
    // A-6
    let folder = tempfile::tempdir().unwrap();
    let songs = [write_song(folder.path(), "steady.wav", 10.0, 440.0, 440.0)];
    let host = Phone::host(UMURMUR_LOW, "Jacob", &songs).await;
    let bot = bot(UMURMUR_LOW, "Bot1").await;
    let status = host.engine.host_status().unwrap();
    assert_eq!(status.server_limit, 48_000);
    assert!(status.music_bitrate < 48_000);
    let bitrate = status.music_bitrate;
    host.hears_of(Notice::MusicLimited { bitrate }).await;
    let (_, heard) = tokio::join!(play(&host, "steady"), bot.record(12 * SECOND));
    let (length, gap) = heard.sound_and_gap();
    println!("at {bitrate} bit/s: {length:?} long, gap {gap:?}");
    assert!(length.abs_diff(10 * SECOND) < Duration::from_millis(300));
    assert!(gap <= Duration::from_millis(40));
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn riders_hear_and_control_the_music_app_of_the_host() {
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let bot = bot(UMURMUR, "Alex").await;
    host.until("the DJ", |s| {
        s.members.iter().any(|m| m.kind == MemberKind::Dj)
    })
    .await;

    // Test data: an app with two songs that plays a tone.
    let song = |id: &str, title: &str| AppSong {
        id: id.into(),
        title: title.into(),
        artist: None,
    };
    let player = AppPlayer {
        app: OtherApp {
            name: Some("Test Player".into()),
            can_seek: true,
            playlist: vec![song("1", "Powder"), song("2", "Lift")],
            current: Some("1".into()),
        },
        playing: true,
        title: Some("Powder".into()),
        ..AppPlayer::default()
    };
    host.engine.set_capture(true).unwrap();
    host.engine.set_app(Some(player.clone()));
    host.engine
        .player(PlayerAction::Volume { percent: 100 })
        .await
        .unwrap();
    let playing = async {
        let mut ticks = tokio::time::interval(Duration::from_millis(20));
        for frame in 0..200 {
            ticks.tick().await;
            let samples = (0..960).map(|i| sine(500.0, frame * 960 + i, 0.5));
            host.engine
                .push_capture(samples.flat_map(i16::to_le_bytes).collect());
        }
    };
    let (_, heard) = tokio::join!(playing, bot.record(3 * SECOND));
    assert!(heard.tone(500.0) > 0.1, "{}", heard.tone(500.0));

    mina.until("the app", |s| s.app.as_ref() == Some(&player.app))
        .await;
    let now = mina.state().player.unwrap();
    assert_eq!(now.item.unwrap().track.title, "Powder");
    let jump = PlayerAction::Jump { song: "2".into() };
    mina.engine.player(jump.clone()).await.unwrap();
    mina.engine.player(PlayerAction::Pause).await.unwrap();
    let actions = [PlayerAction::Volume { percent: 5 }, PlayerAction::Next];
    let refused = RoomError::Refused {
        code: ErrorCode::Forbidden,
    };
    assert_eq!(
        mina.engine.player(actions[0].clone()).await,
        Err(refused.clone())
    );
    assert_eq!(*host.seen.asked.lock(), [jump, PlayerAction::Pause]);

    let only_host = HostSettings {
        riders_control: false,
        ..host_settings(UMURMUR, "Jacob")
    };
    host.engine.set_host_settings(only_host).unwrap();
    mina.until("the new rule", |s| {
        s.hub.as_ref().is_some_and(|h| !h.riders_control)
    })
    .await;
    assert_eq!(mina.engine.player(actions[1].clone()).await, Err(refused));

    host.engine.set_capture(false).unwrap();
    mina.until("the queue again", |s| s.app.is_none()).await;
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn everybody_returns_after_the_server_does() {
    // A-7
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let lift = host
        .state()
        .channels
        .iter()
        .find(|c| c.name == "Lift")
        .unwrap()
        .id;
    for phone in [&host, &mina] {
        phone.engine.join_channel(lift);
        phone
            .until("the channel", |s| s.channel_id == Some(lift))
            .await;
    }
    host.until("the DJ follows", |s| {
        s.members
            .iter()
            .any(|m| m.kind == MemberKind::Dj && m.channel_id == Some(lift))
    })
    .await;

    let docker = |what: &str| {
        let done = Command::new("docker")
            .args([what, "wifivc-test-umurmur-1"])
            .output()
            .unwrap();
        assert!(done.status.success(), "{done:?}");
    };
    docker("stop");
    for phone in [&host, &mina] {
        phone.hears_of(Notice::ConnectionLost).await;
        phone.until("waiting", |s| s.link == Link::Waiting).await;
    }
    sleep(3 * SECOND).await;
    docker("start");
    let back = Instant::now();
    for phone in [&host, &mina] {
        // The app calls this when Android reports the Wi-Fi.
        phone.engine.network_available();
        phone.hears_of(Notice::Reconnected).await;
        phone
            .until("the old channel", |s| s.channel_id == Some(lift))
            .await;
    }
    println!("all back after {:?}", back.elapsed());
    assert!(back.elapsed() < 5 * SECOND);
    mina.engine.talk_key(true);
    let (_, heard) = tokio::join!(mina.speak(700.0, SECOND), host.listen(2 * SECOND));
    assert!(heard.tone(700.0) > 0.1);
    host.until("the DJ returns", |s| {
        s.members
            .iter()
            .any(|m| m.kind == MemberKind::Dj && m.channel_id == Some(lift))
    })
    .await;
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn leaving_vanishing_and_being_removed() {
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let sora = Phone::join(UMURMUR, "Sora").await;
    let alex = bot(UMURMUR, "Alex").await;
    sora.asked_for_pin("Jacob").await;
    host.until("everybody", |s| s.members.len() == 5).await;

    // A plain client that disappears is an alert; a goodbye is not.
    drop(alex);
    let left = Notice::Rider {
        name: "Alex".into(),
        change: RangeChange::Left,
    };
    host.hears_of(left.clone()).await;
    mina.hears_of(left).await;
    sora.engine.disconnect().await;
    host.until("Sora left", |s| s.members.iter().all(|m| m.name != "Sora"))
        .await;
    sora.until("offline", |s| s.link == Link::Offline).await;
    let alerts = host.seen.notices.lock().clone();
    let about_sora = |n: &&Notice| matches!(n, Notice::Rider { name, .. } if name == "Sora");
    assert_eq!(alerts.iter().find(about_sora), None);

    let is_mina = |s: &RoomState| s.members.iter().find(|m| m.name == "Mina").cloned();
    host.engine
        .kick(is_mina(&host.state()).unwrap().id)
        .unwrap();
    mina.until("the kick", |s| {
        matches!(
            &s.link,
            Link::Failed {
                problem: LinkProblem::Kicked { .. }
            }
        )
    })
    .await;
    host.until("Mina left", |s| is_mina(s).is_none()).await;
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn the_hub_moves_to_another_phone() {
    let jacob = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let sora = Phone::join_with_pin(UMURMUR, "Sora", "Jacob").await;
    mina.engine
        .start_host(host_settings(UMURMUR, "Mina"))
        .await
        .unwrap();
    let url = mina.engine.host_status().unwrap().url;
    let notice = Notice::OtherHost {
        host_name: "Mina".into(),
        url: url.clone(),
    };
    jacob.hears_of(notice).await;
    jacob.engine.stop_host(Some(url.clone())).await;
    for phone in [&jacob, &sora] {
        phone
            .until("the new hub", |s| {
                is_member(s) && s.hub.as_ref().unwrap().url == url
            })
            .await;
    }
    mina.until("only one DJ", |s| {
        let djs: Vec<_> = s
            .members
            .iter()
            .filter(|m| m.kind == MemberKind::Dj)
            .collect();
        djs.len() == 1 && djs[0].name == "DJ_Mina"
    })
    .await;
    drop(jacob.folder);
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn strangers_cannot_lead_riders_to_their_own_hub() {
    let host = Phone::host(UMURMUR, "Jacob", &[]).await;
    let mina = Phone::join_with_pin(UMURMUR, "Mina", "Jacob").await;
    let eve = Phone::host(UMURMUR, "Eve", &[]).await;
    let url = eve.engine.host_status().unwrap().url;
    let offer = Notice::OtherHost {
        host_name: "Eve".into(),
        url: url.clone(),
    };
    mina.hears_of(offer).await;

    let alex = bot(UMURMUR, "Alex").await;
    let target = mina.state().my_id.unwrap()[2..].parse().unwrap();
    let say = |html: &str| alex.client.send_text(TextTarget::User(target), html);
    say(&wifivc_hub::marker::hub_message(
        "http://127.0.0.1:9",
        "Jacob",
        &"1f".repeat(32),
    ));
    say("psst");
    mina.hears_of(Notice::PrivateText {
        name: "Alex".into(),
        text: "psst".into(),
    })
    .await;
    let is_offer = |n: &&Notice| matches!(n, Notice::OtherHost { .. });
    let offers = mina.seen.notices.lock().iter().filter(is_offer).count();
    assert_eq!(offers, 1, "nobody can speak in the name of Jacob");
    let hub = mina.state().hub.unwrap();
    assert!(is_member(&mina.state()) && hub.host_name == "Jacob");
    assert!(
        host.seen.chat.lock().is_empty(),
        "private texts stay private"
    );

    // A rider who goes to another hub keeps the PIN until asked for it.
    assert!(mina.engine.use_hub(url));
    let hub_id = mina.asked_for_pin("Eve").await;
    let is_guest = |s: &RoomState| s.hub.as_ref().is_some_and(|h| h.role == Some(Role::Guest));
    mina.until("a guest of Eve", is_guest).await;
    assert_ne!(hub_id, mina.asked_for_pin("Jacob").await);

    // Back at the hub of Jacob, which still knows the rider.
    assert!(mina.engine.use_hub(host.engine.host_status().unwrap().url));
    mina.until("a member again", is_member).await;
}
