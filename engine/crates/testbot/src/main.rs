//! Command line for the test bot.
//!
//! testbot <host:port> <name> <password> <action>
//!   tone <seconds>            send a 1 kHz tone
//!   record <seconds> <file>   save what is heard as a WAV file
//!   watch <seconds>           print events only

use std::time::Duration;

use tokio::time::sleep;
use wifivc_testbot::{Bot, BotOptions};

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    tracing_subscriber::fmt().init();
    let args: Vec<String> = std::env::args().skip(1).collect();
    let args: Vec<&str> = args.iter().map(String::as_str).collect();
    let [address, name, password, action, seconds, rest @ ..] = args.as_slice() else {
        return Err(
            "usage: testbot <host:port> <name> <password> tone|record|watch <seconds> [file]"
                .into(),
        );
    };
    let (host, port) = address.rsplit_once(':').ok_or("the address needs a port")?;
    let length = Duration::from_secs_f32(seconds.parse()?);

    let bot = Bot::join(BotOptions {
        host: host.into(),
        port: port.parse()?,
        name: (*name).into(),
        password: (*password).into(),
        admin_password: None,
        force_tcp: false,
        verbose: true,
    })
    .await?;
    println!("joined, server certificate {}", bot.client.fingerprint());
    bot.wait_for_udp(Duration::from_secs(2)).await;

    match *action {
        "tone" => bot.say_tone(1000.0, length, 32_000).await,
        "record" => {
            let file = rest.first().ok_or("record needs a file name")?;
            let recording = bot.record(length).await;
            let (sound, gap) = recording.sound_and_gap();
            println!("heard {sound:?} of sound, longest gap {gap:?}");
            recording.save(file.as_ref())?;
        }
        "watch" => sleep(length).await,
        other => return Err(format!("unknown action {other}").into()),
    }
    println!("{:?}", bot.client.stats());
    Ok(())
}
