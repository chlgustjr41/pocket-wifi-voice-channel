# PROGRESS

Spec: `android/PRODUCTION.md`. App name: **WiFiVC**, package `dev.wifivc.app`. The spec still says "SlopeTalk".

## Status

| Part | State |
|---|---|
| Voice engine (Rust) | done, tested against uMurmur and the big Mumble server |
| DJ music engine (Rust) | done, tested |
| Hub server (Rust) | done, tested |
| Web page (TypeScript) | done, tested in Chromium. Edge and Firefox show it. Safari is open |
| Router scripts and router control (Rust, shell) | done, tested on a stand-in, not on the real router |
| Android app (Kotlin) | done, tested on the emulator, not on a real phone |
| Guides | done, the Korean needs a check by Jacob |
| Release build | builds and runs; the signature needs Jacob's keystore |
| Tests with the real phone, iPhones, earwear and router | open, needs Jacob |

## Decisions

- 2026-12-19: Android app only. An own iPhone app is for the future. iPhone riders talk in the existing Mumble app and use the web page for the channel view.
- 2026-12-19: Rust for the voice engine, music engine, hub, router control and test bot. Kotlin with Compose for the screens. TypeScript with React for the web page. This replaces Humla and the JVM hub of the spec.
- 2026-12-19: Jacob approved: Rust, Android SDK 36 and its command-line tools, Docker, and port 64738 in the Windows firewall.
- 2026-12-19: The landing page shows how to install and connect first. The voice password shows only after the PIN.
- The app is built with SDK 36, because SDK 37 is not installed.
- The release is for 64-bit ARM phones only. That keeps the download at about 13 MB.

## Hardware

| Item | Value |
|---|---|
| Host phone | Galaxy S24 Ultra |
| Router | GL-AR300M16-Ext: 650 MHz CPU, 128 MB RAM, 16 MB flash, 2.4 GHz only |
| Power | 10000 mAh battery |
| Riders | 3 to 4 iPhones |
| Router firmware version | not known yet |
| Earwear model | not known yet |

## Findings

1. **iPhone app.** The original "Mumble" app (App Store id 443472808) is still free, but its last update was 2017-09-13. Nobody has tested it on the riders' iOS versions. Its public source opens `mumble://name:password@address:port` links (`MUApplicationDelegate.m`).
   Newer apps from other developers, not tested: "Wumble" (id 6800497060, needs iOS 26.5) and "Mumble Voip - Team Speak Mumla" (id 6767414017, iOS 15 and up, in-app purchases).
2. **No App Store on the slope.** The router Wi-Fi has no internet. iPhone riders must install Mumble before the trip.
3. **uMurmur 0.2.20** (the package of OpenWrt 22.03) has three limits that the spec did not know:
   - It refuses a name until the old connection of that name times out (15 s). The engine closes connections cleanly and tries again.
   - It can crash when several connections die at the same moment. Our router service starts it again after 1 s.
   - Its own service has no restart and makes no certificate. We use our own service file.
4. **dnsmasq** differs between router versions. 2.86 needs `address=/*/`, others know `#`. The scripts write both.
5. **GL.iNet firmware 3.x** is based on OpenWrt 19.07. Its SSH server only has an RSA key. Sign-in to that version works.
6. **PC network.** The network profile is Public and a VPN adapter is active. Both can stop a phone from reaching a test server on the PC.
7. **Wi-Fi with the screen off.** Since Android 14 there is only the low-latency Wi-Fi lock, and it works only while the screen is on. The voice delay with the screen off must be measured on the S24 Ultra.
8. **Short UDP outages.** The first 30-minute test had one hole of 6.9 s. UDP had stopped for a moment, and the engine needed 8 s to notice. The cause of the outage is not known (emulator or Docker). Now the engine asks twice a second and changes to TCP after 8 missing answers in a row. That takes about 1.4 s. A weak link that only loses single packets stays on UDP.
9. **A stopped host.** Open browsers kept the old hub and its music alive. Now they are let go and find the new hub by themselves.

## Test results

All voices, songs and settings in these tests are generated test data.

### Automated tests

| Test | Result |
|---|---|
| Rust unit tests | 101 pass |
| Live voice tests (9) and room tests (9) against the test servers | pass |
| Live router tests on the stand-in (6) | pass |
| App tests (347) and Android lint | pass |
| Web page tests (65) | pass; page is 91.4 KB compressed |
| Contrast in both themes | 7:1 or better |

### Voice and music tests of the spec

| Test | Where | Result |
|---|---|---|
| A-1 tone arrives | engine to engine | first sound after 50 to 70 ms. Not measured through the phone's speaker path |
| A-2 phone talks | emulator | 201 packets in 4 s, none lost, screen on and off |
| A-3 60 s sweep | engine | 60 s, no gap, level steady |
| A-4 ducking | engine | music at 25% after 200 ms, back after 1 s |
| A-5 end marker | engine | 14 ms |
| A-6 low server limit | engine | quality goes down to 28.4 kbit/s, no gap |
| A-7 server restart | engine and emulator | all back after 0.14 s (engine), 3.2 s (app), 2.7 s with a Wi-Fi break |
| A-8, A-9 marker and chat | engine | pass |
| A-10 30 minutes, voice, music, 2 web listeners | emulator, release build, screen off | pass, run on the final version: no hole, 0 of 117,774 packets lost at a rider and 8 of 115,966 at the host, memory 50 MB and flat, 24% of one core |
| A-11 capture | emulator | melody complete, no holes. Voices and spoken notes of the app are not in it |
| A-12 weak link | hub on the PC | see below |
| UDP dies while somebody talks | engine, both servers | at most 1.5 s missing, then voice goes on over TCP |
| Voice server loses packets | engine, 40 s of talk each | 10% lost: 0.1 s silent in total. 25%: 0.4 s. 40%: 2.5 s, longest hole 0.2 s |

A-12, a web listener with music (the stream needs about 510 kbit/s):

| Link | Longest stall | Behind |
|---|---|---|
| 1000 kbit/s | 0.05 s | 0 s |
| 450 kbit/s | 0.05 s | up to 3.8 s |
| 300 kbit/s | 0.09 s | up to 4.7 s, then it jumps to the newest sound |
| 1000 kbit/s with a break of 3 s | 3.0 s (the break) | 0 s after the break |

More checks on the emulator with the release build:

| Check | Result |
|---|---|
| Wi-Fi off for 10 s with mobile data on | the app waits for the Wi-Fi. It never uses mobile data |
| Hold to talk, touch to talk | pass, packets counted |
| Just talk | a quiet room sends nothing (emulator). Speech opens the mic and the first word is whole (engine) |
| Buttons in the notification | pause, play, next song, mic off and on work |
| Download of the app from the page | needs the PIN; the file is the same as the installed one |
| Host stops and starts while a browser listens | the sound comes back by itself |

### Router

The **router stand-in** is OpenWrt 22.03.7 in Docker (`tools/test-router`). It has no real Wi-Fi radio.

| Router test | Result on the stand-in |
|---|---|
| R-1 changed key | stops before the password is sent |
| R-2 change Wi-Fi name | new settings arrive; bad values refused; confirm only after the router uses them |
| R-3 not confirmed | old settings back after 90.1 s, also after a power cut |
| R-4 voice server crash | back after 1.2 s; a broken config is not used |
| R-7, R-8, R-9 | parts that need no phone: join prompt and its modes, first setup run twice: pass |
| R-5, R-6, R-10 | need real phones |

### Targets of section 11

| Target | Measured | Where |
|---|---|---|
| Voice delay under 250 ms | 50 to 70 ms without the phone's sound path | PC |
| Talking again within 5 s | 0.4 s after a Wi-Fi break, 3.2 s after a server restart | emulator |
| Cold start under 2 s | 1.4 s | emulator, release build |
| Host load under 35% of a big core | open | needs the phone |
| Battery | open | needs the phone |

## Definition of done (section 15)

A box is checked when the whole line is proven. "Engine" means the live tests of `engine/crates/core` and `engine/crates/testbot`.

**Voice**
- [x] Connects to uMurmur and to the big Mumble server; remembers the certificate. Engine: `voice_arrives_complete_over_udp_and_tcp`, `a_changed_certificate_is_refused`.
- [ ] Three talk modes; talk key and earwear button. The modes and the key work (emulator, engine). Open: the button of the real earwear (M-3).
- [ ] Three audio modes with the real earwear. Open: M-3.
- [ ] All traffic stays on Wi-Fi with mobile data on. Works on the emulator. Open: the real phone (M-8).
- [ ] Voice survives screen off and 30 minutes. A-10 passes on the emulator. Open: the real phone (M-2).
- [x] Auto reconnect within 5 s. A-7; 0.4 s after a Wi-Fi break on the emulator.

**Music**
- [x] The DJ plays local files; a plain Mumble client hears it. A-3, A-10. The client is our test bot, which speaks the plain Mumble protocol.
- [x] Queue, shuffle, repeat, seek, volume, notification controls. `queue.rs` and `player.rs` tests; notification on the emulator.
- [x] Ducking meets A-4.
- [x] Capture from another app, without the app's own sound. A-11 on the emulator. Real music apps: M-11.
- [x] Votes, requests and uploads with the limits of section 10. Hub: `uploads_are_checked_and_can_be_queued`, `one_device_is_one_person_with_one_vote`, `many_uploads_share_one_limit`.
- [x] Per-rider music off and music volume. `a rider with a DJ switches music for their own ears`, `volume_and_mute_change_only_the_speaker`.

**Hub and web page**
- [x] The hub starts with host mode; riders find it without typing. Engine: `phones_talk_and_know_each_other`.
- [x] Members with live talking, chat both ways, music control, upload, listen with two volumes. Web tests; tried in a real browser.
- [ ] Offline in Chrome, Safari, Firefox and Edge from a plain address. The built-in Chromium browser, Edge and Firefox open the page. Sound was tried in Chromium only. Open: Safari (R-6).
- [x] Roles and PIN on every route. Hub: `every_route_checks_the_role`, `pins_names_and_bad_input`.
- [x] Web listeners are visible to everyone. Hub: `listening_is_limited_and_announced`.

**Glove UI**
- [ ] Every ride control meets section 9.1. Size tests pass (`RideScreenTest`, `ControlsTest`). Open: real gloves (M-4).
- [ ] Pocket lock, over the lock screen, Snow and Night. Works on the emulator. Open: M-4, M-5.
- [ ] Sound and vibration on every ride action. Built in. The emulator cannot vibrate. Open: M-3, M-4.

**Range warning**
- [ ] Own signal states with tone, speech and vibration. The states are tested (`signal.rs`). Open: a real walk (M-8).
- [x] Left, back and may-be-out-of-range notes; no false note on a planned leave. Engine: `leaving_vanishing_and_being_removed`, `leaving_on_purpose_is_quiet`.

**Languages**
- [ ] English and Korean everywhere. Complete (`bothLanguagesHaveTheSameNames`, `i18n.test.ts`). Open: Jacob's check of the Korean (M-9).

**Join prompt and router**
- [ ] The sign-in prompt opens on a new phone. Open: R-5, R-6.
- [ ] `http://slope.lan/` reaches the hub; a static page shows without a host. Works on the stand-in. Open: the real router.
- [ ] Three prompt modes. They work on the stand-in. Open: Jacob chooses the default.
- [ ] The prompt switches off with an uplink; the admin page keeps working. Works on the stand-in. Open: the real router.
- [ ] Wi-Fi name, password, channel and power with safe apply. R-3 on the stand-in. Open: the real router.
- [ ] Devices, voice server, backup, restore, reboot, full admin page. Work on the stand-in. Open: the real router.
- [ ] First-time setup of a factory-state router. R-9 on the stand-in. Open: the real router.
- [ ] "Get the Android app" from the hub. The download is correct. Open: installing on a second phone (R-10).

**Quality**
- [ ] All tests pass. The automated ones and the A-tests do, except the delay through a real phone (A-1). Open: the M-tests and R-tests.
- [ ] Targets of section 11. Open: load, battery and delay on the real phone.
- [x] Security review done; no high finding open. `docs/SECURITY.md`.
- [x] No mock data, no fake parts, no TODO, no dead code in the release build. Parts named `Fake…` are only in tests.
- [x] GPL v3 license in place (`LICENSE`). Humla is not used, so there are no patches.
- [ ] Signed release APK, user guide (en, ko), host guide. The guides are done. Open: Jacob's keystore.
- [ ] `PROGRESS.md` is final; temporary files removed with Jacob's OK. Open until the tests above are done.

## Build and release

- Build the app: `cd android`, then `./gradlew assembleDebug`. It needs Rust, Node, the Android SDK 36 and the NDK. In a new PowerShell window first set Java: `$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'`.
- Release: Jacob makes a keystore and the file `android/keystore.properties` with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Then `./gradlew assembleRelease`. Both files stay out of Git.
- Try a release on the emulator: `./gradlew assembleRelease -Pabis=x86_64`.

## Tests for Jacob

Write "ok" or what went wrong in the last column.

### At home, without the router

Prepare:
1. PC: start Docker, then `docker compose -f tools/test-server/compose.yaml up -d`. Turn the VPN of the PC off.
2. Phone: switch on USB debugging and connect the cable. PC, in PowerShell: `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r android\app\build\outputs\apk\debug\app-debug.apk`.
3. Phone: use the same Wi-Fi as the PC.

In the app choose the server **Home test** and type the address of the PC.

| Test | Do this | It is right when | Result |
|---|---|---|---|
| M-1 Talk both ways | Touch **Join** on the phone and in a second app (emulator or desktop Mumble). Talk on one, then on the other. | Both hear each other clearly. The name of the talker lights up. | |
| M-2 Pocket | Join, turn the screen off, put the phone in a pocket for 10 minutes. Let the other side talk every minute. Answer with the talk key. | Every sentence is heard, in both directions. Say if the voice comes later than with the screen on. | |
| M-3 Earwear | **Menu**, **Sound**: try **Earwear**, **Phone mic, good sound** and **Automatic**. In each one talk, listen, play music, use the talk key and the button of the earwear. | Each does what its text says. You hear the alert sounds. | |
| M-6 Music | **Menu**, **Host**, **Become the host**, **Add a folder**. Play, pause, next, change the order. Let somebody talk during a song. | The music gets quieter while somebody talks and then comes back. No gaps. | |
| M-7 Web page | Open the page on the PC and on a second phone. Type the PIN. Chat, add a song, upload a song, touch **Listen**. | Both see the riders and who is talking. Chat arrives in the app and on the page. | |
| M-9 Korean | Change the language to Korean. Read every screen of the app, the web page and `docs/USER_GUIDE.ko.md`. | Every text sounds natural. Write down each one that does not. | |
| M-10 Plain Mumble | Join with Mumble on a PC, and with Mumble on an iPhone. | It hears voices and music, and sees the link to the page in the chat. It can mute the DJ. | |
| M-11 Another music app | **Menu**, **Music**, **Play another app**. Play a song in that app. | The others hear the song. They do not hear their own voices again. | |
| M-12 Battery | Charge to 100%. 1 hour as host with music, then 1 hour as rider. Screen off. | Host: less than 15% in the hour. Rider: less than 8%. | |

### Outside, with the router

| Test | Do this | It is right when | Result |
|---|---|---|---|
| M-13 Full run | Set up the router with `docs/HOST_GUIDE.md`, step by step. Then ride with everybody for 30 minutes. | Everybody can talk and hears the music. Nothing in the guide is wrong or missing. | |
| M-4 Gloves | With ski gloves, also with a wet screen: talk, **Silence**, **Hear again**, **Lock**, unlock, next song, volume. | Every button works at the first try. Snow on the screen presses nothing while it is locked. | |
| M-5 Bright light | Use the Snow theme in the sun. | You can read names and buttons without shade. | |
| M-8 Range | Walk away until the connection is lost. Come back. | The app warns before the loss, and joins again by itself within 5 seconds when the Wi-Fi is back. | |
| R-5 Join prompt, Android | Join the Wi-Fi with a phone that never saw it. | "Sign in" appears. One tap shows the group's page. | |
| R-6 Join prompt, iPhone | The same with an iPhone, with **Show once** and with **Show at every join**. | The page opens by itself. After **Continue** Mumble connects. Write down if mobile data still works. | |
| R-10 App from the page | On another Android phone open `slope.lan`, type the PIN, touch **Download the Android app**. | The app downloads, installs and joins. | |

R-1 to R-4 and R-7 to R-9 run again on the real router when it is here. Before the first change the app saves the old settings.

## Needs Jacob

1. A friend with an iPhone: does the old Mumble app start, and does "Connect in Mumble" work? Which iOS version?
2. Router firmware version (shown at `http://192.168.8.1`), and the router for the R-tests.
3. Earwear model.
4. The S24 Ultra for the M-tests.
5. Keystore for the release build. Jacob makes it himself.
6. Check of the Korean texts.
7. Default of the join prompt: at every join, once, or off. The first setup now uses "once".
8. May a fixed uMurmur build be installed if the crash shows on the real router?
9. Wording of the license note next to the app download. Now: "Free software under GPL v3. Ask the host for the source code."
10. May the setup install the small router packages `uhttpd`, `px5g-mbedtls` and `iwinfo` if they are missing?
