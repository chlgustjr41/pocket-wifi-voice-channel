//! A host phone without a screen, for work on the web page and for tests:
//!   cargo run -p wifivc-core --example host -- <server:port> <bind address> <pin> [song files]
//! With `fake-app` in place of the song files, a made-up music app plays tones.
//! It uses the passwords of `tools/test-server`.

use std::f32::consts::TAU;
use std::sync::{Arc, Mutex};

use wifivc::*;
use wifivc_common::model::{AppPlayer, AppSong, ChatKeep, ChatMessage, OtherApp, PlayerAction};

const SONG_MS: u64 = 180_000;
const TICK_MS: u64 = 10;

/// Stands in for a music app on the phone. Every song is one tone.
struct FakeApp {
    song: usize,
    playing: bool,
    position_ms: u64,
    angle: f32,
}

impl FakeApp {
    const SONGS: [&str; 5] = ["Powder Day", "Last Lift", "Après", "Blue Run", "Night Ride"];

    fn act(&mut self, action: &PlayerAction) {
        let last = Self::SONGS.len() - 1;
        match action {
            PlayerAction::Play => self.playing = true,
            PlayerAction::Pause => self.playing = false,
            PlayerAction::Next => self.open((self.song + 1).min(last)),
            PlayerAction::Previous => self.open(self.song.saturating_sub(1)),
            PlayerAction::Seek { position_ms } => self.position_ms = *position_ms,
            PlayerAction::Jump { song } => self.open(song.parse().unwrap_or(0)),
            _ => {}
        }
    }

    fn open(&mut self, song: usize) {
        (self.song, self.position_ms, self.playing) = (song, 0, true);
    }

    fn player(&self) -> AppPlayer {
        let songs = Self::SONGS.iter().enumerate().map(|(i, title)| AppSong {
            id: i.to_string(),
            title: (*title).into(),
            artist: Some("Test Tone".into()),
        });
        AppPlayer {
            app: OtherApp {
                name: Some("Fake Music".into()),
                can_seek: true,
                playlist: songs.collect(),
                current: Some(self.song.to_string()),
            },
            playing: self.playing,
            title: Some(Self::SONGS[self.song].into()),
            artist: Some("Test Tone".into()),
            duration_ms: SONG_MS,
            position_ms: self.position_ms,
        }
    }

    /// 10 ms of sound, as 16 bit little endian.
    fn sound(&mut self) -> Vec<u8> {
        if !self.playing {
            return vec![0; 960];
        }
        self.position_ms += TICK_MS;
        let step = TAU * (220.0 + 55.0 * self.song as f32) / 48_000.0;
        let samples = (0..480).map(|_| {
            self.angle = (self.angle + step) % TAU;
            (self.angle.sin() * 8_000.0) as i16
        });
        samples.flat_map(i16::to_le_bytes).collect()
    }
}

struct Printer(Arc<Mutex<FakeApp>>);

impl Listener for Printer {
    fn on_state(&self, _: RoomState) {}

    fn on_notice(&self, notice: Notice) {
        println!("{notice:?}");
    }

    fn on_chat(&self, message: ChatMessage) {
        println!("{}: {}", message.from, message.text);
    }

    fn on_chat_removed(&self, until: u64) {
        println!("the chat up to {until} is gone");
    }

    fn open_song(&self, _: String) -> i32 {
        -1
    }

    fn ask_app(&self, action: PlayerAction) {
        println!("the app should {action:?}");
        self.0.lock().expect("no panic before").act(&action);
    }
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [server, bind, pin, songs @ ..] = args.as_slice() else {
        return Err("needs <server:port> <bind address> <pin> [song files]".into());
    };
    let (address, port) = server.split_once(':').ok_or("needs <server:port>")?;
    let port = port.parse()?;
    let folder = std::env::temp_dir().join("wifivc-example-host");
    let app = Arc::new(Mutex::new(FakeApp {
        song: 0,
        playing: true,
        position_ms: 0,
        angle: 0.0,
    }));
    let printer = Arc::new(Printer(app.clone()));
    let engine = Engine::new(folder.to_string_lossy().into(), printer)?;
    engine.connect(ServerProfile {
        host: address.into(),
        port,
        name: "Jacob".into(),
        password: "test-voice".into(),
        admin_password: Some("test-admin".into()),
        fingerprint: None,
    });
    let settings = HostSettings {
        name: "Jacob".into(),
        pin: pin.clone(),
        bind: bind.clone(),
        voice_address: if address == "127.0.0.1" {
            bind
        } else {
            address
        }
        .into(),
        voice_port: port,
        voice_password: "test-voice".into(),
        short_url: None,
        app_file: None,
        limits: HubLimits {
            max_upload_mb: 30,
            max_uploads_total_mb: 300,
            max_listeners: 4,
        },
        music: MusicSettings {
            bitrate: 96_000,
            duck: true,
            duck_percent: 25,
        },
        riders_control: true,
        chat_keep: ChatKeep::Always,
    };
    engine.start_host(settings).await?;
    let with_app = songs == ["fake-app"];
    engine.set_capture(with_app)?;
    let mut files = Vec::new();
    for song in songs.iter().filter(|_| !with_app) {
        let path = std::path::absolute(song)?;
        let name = path.file_name().ok_or("not a file")?;
        files.push(MusicFile {
            location: path.to_string_lossy().into(),
            file_name: name.to_string_lossy().into(),
            size: path.metadata()?.len(),
            modified: 0,
        });
    }
    println!("{:?}", engine.scan_music(files).await?);
    println!(
        "page for members: {}",
        engine.host_status().ok_or("no hub")?.url
    );
    println!("page for the host: {}", engine.host_page_url()?);
    engine.report(Some(82), Some(-48));
    // Playing silence for this phone keeps the voices flowing to browsers.
    let mut ticks = tokio::time::interval(std::time::Duration::from_millis(TICK_MS));
    loop {
        ticks.tick().await;
        engine.pull_speaker();
        if with_app {
            let mut app = app.lock().expect("no panic before");
            engine.push_capture(app.sound());
            engine.set_app(Some(app.player()));
        }
    }
}
