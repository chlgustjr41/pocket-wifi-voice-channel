//! A host phone without a screen, for work on the web page and for tests:
//!   cargo run -p wifivc-core --example host -- <server:port> <bind address> <pin> [song files]
//! It uses the passwords of `tools/test-server`.

use std::sync::Arc;

use wifivc::*;
use wifivc_common::model::ChatMessage;

struct Printer;

impl Listener for Printer {
    fn on_state(&self, _: RoomState) {}

    fn on_notice(&self, notice: Notice) {
        println!("{notice:?}");
    }

    fn on_chat(&self, message: ChatMessage) {
        println!("{}: {}", message.from, message.text);
    }

    fn open_song(&self, _: String) -> i32 {
        -1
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
    let engine = Engine::new(folder.to_string_lossy().into(), Arc::new(Printer))?;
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
    };
    engine.start_host(settings).await?;
    let mut files = Vec::new();
    for song in songs {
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
    let mut ticks = tokio::time::interval(std::time::Duration::from_millis(10));
    loop {
        ticks.tick().await;
        engine.pull_speaker();
    }
}
