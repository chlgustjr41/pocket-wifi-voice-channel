//! Voice tests against real servers. Start them first:
//!   docker compose -f tools/test-server/compose.yaml up -d
//! Then: cargo test -p wifivc-testbot --test live_voice -- --ignored --test-threads=1

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering::Relaxed};
use std::time::{Duration, Instant};

use futures_util::future::join_all;
use tokio::net::{TcpListener, TcpStream, UdpSocket};
use tokio::time::sleep;
use wifivc_mumble::{ConnectError, DisconnectReason, Event, RejectKind, TextTarget};
use wifivc_testbot::{Bot, BotOptions};

/// The router's version of uMurmur, and the official server.
const SERVERS: [(&str, u16); 2] = [("uMurmur 0.2.20", 64738), ("Mumble 1.5", 64740)];
const SECOND: Duration = Duration::from_secs(1);

async fn join(port: u16, name: &str) -> Bot {
    Bot::join(BotOptions::local(port, name))
        .await
        .expect("is the test server running?")
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn voice_arrives_complete_over_udp_and_tcp() {
    for (server, port) in SERVERS {
        for force_tcp in [false, true] {
            let way = format!("{server}, {}", if force_tcp { "TCP" } else { "UDP" });
            let mut options = BotOptions::local(port, "Talker");
            options.force_tcp = force_tcp;
            let talker = Bot::join(options).await.unwrap();
            let mut options = BotOptions::local(port, "Listener");
            options.force_tcp = force_tcp;
            let listener = Bot::join(options).await.unwrap();
            for bot in [&talker, &listener] {
                assert_eq!(bot.wait_for_udp(SECOND).await, !force_tcp, "{way}");
            }

            let (_, heard) = tokio::join!(
                talker.say_tone(1000.0, 3 * SECOND, 32_000),
                listener.record(4 * SECOND)
            );
            let (sound, gap) = heard.sound_and_gap();
            let first = heard.first_sound().unwrap_or_default();
            println!("{way}: first sound {first:?}, {sound:?} of sound, longest gap {gap:?}");
            assert!(
                first < Duration::from_millis(300),
                "{way}: first sound after {first:?}"
            );
            assert!(
                sound.abs_diff(3 * SECOND) < Duration::from_millis(100),
                "{way}: {sound:?}"
            );
            assert!(gap <= Duration::from_millis(40), "{way}: gap of {gap:?}");
            assert!(heard.tone(1000.0) > 0.25, "{way}: the tone is damaged");
        }
    }
}

/// Passes everything between one client and a server on, and can lose its UDP packets.
struct Relay {
    port: u16,
    is_weak: Arc<AtomicBool>,
    up_is_dead: Arc<AtomicBool>,
    down_is_dead: Arc<AtomicBool>,
}

impl Relay {
    async fn to(server: u16) -> Self {
        let (tcp, client) = same_port().await;
        let port = client.local_addr().unwrap().port();
        let onward = UdpSocket::bind("127.0.0.1:0").await.unwrap();
        onward.connect(("127.0.0.1", server)).await.unwrap();
        let relay = Self {
            port,
            is_weak: Arc::default(),
            up_is_dead: Arc::default(),
            down_is_dead: Arc::default(),
        };
        tokio::spawn(async move {
            let (mut from, _) = tcp.accept().await.unwrap();
            let mut to = TcpStream::connect(("127.0.0.1", server)).await.unwrap();
            let _ = tokio::io::copy_bidirectional(&mut from, &mut to).await;
        });
        let (up_is_dead, down_is_dead) = (relay.up_is_dead.clone(), relay.down_is_dead.clone());
        let is_weak = relay.is_weak.clone();
        tokio::spawn(async move {
            let (mut up, mut down) = ([0; 2048], [0; 2048]);
            let (mut ups, mut downs) = (0, 0);
            let mut peer = None;
            // A weak link loses every fourth packet.
            let passes = |count: &mut u32, is_dead: &AtomicBool| {
                *count += 1;
                !is_dead.load(Relaxed) && !(is_weak.load(Relaxed) && count.is_multiple_of(4))
            };
            loop {
                tokio::select! {
                    Ok((len, from)) = client.recv_from(&mut up) => {
                        peer = Some(from);
                        if passes(&mut ups, &up_is_dead) {
                            let _ = onward.send(&up[..len]).await;
                        }
                    }
                    Ok(len) = onward.recv(&mut down) => {
                        if let (Some(peer), true) = (peer, passes(&mut downs, &down_is_dead)) {
                            let _ = client.send_to(&down[..len], peer).await;
                        }
                    }
                    else => {}
                }
            }
        });
        relay
    }
}

/// Windows keeps blocks of high ports for itself, and not the same ones for TCP and UDP.
async fn same_port() -> (TcpListener, UdpSocket) {
    for port in 20_000..21_000 {
        let address = ("127.0.0.1", port);
        if let (Ok(tcp), Ok(udp)) = (
            TcpListener::bind(address).await,
            UdpSocket::bind(address).await,
        ) {
            return (tcp, udp);
        }
    }
    panic!("no port is free for both TCP and UDP");
}

/// One person talks for 5 s, and for half of that time UDP is dead on the way of `victim`.
/// Returns how much of the sound is missing.
async fn missing_when_udp_dies(
    talker: &Bot,
    listener: &Bot,
    victim: &Relay,
    (up, down): (bool, bool),
) -> Duration {
    for bot in [talker, listener] {
        assert!(bot.wait_for_udp(10 * SECOND).await, "UDP works");
    }
    let trouble = async {
        sleep(SECOND).await;
        victim.up_is_dead.store(up, Relaxed);
        victim.down_is_dead.store(down, Relaxed);
        sleep(SECOND * 5 / 2).await;
        victim.up_is_dead.store(false, Relaxed);
        victim.down_is_dead.store(false, Relaxed);
    };
    let (_, heard, ()) = tokio::join!(
        talker.say_tone(1000.0, 5 * SECOND, 32_000),
        listener.record(6 * SECOND),
        trouble
    );
    let (sound, gap) = heard.sound_and_gap();
    (5 * SECOND).saturating_sub(sound) + gap
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn voice_goes_on_when_udp_dies() {
    let all = SERVERS.map(async |(server, port)| {
        let (near_talker, near_listener) = (Relay::to(port).await, Relay::to(port).await);
        let talker = join(near_talker.port, "Talker").await;
        let listener = join(near_listener.port, "Listener").await;
        let mut worst = Duration::ZERO;
        for (who, victim) in [("talker", &near_talker), ("listener", &near_listener)] {
            for dead in [(true, true), (true, false), (false, true)] {
                let missing = missing_when_udp_dies(&talker, &listener, victim, dead).await;
                println!("{server}, {who}, dead (up, down) {dead:?}: {missing:?} missing");
                worst = worst.max(missing);
            }
        }
        worst
    });
    for worst in join_all(all).await {
        assert!(worst < 2 * SECOND, "{worst:?} missing");
    }
}

/// With many lost packets TCP is worse than UDP, because one lost packet holds up
/// all the others. So a weak link is not a dead one.
#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn a_weak_link_stays_on_udp() {
    let port = SERVERS[0].1;
    let (near_talker, near_listener) = (Relay::to(port).await, Relay::to(port).await);
    let talker = join(near_talker.port, "Talker").await;
    let listener = join(near_listener.port, "Listener").await;
    for bot in [&talker, &listener] {
        assert!(bot.wait_for_udp(SECOND).await);
    }
    near_talker.is_weak.store(true, Relaxed);
    near_listener.is_weak.store(true, Relaxed);
    let uses_tcp = |b: &Bot| (!b.client.stats().udp).then_some(());
    let (_, heard, talker_moved, listener_moved) = tokio::join!(
        talker.say_tone(1000.0, 15 * SECOND, 32_000),
        listener.record(16 * SECOND),
        talker.wait(15 * SECOND, uses_tcp),
        listener.wait(15 * SECOND, uses_tcp),
    );
    let (sound, gap) = heard.sound_and_gap();
    println!("weak link: {sound:?} of 15 s, longest gap {gap:?}");
    assert_eq!((talker_moved, listener_moved), (None, None));
    assert!(sound > 14 * SECOND && gap < SECOND / 5);
}

/// Three voices at once lose more than 128 packets in a second. Then the counters
/// of the encryption do not fit any more, and the two sides must agree again.
#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn a_listener_gets_udp_back_after_many_lost_packets() {
    let port = SERVERS[0].1;
    let relay = Relay::to(port).await;
    let listener = join(relay.port, "Listener").await;
    let talkers = join_all(["Mina", "Sora", "Haru"].map(|name| join(port, name))).await;
    for bot in talkers.iter().chain([&listener]) {
        assert!(bot.wait_for_udp(SECOND).await);
    }
    let trouble = async {
        sleep(SECOND).await;
        relay.down_is_dead.store(true, Relaxed);
        sleep(4 * SECOND).await;
        relay.down_is_dead.store(false, Relaxed);
        let start = Instant::now();
        assert!(
            listener
                .wait(SECOND, |b| (!b.client.stats().udp).then_some(()))
                .await
                .is_some()
        );
        assert!(listener.wait_for_udp(10 * SECOND).await, "UDP comes back");
        start.elapsed()
    };
    let voices = join_all(
        talkers
            .iter()
            .map(|t| t.say_tone(1000.0, 9 * SECOND, 32_000)),
    );
    let (_, heard, back) = tokio::join!(voices, listener.record(10 * SECOND), trouble);
    let (sound, gap) = heard.sound_and_gap();
    println!("UDP is back after {back:?}, {sound:?} of sound, longest gap {gap:?}");
    assert!(sound > 8 * SECOND && gap < 2 * SECOND);
    // A sudden end of several connections would crash this server.
    drop(talkers);
    let alone = |b: &Bot| b.client.with_model(|m| m.users.len() == 1).then_some(());
    assert!(listener.wait(3 * SECOND, alone).await.is_some());
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn login_errors_are_told_apart() {
    for (server, port) in SERVERS {
        let mut wrong = BotOptions::local(port, "Wrong");
        wrong.password = "not the password".into();
        match Bot::join(wrong).await.err() {
            Some(ConnectError::Rejected {
                kind: RejectKind::WrongPassword,
                ..
            }) => {}
            other => panic!("{server}: {other:?}"),
        }
    }
    // uMurmur refuses a second user with the same name.
    let _first = join(64738, "Same").await;
    match Bot::join(BotOptions::local(64738, "Same")).await.err() {
        Some(ConnectError::Rejected {
            kind: RejectKind::UsernameInUse,
            ..
        }) => {}
        other => panic!("{other:?}"),
    }
    let nobody = Instant::now();
    let error = Bot::join(BotOptions::local(1, "Nobody")).await.err();
    assert!(
        matches!(error, Some(ConnectError::Unreachable(_))),
        "{error:?}"
    );
    assert!(nobody.elapsed() < 6 * SECOND);
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn people_channels_and_text() {
    for (server, port) in SERVERS {
        let a = join(port, "Ann").await;
        let b = join(port, "Ben").await;
        let ben = a
            .wait_for_event(SECOND, |e| match e {
                Event::UserJoined(u) if u.name == "Ben" => Some(u.session),
                _ => None,
            })
            .await
            .unwrap_or_else(|| panic!("{server}: Ann does not see Ben"));
        let names: Vec<_> = b
            .client
            .model()
            .users
            .values()
            .map(|u| u.name.clone())
            .collect();
        assert!(
            names.contains(&"Ann".to_string()),
            "{server}: Ben sees {names:?}"
        );

        b.client.set_self_state(true, false);
        let muted = |e: &Event| {
            matches!(e, Event::UserChanged { after, .. } if after.session == ben && after.muted)
                .then_some(())
        };
        assert!(
            a.wait_for_event(SECOND, muted).await.is_some(),
            "{server}: mute not seen"
        );

        a.client.send_text(TextTarget::User(ben), "only for Ben");
        let channel = a.client.with_model(|m| m.me().unwrap().channel_id);
        a.client.send_text(TextTarget::Channel(channel), "for all");
        for (want, expect_private) in [("only for Ben", true), ("for all", false)] {
            let got = b
                .wait_for_event(SECOND, |e| match e {
                    Event::Text {
                        private,
                        html,
                        from,
                        ..
                    } if html == want => Some((*private, from.as_ref().map(|u| u.name.clone()))),
                    _ => None,
                })
                .await;
            assert_eq!(
                got,
                Some((expect_private, Some("Ann".into()))),
                "{server}: {want}"
            );
        }

        if port == 64738 {
            let lift = a
                .client
                .with_model(|m| m.channels.values().find(|c| c.name == "Lift").map(|c| c.id))
                .expect("the test server has a channel named Lift");
            b.client.join_channel(lift);
            let moved = |e: &Event| {
                matches!(e, Event::UserChanged { before, after } if before.channel_id != lift && after.channel_id == lift).then_some(())
            };
            assert!(
                a.wait_for_event(SECOND, moved).await.is_some(),
                "move not seen"
            );
        }

        drop(b);
        let left = |e: &Event| {
            matches!(e, Event::UserLeft { user, .. } if user.session == ben).then_some(())
        };
        assert!(
            a.wait_for_event(2 * SECOND, left).await.is_some(),
            "{server}: leave not seen"
        );
    }
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn only_an_admin_can_kick() {
    let rider = join(64738, "Rider").await;
    let guest = join(64738, "Guest").await;
    let target = rider.client.session();
    let kicked = |e: &Event| match e {
        Event::Disconnected(reason) => Some(reason.clone()),
        _ => None,
    };
    guest.client.kick(target, "no");
    assert_eq!(rider.wait_for_event(SECOND / 2, kicked).await, None);

    let mut options = BotOptions::local(64738, "Boss");
    options.admin_password = Some("test-admin".into());
    let boss = Bot::join(options).await.unwrap();
    boss.client.kick(target, "bye");
    let reason = rider.wait_for_event(SECOND, kicked).await;
    assert_eq!(reason, Some(DisconnectReason::Kicked("bye".into())));
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn a_changed_certificate_is_refused() {
    use wifivc_mumble::{Client, ConnectOptions, Handler, Identity, IncomingVoice};
    struct Quiet;
    impl Handler for Quiet {
        fn on_event(&self, _: Event) {}
        fn on_voice(&self, _: IncomingVoice) {}
    }
    let real = join(64738, "Trust").await.client.fingerprint().to_string();
    let connect = async |pinned: &str, name: &str| {
        let options = ConnectOptions {
            host: "127.0.0.1".into(),
            port: 64738,
            username: name.into(),
            password: "test-voice".into(),
            tokens: vec![],
            identity: Identity::generate().unwrap(),
            pinned_fingerprint: Some(pinned.into()),
            force_tcp: false,
        };
        Client::connect(options, std::sync::Arc::new(Quiet)).await
    };
    assert!(connect(&real, "Trusted").await.is_ok());
    match connect("00:11", "Fooled").await.err() {
        Some(ConnectError::CertificateChanged { seen }) => assert_eq!(seen, real),
        other => panic!("{other:?}"),
    }
}

/// uMurmur 0.2.20 crashes when it writes to a closed socket while it tells the
/// others that somebody has left. A host phone has two connections that end
/// together. So everybody lets the server close the socket after the goodbye.
#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the test servers"]
async fn the_server_survives_when_many_leave_at_once() {
    let witness = join(64738, "Witness").await;
    for round in 0..100 {
        let group = join_all(["Host", "DJ", "Mina", "Sora"].map(|n| join(64738, n)));
        drop(group.await);
        let alone = || witness.client.with_model(|m| m.users.len() == 1);
        let end = Instant::now() + 3 * SECOND;
        while !alone() {
            assert!(Instant::now() < end, "round {round}");
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
    }
}
