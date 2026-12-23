//! Runs against the router stand-in, which is TEST DATA. Start it fresh with:
//!   docker compose -f tools/test-router/compose.yaml up -d --build --force-recreate
//! Then: cargo test -p wifivc-router --test stand_in -- --ignored --test-threads=1

use std::process::Command;
use std::sync::Arc;
use std::time::{Duration, Instant};

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::runtime::Handle;
use tokio::time::{sleep, timeout};
use wifivc_router::*;

const ROUTER: &str = "wifivc-router-router-1";
const PHONE: &str = "wifivc-router-phone-1";
const HUB: &str = "http://172.30.64.50:8080";

/// Runs a command inside a container and returns what it prints.
fn inside(container: &str, command: &str) -> String {
    let output = Command::new("docker")
        .args(["exec", container, "sh", "-c", command])
        .output()
        .expect("docker");
    String::from_utf8_lossy(&output.stdout).trim().to_owned()
}

async fn connect(password: &str, known_key: Option<String>) -> Result<Arc<Router>, RouterError> {
    Router::connect(
        Handle::current(),
        ("127.0.0.1".into(), 2222),
        password.into(),
        known_key,
    )
    .await
}

/// Also waits for a router that is just starting.
async fn open() -> Arc<Router> {
    let start = Instant::now();
    loop {
        match connect("test-router", None).await {
            Ok(router) => return router,
            Err(e) if start.elapsed() > Duration::from_secs(40) => panic!("{e}"),
            Err(_) => sleep(Duration::from_millis(500)).await,
        }
    }
}

async fn until(what: &str, limit_s: u64, mut check: impl AsyncFnMut() -> bool) {
    let start = Instant::now();
    while !check().await {
        assert!(start.elapsed() < Duration::from_secs(limit_s), "{what}");
        sleep(Duration::from_millis(250)).await;
    }
    println!("{what}: {} ms", start.elapsed().as_millis());
}

fn voice() -> VoiceSettings {
    VoiceSettings {
        password: "test-voice".into(),
        admin_password: "test-admin".into(),
        max_users: 12,
        max_bandwidth: 128_000,
        channels: vec!["Slope".into(), "Lift".into()],
    }
}

fn prompt(mode: PromptMode) -> PromptSettings {
    PromptSettings {
        mode,
        note: "Meet at the <top> lift".into(),
    }
}

fn wifi(password: &str) -> WifiSettings {
    WifiSettings {
        ssid: "WiFiVC 슬로프 'A' $(id)".into(),
        password: password.into(),
        hidden: true,
        channel: Some(11),
        power_dbm: Some(17),
        slow_rates: true,
    }
}

/// The router after the first setup.
async fn ready() -> Arc<Router> {
    let router = open().await;
    let status = router.status().await.unwrap();
    if !(status.has_files && status.has_voice && status.has_prompt) {
        set_up(&router).await;
    }
    router
}

async fn set_up(router: &Router) {
    let settings = prompt(PromptMode::Once);
    for (name, step) in [
        ("files", SetupStep::Files),
        ("packages", SetupStep::Packages),
        ("voice", SetupStep::Voice { settings: voice() }),
        ("prompt", SetupStep::Prompt { settings }),
    ] {
        let start = Instant::now();
        router.set_up(step).await.unwrap();
        println!("setup {name}: {} ms", start.elapsed().as_millis());
    }
}

fn everything_we_changed() -> String {
    inside(
        ROUTER,
        "cat /usr/bin/wifivc /etc/init.d/wifivc /etc/umurmur.conf /etc/umurmur/cert.crt /etc/sysupgrade.conf \
         /etc/config/firewall /etc/config/wifivc /etc/config/wireless; ls /etc/rc.d; opkg list-installed",
    )
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn setup_can_run_twice() {
    let router = open().await;
    set_up(&router).await;
    let status = router.status().await.unwrap();
    println!("{status:?}");
    assert!(status.has_files && status.has_voice && status.voice_runs && status.has_prompt);
    assert!(status.memory_total_kb > 0 && status.uptime_s > 0);

    let first = everything_we_changed();
    set_up(&router).await;
    assert_eq!(first, everything_we_changed());
    assert!(router.status().await.unwrap().voice_runs);
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn a_changed_key_stops_us_before_the_password() {
    let key = open().await.key();
    assert!(key.starts_with("SHA256:"));
    assert!(connect("test-router", Some(key.clone())).await.is_ok());
    let wrong = connect("not the password", Some(key.clone())).await;
    assert_eq!(wrong.err(), Some(RouterError::WrongPassword));

    inside(
        ROUTER,
        "cd /etc/dropbear && for k in dropbear_*_host_key; do t=${k#dropbear_}; \
         dropbearkey -t ${t%_host_key} -f new_$k && mv new_$k $k; done; /etc/init.d/dropbear restart",
    );
    // Even a wrong password is not judged: the router never got one.
    until("the new key is refused", 20, async || {
        matches!(connect("not the password", Some(key.clone())).await, Err(RouterError::KeyChanged { seen }) if seen != key)
    })
    .await;

    let nobody = Router::connect(
        Handle::current(),
        ("127.0.0.1".into(), 9),
        "test-router".into(),
        None,
    );
    assert_eq!(nobody.await.err(), Some(RouterError::Unreachable));
}

async fn browser(page: &WebPage) -> std::io::Result<TcpStream> {
    let address = page.url.trim_start_matches("http://").trim_end_matches('/');
    TcpStream::connect(address).await
}

/// What a browser with this cookie gets.
async fn load(page: &WebPage, cookie: &str) -> std::io::Result<String> {
    let mut browser = browser(page).await?;
    let request = format!("GET / HTTP/1.0\r\nHost: 127.0.0.1\r\nCookie: {cookie}\r\n\r\n");
    browser.write_all(request.as_bytes()).await?;
    let mut answer = String::new();
    browser.read_to_string(&mut answer).await?;
    Ok(answer)
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn the_web_page_opens_for_this_app_only() {
    let router = open().await;
    let old = router.open_web_page().await.unwrap();
    let answer = load(&old, &old.cookie).await.unwrap();
    assert!(answer.starts_with("HTTP/1.0 200") && answer.contains("<html"));

    // Another app on the phone does not know the cookie.
    for wrong in ["", "wifivc=", "wifivc=00000000000000000000000000000000"] {
        assert_eq!(load(&old, wrong).await.unwrap_or_default(), "", "{wrong}");
    }
    let new = router.open_web_page().await.unwrap();
    assert_ne!(old.cookie, new.cookie);
    until("the last visit is over", 5, async || {
        load(&old, &old.cookie).await.is_err()
    })
    .await;
    router.close_web_page();
    until("a closed page is gone", 5, async || {
        load(&new, &new.cookie).await.is_err()
    })
    .await;

    let last = router.open_web_page().await.unwrap();
    let mut waiting = browser(&last).await.unwrap();
    drop(router);
    let ends = timeout(Duration::from_secs(5), waiting.read(&mut [0; 1])).await;
    assert!(matches!(ends, Ok(Ok(0) | Err(_))), "nothing stays open");
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn wifi_settings_arrive_and_stay_only_when_confirmed() {
    let router = ready().await;
    let factory = inside(ROUTER, "cat /etc/config/wireless");

    // Confirmed in time: they stay.
    let new = wifi("a new # \"key\" \\ 'x'");
    assert_eq!(router.set_wifi(new.clone()).await.unwrap(), 90);
    assert!(router.status().await.unwrap().wifi_undo_s > 80);
    assert!(
        router.keep_wifi().await.is_err(),
        "the new Wi-Fi is not in use yet"
    );
    until("confirmed", 20, async || {
        router.keep_wifi().await == Ok(true)
    })
    .await;
    assert_eq!(router.status().await.unwrap().wifi_undo_s, 0);
    assert!(router.wifi().await.unwrap() == new);
    assert_ne!(inside(ROUTER, "cat /etc/config/wireless"), factory);
    // Nothing in the name has run as a command, and the guest network is the same.
    let config = inside(ROUTER, "uci show wireless");
    assert!(
        config.contains("$(id)") && config.contains("guest2g.ssid='Test Guest'"),
        "{config}"
    );
    assert_eq!(router.keep_wifi().await, Ok(false));

    let confirmed = inside(ROUTER, "cat /etc/config/wireless");

    // The power goes off before anybody confirms.
    router.set_wifi(wifi("power cut key")).await.unwrap();
    drop(router);
    assert!(
        Command::new("docker")
            .args(["restart", "-t", "1", ROUTER])
            .output()
            .unwrap()
            .status
            .success()
    );
    until("old settings after a power cut", 30, async || {
        inside(ROUTER, "cat /etc/config/wireless") == confirmed
    })
    .await;

    // The app cannot come back. Two changes in a row still lead to the confirmed one.
    let router = open().await;
    router.set_wifi(wifi("first lost key")).await.unwrap();
    router.set_wifi(wifi("second lost key")).await.unwrap();
    drop(router);
    assert!(inside(ROUTER, "cat /etc/config/wireless").contains("second lost key"));
    until("old settings without the app", 120, async || {
        inside(ROUTER, "cat /etc/config/wireless") == confirmed
    })
    .await;
    assert_eq!(open().await.keep_wifi().await, Ok(false));
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn a_broken_voice_config_changes_nothing() {
    let router = ready().await;
    let settings = VoiceSettings {
        password: "with space & $HOME `id`".into(),
        max_users: 8,
        channels: vec!["Top $(id)".into(), "리프트".into(), "Lodge".into()],
        ..voice()
    };
    // The host adds and removes channels. The voice server takes each list.
    let many = (1..=8).map(|n| format!("채널 {n}")).collect();
    for channels in [many, vec!["Slope".into()], settings.channels.clone()] {
        let next = VoiceSettings {
            channels,
            ..settings.clone()
        };
        router.set_voice(next.clone()).await.unwrap();
        assert!(router.voice().await.unwrap() == next);
        assert!(router.status().await.unwrap().voice_runs);
    }
    let good = inside(ROUTER, "cat /etc/umurmur.conf");

    // A value that the server refuses, sent without the checks of the app.
    let answer = inside(
        ROUTER,
        "printf 'password=a\"b\\nadmin_password=test-admin\\nmax_users=8\\nmax_bandwidth=128000\\nchannels=Slope\\n' | wifivc voice_set",
    );
    assert!(answer.starts_with("error="), "{answer}");
    assert_eq!(inside(ROUTER, "cat /etc/umurmur.conf"), good);
    assert!(router.status().await.unwrap().voice_runs);

    // The server comes back by itself after a crash.
    inside(ROUTER, "killall -9 umurmurd");
    until("the voice server after a crash", 10, async || {
        router.status().await.unwrap().voice_runs
    })
    .await;

    router.restart_voice().await.unwrap();
    router.set_voice(voice()).await.unwrap();

    let backup = router.backup().await.unwrap();
    assert!(backup.len() > 1000);
    assert!(router.restore(b"no backup".to_vec()).await.is_err());
}

/// What the phone gets: "status redirect body".
fn get(url: &str) -> String {
    inside(
        PHONE,
        &format!("curl -s -m 8 -w '\\n%{{http_code}} %{{redirect_url}}' {url}"),
    )
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "needs the router stand-in"]
async fn the_join_prompt_leads_to_the_hub() {
    const APPLE: &str = "http://captive.apple.com/hotspot-detect.html";
    const GOOGLE: &str = "http://connectivitycheck.gstatic.com/generate_204";
    const STATE: &str = "http://captive.apple.com/wifivc-host";
    const OFF: &str = "<body class=\"off\">";
    const IPHONE_WINDOW: &str = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148";
    let router = ready().await;
    router.set_hub(None, false).await.unwrap();
    router.set_prompt(prompt(PromptMode::Once)).await.unwrap();
    inside(ROUTER, "ifup wan");
    until("no prompt with internet", 20, async || {
        let status = router.status().await.unwrap();
        status.uplink.is_some() && !status.prompt_active
    })
    .await;
    inside(ROUTER, "ifdown wan");
    until("the prompt without internet", 20, async || {
        router.status().await.unwrap().prompt_active
    })
    .await;
    until("names lead to us", 10, async || {
        inside(PHONE, "dig +short +time=1 +tries=1 captive.apple.com") == "192.0.2.1"
    })
    .await;

    // A router from an older version of the app, with the old address.
    inside(
        ROUTER,
        "uci set firewall.wifivc.src_dip=10.64.64.64; uci -q delete firewall.wifivc_no; uci commit firewall; \
         /etc/init.d/firewall reload; echo '# old' >>/usr/bin/wifivc",
    );
    drop(open().await);
    let secure = "curl -s -m 8 -o /dev/null -w '%{time_total}' https://slope.lan/";
    assert!(
        inside(PHONE, secure).parse::<f32>().unwrap() < 2.0,
        "refused at once"
    );

    // Nobody is the host. The page still says how to set up the voice app.
    let page = get(APPLE);
    assert!(page.ends_with("200") && page.contains(OFF), "{page}");
    assert!(page.contains("Meet at the &lt;top&gt; lift"), "{page}");
    assert!(page.contains("data-copy=\"172.30.64.2\""), "{page}");
    assert!(page.contains("<b>mobile data</b> off"), "{page}");
    assert!(page.contains("Ask the host"), "{page}");
    assert!(get(&format!("-H 'Accept-Language: ko-KR' {APPLE}")).contains("음성 앱 설정"));
    assert!(get("http://slope.lan/").contains(OFF));
    assert!(get(STATE).starts_with("off"));

    // The host starts. The window keeps the page, a real browser gets the dashboard.
    let hub = || Some(format!("{HUB}/"));
    // Whatever answers there cannot make the router show the password.
    inside(PHONE, "echo open >/hub/api/hub");
    inside(PHONE, "busybox-extras httpd -p 8080 -h /hub");
    router.set_hub(hub(), false).await.unwrap();
    assert_eq!(router.status().await.unwrap().hub_url.as_deref(), Some(HUB));
    let dashboard = format!("302 {HUB}/");
    let in_window = |url: &str| get(&format!("-A '{IPHONE_WINDOW}' {url}"));
    assert!(get(STATE).starts_with("on"));
    let page = in_window(APPLE);
    assert!(page.contains("<body class=\"on\">"), "{page}");
    assert!(
        page.contains(
            "data-copy='http://slope.lan' data-next='http://slope.lan/release?copied'>Copy"
        ),
        "{page}"
    );
    // A sign-in window cannot open the browser, so it gets no link that does nothing.
    assert!(!page.contains("Open the dashboard</a>"), "{page}");
    assert!(get(APPLE).contains("href='http://slope.lan/'>Open the dashboard</a>"));
    assert!(get("http://www.naver.com/some/page?x=1").contains("<body class=\"on\">"));
    assert!(in_window("http://slope.lan/").contains("<body class=\"on\">"));
    assert!(get("http://slope.lan/").ends_with(&dashboard));
    // The admin page is still where it was.
    assert!(!get("http://172.30.64.2/").contains("WiFiVC"));

    // The password shows only when the host asks for no PIN.
    let password = "data-copy=\"test-voice\"";
    assert!(!page.contains("test-voice"), "{page}");
    router.set_hub(hub(), true).await.unwrap();
    until("the page with the password", 10, async || {
        in_window(APPLE).contains(password)
    })
    .await;
    // The host asks for a PIN again, and the app cannot tell the router.
    inside(PHONE, "echo on >/hub/api/hub");
    until("the password is gone", 10, async || {
        let page = in_window(APPLE);
        page.contains("<body class=\"on\">") && !page.contains("test-voice")
    })
    .await;

    // The button lets this phone go, in this mode only.
    let page = in_window("'http://slope.lan/release?copied'");
    assert!(page.contains("You are on the Wi-Fi"), "{page}");
    assert!(page.contains("data-copy='http://slope.lan'>Copy"), "{page}");
    assert!(get("http://slope.lan/release").ends_with(&dashboard));
    assert!(get(APPLE).contains("Success"));
    assert!(get(GOOGLE).ends_with("204"));

    router
        .set_prompt(prompt(PromptMode::EveryJoin))
        .await
        .unwrap();
    let page = in_window("http://slope.lan/release");
    assert!(!page.contains("You are on the Wi-Fi"), "{page}");
    assert!(!get(APPLE).contains("Success"));

    // The host leaves without a goodbye.
    inside(PHONE, "killall busybox-extras");
    until("the page without a host", 15, async || {
        get(APPLE).contains(OFF)
    })
    .await;

    router.set_prompt(prompt(PromptMode::Off)).await.unwrap();
    until("the prompt is off", 10, async || {
        inside(PHONE, "dig +short +time=1 +tries=1 captive.apple.com").is_empty()
    })
    .await;
    assert!(get("http://slope.lan/").contains(OFF));
    inside(ROUTER, "ifup wan");
}
