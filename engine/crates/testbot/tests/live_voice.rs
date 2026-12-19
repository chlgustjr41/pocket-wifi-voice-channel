//! Voice tests against real servers. Start them first:
//!   docker compose -f tools/test-server/compose.yaml up -d
//! Then: cargo test -p wifivc-testbot --test live_voice -- --ignored --test-threads=1

use std::time::{Duration, Instant};

use futures_util::future::join_all;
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
