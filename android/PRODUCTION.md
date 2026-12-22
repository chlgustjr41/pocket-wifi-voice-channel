# PRODUCTION.md — SlopeTalk (working name)

Voice and music app for a snowboard group on a pocket Wi-Fi hub with no internet.

- **Owner:** Jacob (talk to him in simple English)
- **Plan date:** 2026-12-18
- **Status of this plan:** nothing here is built or tested yet. Facts marked **[checked]** were read from source code on the plan date. Items marked **[verify]** are my expectation and must be confirmed by you before you depend on them.

---

## 0. Mission for the implementing agent

Build the complete product described in this file. **Keep working until every box in section 15 (Definition of done) is checked.** Do not stop at a demo, a partial feature, or "the main path works".

Work loop:

1. Read this whole file first.
2. Pick the next open task from section 14 (Milestones). Follow the order.
3. Plan the task, build it, test it, review it, fix it.
4. Update `PROGRESS.md` (section 1.6).
5. Go back to step 2.

You may stop and wait for Jacob only in these cases:

- A decision from section 3.2 is needed and has no answer yet.
- A step needs his hands: the real phone, the earwear, the router, an install prompt on the PC.
- A step cannot be undone and can go either way (delete data, change his PC settings, spend money).

When you wait, first finish all other work that does not depend on the answer.

---

## 1. Operating rules

These rules come from Jacob's standing preferences. Follow all of them.

### 1.1 Talking to Jacob

- Use simple English. Short sentences. No idioms.
- Ask one clear question at a time, with options and your recommendation.
- Report what you tested and what you did not test. Never say "done" for something you did not run.

### 1.2 Subagent-driven development

- Use subagents, with token cost in mind.
- The strongest model (Fable or Opus) plans, splits tasks, reviews code, and decides. It writes a detailed task brief with a goal statement for each subagent.
- A cheaper model (Sonnet) writes code, tests and docs from that brief.
- Every merged task gets a review by the stronger model: correctness, security, pattern consistency.

### 1.3 Code quality

- One consistent pattern per layer (section 5.3). Do not mix styles.
- Reuse code. Before you write a helper, search for an existing one.
- No dead code, no commented-out blocks, no TODO left in the final state.

### 1.4 Mock data

- If you use mock data or a fake part, say so clearly in code (name it `Fake…`), in `PROGRESS.md`, and in your report to Jacob. Explain which real feature the mock replaces.
- The final product has **no** mock data and no fake parts in the release build.

### 1.5 Secrets

- Do not read files that hold tokens, passwords or keys. Judge by name and context (`*.jks`, `*.keystore`, `keystore.properties`, `signing.gradle`, `.env`, `local.properties` values other than `sdk.dir`).
- If you truly need one, ask Jacob first and say why.
- Never write a secret into the repo, logs, or `PROGRESS.md`.

### 1.6 Files and Git

- Keep exactly one progress file: `PROGRESS.md` in the repo root. It lists done tasks, open tasks, test results, and open questions.
- Do not create extra Markdown files for notes or copy-paste. Text for Jacob to copy goes in the chat.
- At the end, list every temporary planning or review file and **ask Jacob before deleting** them.
- Commit locally after each finished task with a clear message. Push only when Jacob asks.
- Commit messages, PR text and any other text on GitHub must **not** say "Generated with Claude Code" or mention an LLM in any way.

### 1.7 Three quality levels

Jacob wants every app design shown in three levels: prototype, middle, full. For this product **all three levels are in scope** (section 2.3). Level 3 is the bar for "done".

---

## 2. Product

### 2.1 The situation

- A group rides a ski slope in Tahoe. There is no usable internet.
- Jacob carries a small travel router in his bag. It runs a Mumble voice server (uMurmur). Phones join its Wi-Fi.
- Riders wear Bluetooth winter earwear with a microphone.
- iPhone riders use the existing Mumble app for iOS. This must keep working.
- Android riders use the app you build. One Android rider is the **host**.
- Riders wear gloves. Fingers are cold. Screens are wet and in bright sun.

### 2.2 What you build

1. **Android app** (all Android riders): voice client for the Mumble server, with a glove-friendly UI, range warnings, Korean and English.
2. **Host mode** inside the same app (one phone): a DJ that plays music into the voice channel, and a small web server (the "hub").
3. **Hub web page** (any device on the same Wi-Fi, in a browser): looks and works like a small Discord. Members, who is talking, text chat, music control, and listen-only audio.
4. **Join prompt** on the router: when a phone joins the Wi-Fi, the phone shows its own "Sign in to Wi-Fi" prompt, and that prompt opens the hub web page. A short address (`http://slope.lan/`) also leads there.
5. **Router control** inside the host app: the host changes Wi-Fi settings, the voice server, and the join prompt from the app, and can reach the full router admin page. The host app is the one place to run the whole system.

### 2.3 The three levels (all required)

| Level | Name | Content |
|---|---|---|
| L1 | Prototype | Connect, talk, hear. DJ plays a folder of local files into the channel. |
| L2 | Middle | Glove UI complete. Playlist, queue, skip, volume, music gets quieter while someone talks. Hub page with members, chat, music control. Auto reconnect. |
| L3 | Full | Capture music from other apps. Per-rider music volume and music off. Votes and song upload. Listen in the browser. Range warnings. Korean and English. Join prompt and short address. Router control from the host app. App download from the hub. Host tools, security hardening, diagnostics, tests, docs, signed release APK. |

### 2.4 Out of scope

- Talking from a browser. Browsers give the microphone only to HTTPS pages, and the hub has no trusted certificate.
- An iPhone app.
- App store release. The APK is installed by file (sideload).
- Any cloud service, account system, or internet feature.
- Rider radar (GPS) and quick message buttons. Jacob did not choose these.
- Replacing the router firmware. Only config changes and the packages of section 17 are allowed.
- Router functions on the web page. Router control is in the host app only.

---

## 3. Decisions

### 3.1 Already decided by Jacob

| Topic | Decision |
|---|---|
| Voice protocol | Mumble, so iPhone riders keep the existing app |
| Voice code base | The Humla library (GPL v3), with a new UI on top |
| License | GPL v3 is accepted. Private use now. If the app is shared, the source must be shared too. |
| Hub web page features | Members and who is talking, text chat, music control, listen in the browser |
| App extras | Range warning, Korean and English UI |
| First test setup | Home Wi-Fi. Jacob's real Android phone plus an Android emulator on his Windows PC. The router comes later. |
| Music source | Local files on the host phone, plus capture from other apps |
| Install method | APK file, no store |
| Reaching the web page | It should open by itself when a device joins the Wi-Fi, through the phone's "Sign in to Wi-Fi" prompt |
| Router control | The host reaches the Wi-Fi settings and the whole system from the custom app |
| Hand-over | Jacob gives this file to a Claude Code agent, which builds everything |

### 3.2 Ask Jacob when you reach them

Give your recommendation each time. Defaults are listed so you can prepare.

| # | Question | Default to propose |
|---|---|---|
| D1 | App name and package id | "SlopeTalk", `dev.slopetalk.app` |
| D2 | Project folder on the PC | `%USERPROFILE%\AndroidStudioProjects\SlopeTalk` |
| D3 | May I install missing build parts (Android SDK 36, NDK 25.1.8937393, JDK 21, Node 20+)? | Yes, list each item with size first |
| D4 | Test voice server on the PC: uMurmur in Docker, or the official Mumble server for Windows? | uMurmur in Docker if Docker Desktop is already installed (same software as the router). Else the Mumble server. |
| D5 | Phone model, Android version, earwear model | Needed for audio routing tests |
| D6 | Group PIN length and hub port | 4 digits, port 8080 |
| D7 | Release signing | Jacob creates the keystore himself. You never read its password. |
| D8 | Remote Git repo | None until he asks |
| D9 | May tests use his real music files? | No. Use generated test tones and silence, marked as test data. |
| D10 | Which router model and firmware version did he buy, and has it arrived? | Needed for section 7.12 and 7.13. Until it arrives, use the stand-in of section 12.5. |
| D11 | Join prompt mode by default | "Show once, then release" (section 7.12). Decide for good after test R-6 on real phones. |
| D12 | Router admin password | Jacob types it into the app himself. You never see it and never store it outside the phone's encrypted storage. |

---

## 4. System overview

```
                     pocket Wi-Fi (no internet)
   ┌──────────────────────────────────────────────────────────────┐
   │                                                              │
   │   Router: uMurmur voice server, port 64738 TCP + UDP         │
   │      ▲            ▲             ▲              ▲             │
   │      │ Mumble     │ Mumble      │ Mumble       │ Mumble      │
   │      │            │             │              │             │
   │  Host phone   Host phone    Android rider   iPhone rider     │
   │  "Jacob"      "DJ" user     (this app)      (Mumble iOS)     │
   │  voice        music only        │              │             │
   │      │            │             │ HTTP + WS    │ browser     │
   │      └── same app ┘             ▼              ▼             │
   │        Hub server on the host phone, port 8080               │
   │        REST + WebSocket + web page + listen audio            │
   │                         ▲                                    │
   │                         │ browser                            │
   │                  Laptop / tablet / any phone                 │
   └──────────────────────────────────────────────────────────────┘
```

Key ideas:

- **Voice and chat go through the Mumble server.** If the host phone leaves, voice between all other riders still works.
- **Music is a second Mumble user ("DJ")** connected from the host phone. Every client, also the iPhone app, hears it as one more talker and can mute it.
- **Everything extra goes through the hub** on the host phone: music control, telemetry (battery, signal), web page, listen audio.
- **Riders find the hub through Mumble itself.** The host sends each user a private text message with the hub address (section 8.1).

- **The router points new devices to the hub** (not drawn above). It answers every name lookup itself and redirects plain web requests to the hub page. That is what makes the "Sign in to Wi-Fi" prompt appear (section 7.12).
- **Only the host app controls the router**, over SSH (section 7.13).

Roles:

| Role | Who | Can do |
|---|---|---|
| Host (admin) | The Android phone that runs DJ and hub | Everything: voice, music, hub settings, kick, router and Wi-Fi settings |
| Member | Android app rider, or browser user with the PIN | Chat, add songs, vote, upload, listen |
| Guest | Browser user without the PIN | See members and now playing only |
| Plain Mumble user | iPhone rider | Voice, chat, mute the DJ; opens the web page for the rest |

Who uses what:

| Person | Voice | Music control, chat history, members | Router and Wi-Fi |
|---|---|---|---|
| Host, Android, custom app | Custom app | Custom app (native screens) | Custom app |
| Android rider, custom app | Custom app | Custom app; web page also works | No access |
| iPhone rider | Mumble app for iOS | Web page (opens from the join prompt, the chat link, or `http://slope.lan/`) | No access |
| Laptop or tablet, no voice app | Listen only, in the browser | Web page | No access |

Join flow for a new device:

1. The device joins the Wi-Fi with the Wi-Fi password.
2. The phone checks for internet with a plain web request. The router redirects it.
3. The phone shows "Sign in to Wi-Fi" (Android: a notification; iPhone: a sheet that opens by itself).
4. The prompt shows the hub page in a small built-in browser: name, PIN, members, chat, music, and how to get the voice app.
5. Android: "Get the app" downloads the APK from the host phone. iPhone: the page shows the Mumble server address to use.
6. After "Continue", the router lets that device pass the internet check, so the phone stops asking (mode "show once, then release").

---

## 5. Tech stack and layout

### 5.1 Stack

| Part | Choice |
|---|---|
| Language | Kotlin for all new Android code. Humla stays Java. |
| UI | Jetpack Compose, Material 3, single activity |
| Min / target SDK | min 26, target and compile 36. Capture from other apps needs API 29. |
| Java toolchain | JDK 21 (Humla needs it) **[checked]** |
| Build | Gradle wrapper 8.13, Android Gradle Plugin 8.13.2 (same as Humla) **[checked]** |
| NDK | 25.1.8937393 (Humla's `ndkVersion`; newer may fail) **[checked]** |
| Voice | Humla as a Gradle module, as a forked Git submodule |
| DI | Hilt |
| State | ViewModel + StateFlow, one-way data flow |
| Storage | DataStore for settings, Room for chat history, library index and queue |
| Music decode | AndroidX Media3 ExoPlayer |
| Hub server | Ktor server (CIO engine), WebSockets, kotlinx.serialization |
| Web page | React + TypeScript + Vite, built into the APK assets. No CDN, no web fonts from the internet. |
| QR code | ZXing core |
| Speech | Android TextToSpeech (offline voices for English and Korean) |
| Tests | JUnit, MockK, Turbine, Compose UI tests, Ktor test host, Vitest |

Pin every dependency version in a version catalog (`gradle/libs.versions.toml`).

### 5.2 Repo layout

```
SlopeTalk/
  PRODUCTION.md              this file
  PROGRESS.md                your progress log
  LICENSE                    GPL v3
  app/                       Android app (Compose UI, services, DI)
  core/voice/                wrapper around Humla: connection, talk state, audio routing
  core/dj/                   music engine: library, queue, decode, capture, ducking
  core/hub/                  Ktor server, API models, auth, listen streams
  core/hubclient/            client for the hub API (used by rider apps)
  core/common/               shared models, result types, logging, i18n helpers
  libraries/humla/           Git submodule: your fork of Humla with the patches of 6.3
  web/                       React web page source (build output goes to app assets)
  tools/test-server/         Docker files and config for the home test server
  tools/testbot/             headless Mumble test client (tone sender, recorder)
  docs/                      USER_GUIDE (en, ko), HOST_GUIDE, HUMLA_PATCHES, SECURITY
```

### 5.3 Patterns (keep them the same everywhere)

- Each feature: `ui/` (Composables) → `ViewModel` (StateFlow of one UI state class) → `domain` use cases → `data` repositories.
- Errors are values: a sealed `AppResult<T>`; no exceptions across layer borders.
- All API models live in one place (`core/common` or `core/hub/model`) and are shared by server and client.
- All user-visible text comes from string resources (app) or the i18n table (web). No hard-coded text.
- One logger wrapper. No `println`, no raw `Log.d` in feature code.
- Web: function components, one state store, typed API client generated by hand from the same model list as the server.

---

## 6. Facts about the base software

### 6.1 Humla **[checked on 2026-12-18]**

Source: `https://gitlab.com/quite/humla` (GitHub mirror `quite/humla`), commit `f62478f` dated 2026-10-21. Mumla pins Humla commit `7966f38`. Pin one commit in your fork and write it in `docs/HUMLA_PATCHES.md`.

- License GPL v3 or later. Keep all license headers.
- Android library, namespace `se.lublin.humla`, compileSdk 36, minSdk 21, Java 21.
- Native code is built by an `ndkBuild` Exec task that runs `ndk-build` (`ndk-build.cmd` on Windows) in `src/main/jni`.
- Git submodules: `opus`, two `celt` trees, `speex`, and `libs/humla-spongycastle` (branch `pkcs12-keybag-fixes`).
- Build steps from the Mumla README:
  ```
  git submodule update --init --recursive
  cd libraries/humla/libs/humla-spongycastle
  ../../gradlew jar
  cd <repo root>
  ./gradlew assembleDebug
  ```
- There is no integration tutorial. Read `IHumlaService`, `IHumlaSession`, `IHumlaObserver`, and how Mumla uses them (`ServerConnectTask.java`, `MumlaService.java`).
- `HumlaService` is an Android `Service` that is also the session. You start it with `ACTION_CONNECT` and extras such as `EXTRAS_SERVER`, `EXTRAS_TRANSMIT_MODE`, `EXTRAS_AUTO_RECONNECT`, `EXTRAS_FORCE_TCP`, `EXTRAS_INPUT_QUALITY`, `EXTRAS_FRAMES_PER_PACKET`, `EXTRAS_AUDIO_SOURCE`, `EXTRAS_AUDIO_STREAM`, `EXTRAS_HALF_DUPLEX`.
- Transmit modes: voice activity (0), push to talk (1), continuous (2).
- Audio: 48 kHz, mono, 10 ms frames (`AudioHandler.SAMPLE_RATE = 48000`, `FRAME_SIZE = 480`).
- `AudioInput` reads the microphone with `AudioRecord` and hands frames to `AudioHandler.onAudioInputReceived`.
- `OpusEncoder` is created with `OPUS_APPLICATION_VOIP` and constant bitrate. The Java binding (`audio/javacpp/Opus.java`) has only the VOIP constant.
- `AudioOutput` mixes all talkers (`BasicClippingShortMixer`) and writes to one `AudioTrack`. Voice from a locally muted user is dropped before decoding (`queueVoiceData`).
- Users have local mute and local ignore. There is **no** per-user volume.
- Bluetooth: `BluetoothScoReceiver` uses the old `startBluetoothSco()` call.
- Sockets: TCP through `HumlaSSLSocketFactory.createSocket`, UDP through `new DatagramSocket()` in `HumlaUDP`. Neither is bound to a chosen network.
- Bandwidth formula (`HumlaConnection.calculateAudioBandwidth`):
  `(20+8+4+1+2+12+framesPerPacket) × (800 / framesPerPacket) + bitrate`.
  With 2 frames per packet (20 ms) the overhead is 19,600 bit/s. Humla lowers its bitrate until the result fits the server limit.
- Observer events you will use: `onConnected`, `onDisconnected`, `onUserConnected`, `onUserRemoved`, `onUserStateUpdated`, `onUserTalkStateUpdated`, `onUserJoinedChannel`, `onMessageLogged`, `onTLSHandshakeFailed`.

### 6.2 uMurmur **[checked on 2026-12-18]**

Source: `https://github.com/umurmur/umurmur`, commit `e3660b3`.

- Speaks Mumble protocol 1.2.4. Clients must support Opus.
- Config keys: `max_bandwidth`, `max_users`, `password`, `admin_password`, `welcometext`, `certificate`, `private_key`, `allow_textmessage`, `bindport`, `bindaddr`, `default_channel`, `channels`, `channel_links`, `logfile`, ban options.
- Channels are fixed in the config file. The example default is `max_bandwidth = 48000`.
- The server enforces `max_bandwidth` per client and drops voice above it.
- Text messages to a channel and to single users are passed on. **Tree messages are refused** — never send with `tree = true`.
- Text messages are not stored. A user who joins later does not get old messages.
- User comments are not stored for late joiners. **Do not use comments** to carry data.
- User textures (avatars) are refused.
- If a client sets self-deaf, the server also sets self-mute. So the DJ user must never be deaf.
- Voice over the TCP tunnel is supported.
- Run in the foreground with `umurmurd -d -c <file>`; test a config with `-t`.

### 6.3 Required Humla patches

Make each patch a separate small commit in your fork. Record purpose, files and test for each in `docs/HUMLA_PATCHES.md`. Keep the default behavior unchanged when a new option is not set.

| # | Patch | Why | Where to look |
|---|---|---|---|
| P1 | Pluggable audio input. Introduce an input interface; keep the microphone as the default; add a PCM input that takes 480-sample frames from the app. | The DJ sends music, not microphone sound. | `audio/AudioInput.java`, `protocol/AudioHandler.java` (constructor and Builder) |
| P2 | "No playback" option: no `AudioTrack`, incoming voice is dropped without decoding. | The DJ connection must not play or decode anything. | `audio/AudioOutput.java`, `protocol/AudioHandler.java` |
| P3 | Encoder profile option: Opus application "audio", music signal hint, bitrate up to 128 kbit/s. Add the missing constants to the Java binding and check them against `src/main/jni/opus/include/opus_defines.h`. | Music sounds bad with the voice profile. | `audio/encoder/OpusEncoder.java`, `audio/javacpp/Opus.java` |
| P4 | Per-user playback gain (0.0 to 2.0), changeable while playing. | Music volume per rider; quieter music while people talk. | `audio/AudioOutputSpeech.java`, mixer |
| P5 | Audio taps: (a) decoded PCM per user before local mute and gain, (b) the microphone frames that are really sent. | Listen in the browser, level meters. | `audio/AudioOutput.java`, `protocol/AudioHandler.java` |
| P6 | Network binding: accept an `android.net.Network` (or socket factory) for TCP and UDP sockets. | Android may send traffic over mobile data when Wi-Fi has no internet. Use this only if process-wide binding (7.1) is not enough. | `net/HumlaSSLSocketFactory.java`, `net/HumlaUDP.java` |
| P7 | Modern Bluetooth routing on API 31+ (`setCommunicationDevice`), keep the old path below. | The old SCO call is deprecated and unreliable on new phones. | `audio/BluetoothScoReceiver.java`, `HumlaService.java` |
| P8 | Allow two service instances in one process (one for voice, one for DJ) without shared state. | Voice user and DJ user run at the same time on the host. | `HumlaService.java`; add a subclass per role in the app |

If P8 proves unsafe, run the DJ service in its own process (`android:process=":dj"`). Decide after reading the code, and write the reason in `docs/HUMLA_PATCHES.md`.

### 6.4 How phones decide to show "Sign in to Wi-Fi" **[from public sources, 2026-12-18; verify on real phones]**

- Right after joining a Wi-Fi, a phone sends a plain HTTP request to a fixed test address.
  - Apple: `http://captive.apple.com/hotspot-detect.html`, expects a page that says "Success".
  - Android: `http://connectivitycheck.gstatic.com/generate_204` (also `connectivitycheck.android.com`, `clients3.google.com`), expects status 204 with an empty body.
- If the answer is an HTTP redirect (302) instead, the phone treats the network as a sign-in network. iPhone opens a small built-in browser sheet by itself. Android shows a "Sign in to network" notification that opens a small browser.
- Apple's sheet does not follow a redirect to an HTTPS address. Redirect to plain `http://`.
- The newer method (DHCP option 114 with a JSON API) needs an HTTPS address with a trusted certificate. It cannot work on this offline router. Do not use it.
- The iPhone sheet is a cut-down browser: no stored cookies, no localStorage or sessionStorage, it cannot open Safari, camera and file upload are limited, and it may close and drop the Wi-Fi when the user switches to another app before the check passes.
- When the test address later answers as expected, the phone treats the Wi-Fi as normal and stops asking.

### 6.5 The router **[partly checked; verify on the real unit]**

- Target: a GL.iNet travel router with firmware 4.x on OpenWrt 22.03 (GL-MT300N-V2 "Mango" or GL-AR300M16 "Shadow"; ask D10). Default address `192.168.8.1`.
- A package list from one user's Mango (not from GL.iNet) shows: `nginx-ssl` (the admin page runs on nginx, not uhttpd), `lua`, `dnsmasq-full`, `dropbear` (SSH), `rpcd`, `firewall4` with nftables. Confirm all of this on Jacob's router.
- Free storage on the Mango is small (about 1.4 MiB by an earlier estimate). Everything in sections 7.12 and 7.13 must work with config files and small scripts only. Do not install a captive portal package.
- GL.iNet's own JSON-RPC API (`/rpc`) exists but its documentation was taken offline. Do not depend on it. Use SSH with `uci` and standard OpenWrt commands.

---

## 7. Feature requirements

Every item is required. The tag shows the level it belongs to.

### 7.1 Connection (L1–L2)

- [L1] Server profiles: name, address, port, user name, password. Presets: "Slope hub" (`192.168.8.1:64738`) and "Home test".
- [L2] "Find server" button: try the Wi-Fi gateway address on port 64738 and offer it.
- [L1] Self-signed server certificate: show the fingerprint once, then remember it (trust on first use). Warn loudly if it changes.
- [L1] The client certificate is created on first start and kept.
- [L2] **Wi-Fi without internet:** request the Wi-Fi network without the INTERNET capability and bind the whole process to it (`ConnectivityManager.bindProcessToNetwork`). All sockets (Mumble TCP and UDP, hub HTTP) must go over Wi-Fi even when mobile data is on. Hold a Wi-Fi lock while connected.
- [L2] Auto reconnect: start at once when Wi-Fi comes back, else back off 1, 2, 4, 8, then every 10 s. Rejoin the last channel and restore the talk mode.
- [L2] A foreground service with a clear notification keeps voice alive with the screen off. Ask for battery-optimization exemption during setup.
- [L1] Channels: show the channel list from the server as big tiles; join by one tap. Default channel is the server default.

### 7.2 Talking (L1–L2)

- [L1] Three talk modes: hold to talk, tap to talk (latch, auto stop after 60 s, time can be changed), and voice activity.
- [L2] Voice activity has a "wind" preset with a higher threshold and a short hold time. Show a live level meter with the threshold line in settings.
- [L2] Hardware keys: volume up or down can be set as the talk key, also over the lock screen. The earwear button toggles talking (media button through a media session). **[verify]** on the real earwear.
- [L2] Sound and vibration for: talk start, talk stop, connect, disconnect, mute. The sounds play in the earwear.
- [L2] Self mute and self deafen as big toggles.
- [L1] Voice bitrate setting (default 32 kbit/s, 20 ms packets).

### 7.3 Audio routing (L2)

Three modes, switchable from the Ride screen:

| Mode | Microphone | Sound | Use |
|---|---|---|---|
| Earwear talk (default) | Earwear | Earwear, call quality | Normal riding |
| Phone mic, good sound | Phone | Earwear, music quality | Listening to music, phone in a chest pocket |
| Auto | Earwear only while talking | Music quality when nobody on this phone talks | Mixed; has a short switch delay |

- Show the active device name and mode. Fall back to the phone speaker and microphone when no earwear is connected, and say so.
- Test all three with the real earwear (manual test M-3). "Auto" may be removed only if it cannot be made reliable; then tell Jacob and document why.

### 7.4 Riders view (L1–L3)

- [L1] Rider tiles in two columns: name, talking ring, muted icon.
- [L2] For app riders also battery and Wi-Fi signal (from hub telemetry). For plain Mumble users show "Mumble app".
- [L3] Tap a tile to open a big sheet: local mute, volume − / +, and for the host: kick.
- [L3] The DJ tile is special: music on/off and music volume − / + for this rider only.

### 7.5 Music — DJ engine, host only (L1–L3)

- [L1] Pick one or more folders with the system folder picker. Index audio files (title, artist, length) into Room.
- [L1] The DJ connects as a second Mumble user (name `DJ_<host name>`, ASCII only), joins the host's channel, and follows the host when the host changes channel.
- [L1] Decode with Media3 ExoPlayer. Convert to 48 kHz mono 16-bit, cut into 480-sample frames, send through patch P1 at real-time pace from a monotonic clock. Send the Opus end marker when music pauses.
  - Start with `DefaultAudioSink` plus resample and mono processors plus a `TeeAudioProcessor`, with player volume 0. Offload and float output must be off. **[verify]** that the tee still gets full-level sound. If not, write a custom audio sink.
- [L1] Music bitrate default 96 kbit/s, 20 ms packets, encoder profile "audio" (patch P3). That needs about 115,600 bit/s by Humla's formula, so the server limit must be at least 128,000 (section 17). If the server allows less, lower the bitrate and show a warning in the host panel.
- [L2] Queue: add, remove, reorder, clear, shuffle, repeat off / all / one. The queue survives an app restart.
- [L2] Controls: play, pause, next, previous, seek, music volume. Also in the notification and from the hub.
- [L2] Ducking: when any user other than the DJ talks, lower the music to 25% within 150 ms; return over 800 ms after 1.2 s of silence. On/off and depth are host settings.
- [L3] Capture mode: play what another app on the host phone plays (Android 10+, `AudioPlaybackCaptureConfiguration` with a media projection and the matching foreground service type). Exclude this app's own sound from the capture. While capturing, mute the DJ locally on the host so the host does not hear the music twice. Explain in the UI that some apps block capture.
- [L3] Votes: members can vote to skip. Skip when more than half of the connected members voted. The host can always skip.
- [L3] Requests: members browse the host library and add songs from their app or the web page.
- [L3] Upload: members upload audio files through the hub (limits in section 10).
- [L3] Host panel shows: DJ state, bitrate in use, server limit, listeners, dropped frames, CPU load.

### 7.6 Music for riders (L2–L3)

- [L2] A mini bar on the Ride screen: title, big play/pause for the host, big "music off / on" for everyone else.
- [L3] Music volume − / + per rider (patch P4). Music off uses local mute of the DJ user.
- [L3] Queue screen with big rows: now playing, next songs, vote button, add button.
- [L2] If no hub is known, show "No DJ" and hide the controls.

### 7.7 Hub server, host only (L2–L3)

- [L2] Starts with host mode. Serves the web page, a REST API and one WebSocket (section 8).
- [L2] Announces itself over Mumble (section 8.1). Shows the address as text and as a QR code in the host panel.
- [L2] Keeps chat history in Room and serves it, so late joiners and the web page see earlier messages.
- [L2] Takes telemetry from rider apps: battery, Wi-Fi signal, app version, audio mode, every 15 s and on change.
- [L3] Listen streams (section 8.4).
- [L3] Host handover: any Android rider can start host mode. The newest announcement wins; old hub clients switch and the old host stops its DJ and hub after a confirmation.

### 7.8 Hub web page (L2–L3)

Layout like Discord: channels on the left, chat in the middle, members on the right, a player bar at the bottom. On a narrow screen it becomes tabs.

- [L2] Members: name, talking ring (live), muted icon, battery and signal for app riders, role badge. Web listeners are listed too.
- [L2] Chat: read and send. Messages from the web show as `[Web] <name>: text` in Mumble clients. Message text is always treated as plain text.
- [L2] Music: now playing with progress, queue, add from library, skip vote, host-only controls.
- [L3] Upload songs with a progress bar.
- [L3] Listen: a clear "Listen" button starts audio. Separate volume for voices and music. Shows the delay.
- [L2] Enter name and PIN once; the browser keeps the session.
- [L3] Language switch English / Korean. Dark theme default, light theme for sun.
- [L2] Works fully offline: every script, style, font and icon is served by the hub.
- [L2] Works in current Chrome, Safari (also iPhone), Firefox, Edge.
- [L3] **Light page** for the phone's sign-in browser (`?portal=1`, or when storage is not available): works with no cookies and no localStorage (keep the session in memory and in the page address), no upload, no listen. It shows: name and PIN, members with talking lights, chat, music control, the "Continue" button of section 7.12, "Get the Android app", the Mumble server address for iPhone, and a line "For upload and listening, open `http://slope.lan/` in your browser". Font size at least 16 px in inputs so the iPhone sheet does not zoom.

### 7.9 Range warning (L3)

- **Own signal:** read Wi-Fi signal strength every 2 s, smooth over 5 s. States: good, weak (≤ −75 dBm), edge (≤ −82 dBm), lost. Use 4 dB of hysteresis. Make the numbers settings.
- **Alerts:** a short tone plus a spoken note plus a vibration pattern. Examples: "Weak signal", "Connection lost", "Reconnected". Not more often than once per 20 s for the same alert.
- **Other riders:** "Mina left range" when a user disappears without saying goodbye; "Mina is back" on return. A rider who leaves on purpose sends a goodbye first (hub call, or a hidden marker message for plain Mumble servers) so no warning is spoken.
- **Early warning:** app riders send a heartbeat to the hub every 5 s. If one is missing for 12 s, the host tells the others "Mina may be out of range".
- **Big status banner** on the Ride screen in color plus icon plus word.
- Spoken notes follow the app language. All alert kinds can be switched off one by one.

### 7.10 Languages (L3)

- English and Korean for every string in the app and the web page. No mixed screens.
- Language follows the phone by default; a setting can force one.
- Speech uses the matching voice. If the Korean voice is not installed, say so in settings and fall back to tones.
- Korean text must be checked by Jacob (manual test M-9) because you cannot judge natural wording alone.

### 7.11 Settings and tools (L2–L3)

- [L2] First-run setup: name, permissions with a reason for each, earwear check with a loopback test ("say something, you hear it back"), battery exemption.
- [L3] Diagnostics screen: connection state, UDP or TCP, latency, packet loss, audio route, Wi-Fi signal, last errors. "Export log" writes a file with no secrets.
- [L3] Host tools: group PIN, member list with kick, upload limits, listen limit, ducking, bitrate.

### 7.12 Join prompt and short address (L3, on the router)

Goal: a device joins the Wi-Fi, the phone itself shows "Sign in to Wi-Fi", and one tap shows the hub page.

- **Name lookups:** the router answers every DNS name with its own address (dnsmasq wildcard). This is safe because the router has no internet.
- **Redirect:** the router's web server answers plain HTTP requests for any host name other than its own admin address with a 302 redirect to the landing address. The admin page at `http://192.168.8.1/` must keep working.
- **Landing:** `http://slope.lan/` on the router redirects to the current hub, `http://<host-phone-ip>:<port>/?portal=1`. The host app writes its current address to the router each time host mode starts (section 7.13).
- **No host online:** the router shows a small static page in English and Korean: the voice server is on, the Mumble server address for iPhone, and "open the SlopeTalk app" for Android.
- **Short address:** `http://slope.lan/` works from any browser on the Wi-Fi. Because every name points to the router, any plain `http://` address also lands there. Show `slope.lan` and a QR code in the host panel.
- **Three modes** (host setting, changed from the app):
  1. *Off* — no prompt.
  2. *Every join* — the internet check never passes. The phone keeps treating the Wi-Fi as "no internet".
  3. *Show once, then release* (default) — after the user taps "Continue" on the page, the router answers that device's test requests with the expected success answer (Apple: "Success" page; Android: 204). The phone then treats the Wi-Fi as normal.
- Mode 3 needs a small piece of state per device on the router (released addresses, cleared on reboot or after 12 hours). Use the Lua support of the router's web server if it has it; else a small CGI script. **[verify]** what the firmware offers before you choose.
- **Side effect to document for Jacob:** in mode 3 a phone believes the Wi-Fi has internet, so it may stop using mobile data for other apps while it is on this Wi-Fi. In mode 2 the phone keeps mobile data for other apps, but iPhones may nag or leave the Wi-Fi. Test both (R-6) and let Jacob choose the default.
- **Uplink guard:** if the router ever has a real internet uplink, the wildcard DNS and the redirect must switch off by themselves, and the app must show that state.
- The page inside the prompt is the **light page** of section 7.8.

### 7.13 Router control from the host app (L3)

The host panel gets a "Router" area. It is the only place with router functions.

- **Connection:** SSH to the router (default `192.168.8.1`, user `root`). Jacob types the password once; store it encrypted with the Android Keystore. Remember the router's SSH host key on first use and refuse a changed key with a clear warning. Pick an SSH library whose license fits GPL v3 and that works with the router's SSH server **[verify]**.
- **Fixed commands only:** the app builds every command from typed values with strict checks. There is no free command field. Nothing from the web page or from other riders can reach this code.
- **Wi-Fi settings** with big controls: network name, password, channel (1, 6, 11, auto), transmit power, hidden or visible, low data rates on or off.
- **Safe apply:** before a Wi-Fi change, save the old settings on the router and start a 90-second timer there that restores them. After the change, the app reconnects and cancels the timer. If the app cannot come back, the router restores the old settings by itself. Warn that all riders drop for a moment.
- **Devices:** list connected devices with name, address and signal. Mark which ones are app riders.
- **Voice server:** status, restart, and the settings group password, user limit and bandwidth limit. Write the config from a template, test it with `umurmurd -t`, then restart. Keep the last good config.
- **Join prompt:** mode (7.12), landing text, and the automatic update of the hub address.
- **Status:** uptime, load, memory, free storage, and the uplink state.
- **Backup and restore** of the router settings to a file on the phone (the file holds passwords; say so and store it in app-private storage).
- **Reboot**, with a confirmation.
- **"Open full admin page"**: shows `http://192.168.8.1/` inside the app for everything else.
- **First-time setup wizard** (done at home, router needs internet for this step only): install the voice server packages, write the config of section 17, enable the service, set up the join prompt, set the Wi-Fi name and password. Each step shows what it will change and its result. The wizard can be run again safely.
- Every router action is written to the diagnostics log without secrets.

### 7.14 Getting the Android app without a store (L3)

- The hub page has a "Get the Android app" button. It downloads the same APK that runs on the host phone, served by the hub.
- Show the short install steps (allow install from the browser, open the file) in English and Korean.
- Show the license note next to the button: the app is GPL v3, and say where the source can be had. Jacob decides the wording (ask when you reach this).
- Members only (PIN), with a download rate limit.

---

## 8. Hub API

Base URL `http://<host-phone-ip>:<port>` (default port 8080; if taken, try 8081 to 8089). JSON bodies. All models are `@Serializable` classes shared by server and client.

### 8.1 Discovery over Mumble

- When the hub starts, and each time a user connects, the host sends that user a **private** Mumble text message:
  ```
  Slope page: http://192.168.8.23:8080/ <!--slopehub:v1;url=http://192.168.8.23:8080;host=Jacob-->
  ```
- People using the plain Mumble app see a link they can tap. The HTML comment is not shown by clients that render HTML **[verify]** with the iOS app and the desktop client.
- This app parses the marker, stores the hub address, and hides the message from chat.
- Any user can send `!hub` in chat; the host answers with the same private message.
- The app also has a manual "Hub address" field.
- Never use tree messages, user comments or avatars (section 6.2).

### 8.2 Auth

- `POST /api/session` with `{name, pin?, client: "app"|"web"}` → `{token, role}`. No PIN gives the guest role.
- The token is 128 random bits, sent as `Authorization: Bearer <token>`. For the WebSocket it is sent in the first message, not in the URL.
- The host app talks to its own hub in-process, not over HTTP.
- 5 wrong PINs from one address → 60 s block.

### 8.3 REST

| Method and path | Role | Purpose |
|---|---|---|
| `GET /api/state` | guest | Snapshot: channels, members, talk states, now playing, hub info |
| `GET /api/chat?before=&limit=` | member | Chat history |
| `POST /api/chat` | member | Send a chat message (relayed to Mumble) |
| `GET /api/library?query=&page=` | member | Search the host library |
| `GET /api/queue` | guest | Queue |
| `POST /api/queue` | member | Add a track |
| `DELETE /api/queue/{id}` | host, or the member who added it | Remove |
| `POST /api/queue/move` | host | Reorder |
| `POST /api/player/{play\|pause\|next\|prev\|seek\|volume}` | host | Player control |
| `POST /api/player/vote-skip` | member | Vote |
| `POST /api/upload` | member | Upload one audio file (multipart) |
| `POST /api/telemetry` | member (app) | Battery, signal, audio mode |
| `POST /api/goodbye` | member (app) | Leaving on purpose |
| `POST /api/admin/{kick\|pin\|settings}` | host | Host tools |
| `GET /api/app.apk` | member | Download the installed app file (section 7.14) |
| `GET /` and static files | all | Web page; `/?portal=1` gives the light page |

The "Continue" button of the light page calls the **router** (for example `http://slope.lan/release`), not the hub, because the router decides when a device passes the internet check.

Every error is `{code, message}` with a stable `code` string.

### 8.4 WebSocket `/ws`

- First client message: `{type:"hello", token}`. Server answers with a full `state`.
- Server events (JSON text frames): `state`, `member`, `talk`, `chat`, `queue`, `player`, `telemetry`, `rangeWarning`, `hubMoved`.
- Client messages: `ping` (heartbeat every 5 s), `listen` (`{voice:true, music:true}` or off).
- **Listen audio** (binary frames, member role):
  - Byte 0 = bus (1 voice, 2 music), bytes 1–4 = sequence number, then 16-bit little-endian mono PCM, 20 ms per frame.
  - Voice bus 16 kHz: all talkers plus the host's own sent microphone sound (patch P5).
  - Music bus 32 kHz: the DJ user's sound.
  - The page plays them with a plain `AudioContext` and scheduled buffers, with a 200 ms jitter buffer. Do **not** use AudioWorklet, WebCodecs or `getUserMedia`; they need HTTPS.
  - Limit: 3 listeners by default (host setting). About 0.8 Mbit/s per listener.
  - If the Wi-Fi cannot carry this in test A-12, add an Opus path with a WebAssembly decoder served by the hub.

---

## 9. Glove UI

This is a core requirement, not polish. Review every screen against this list.

### 9.1 Rules with numbers

- Smallest touch target: **72 × 72 dp**. Main actions: at least **96 dp** high and full width.
- Space between targets: at least **16 dp**.
- **Talk zone:** the bottom 45% of the Ride screen, at least 280 dp high. It must work with a thumb in a glove, a knuckle, or the side of the hand.
- Text: body at least **20 sp**, rider names at least **28 sp**, status banner at least **32 sp**. Honor the system font scale up to 1.5.
- At most **3 main actions** per screen in ride mode.
- No action in ride mode needs a swipe, a long press, a double tap, a small slider, or typing. Volume uses big − / + buttons with steps.
- Every action gives **vibration and a sound** at once. The rider is not looking.
- Never use color alone. Always icon plus word plus color.
- Contrast at least 7:1 for text in both themes.
- Two themes: **Snow** (very bright surroundings: black text on white and yellow, thick outlines) and **Night** (dark). Offer to raise screen brightness in Snow.
- Ignore touches shorter than 40 ms and touches that start on the screen edge (wet screen, sleeve). Make both values settings.
- **Pocket lock:** a big "Hold 2 s to unlock" bar with a progress ring. While locked, only the talk key (hardware) and the earwear button work. Auto-lock after 20 s without touch (setting).
- The Ride screen shows over the lock screen and can keep the screen on.
- Settings, library search and chat typing may use normal-size controls, but still at least 56 dp. They are used indoors.

### 9.2 Screens

1. **Ride** (home): status banner (hub, signal, battery, audio mode) · rider tiles · music mini bar · talk zone · lock button.
2. **Music:** now playing, big transport buttons, queue, add.
3. **Chat:** message list with large text; typing with the normal keyboard; voice input button **[verify]** offline availability, hide it if it needs internet.
4. **Riders sheet:** per-rider actions.
5. **Host panel:** hub address, QR code, PIN, DJ state, members, limits.
6. **Setup and settings.**
7. **Diagnostics.**

### 9.3 Accessibility

- Content descriptions on every control. The app is usable with TalkBack.
- No time-limited prompt shorter than 10 s.
- Onboarding tells the rider to turn on the phone's own glove or touch-sensitivity setting if the phone has one.

---

## 10. Security and privacy

Write the result of this review to `docs/SECURITY.md`.

Threats to handle:

| Threat | Rule |
|---|---|
| A stranger joins the Wi-Fi | The Wi-Fi password and the Mumble server password are the first wall. Hub member actions also need the PIN. |
| Traffic on the Wi-Fi is plain HTTP | Accepted and documented. Nothing secret is sent except the PIN and session token. Voice itself is encrypted by Mumble. |
| Hidden listening from a browser | Listening needs the PIN. Every web listener appears in the member list for all, and the host sends a chat line "<name> started listening". |
| Script injection through names, chat, file tags | Treat all of it as plain text everywhere. Mumble messages may carry HTML: strip it before storing or showing. React escaping only; never set inner HTML. |
| Upload abuse | Only audio (check the file's first bytes, not the name). Max 30 MB per file and 2 GB total (host settings). New random file names. Store in app-private storage. Reject path parts in names. |
| Request floods | Rate limit per session and per address. Cap WebSocket message size. |
| Cross-site requests | Token in a header, not a cookie. No CORS allowance. |
| Android export surface | No exported component except the launcher activity. Services not exported. |
| Lost phone | No secret in logs or exports. The server password is stored with Android Keystore encryption. |
| Capture mode | Captures only after the system consent screen, shows the system indicator, and stops when host mode stops. |
| Router control is full control of the network | Host app only. Password in Keystore-encrypted storage. SSH host key pinned. Fixed commands with checked values; no shell text from any outside input. Safe apply with automatic restore. |
| The join prompt redirects all web requests | Only on this offline Wi-Fi, only plain HTTP, and it switches off when the router has an uplink. Never try to intercept HTTPS. Tell riders in the user guide what the prompt is. |
| APK download from the hub | Members only, rate limited, served from the installed app file, never from an uploaded file. |

Permissions: ask only when the feature is used, with a one-line reason in both languages. Expected list: microphone, notifications, Bluetooth connect, foreground service types (microphone, media playback, media projection), Wi-Fi state, wake lock, vibrate. Audio files come through the system picker, so no storage permission.

---

## 11. Reliability and performance targets

| Item | Target |
|---|---|
| Voice delay, phone to phone on the home Wi-Fi, wired or phone audio | under 250 ms |
| Voice delay with Bluetooth earwear on both ends | measure and report (Bluetooth adds its own delay) |
| Music playback | 30 minutes with zero audible gaps at good signal |
| Reconnect after Wi-Fi returns | talking possible again within 5 s |
| Host phone load with voice + DJ + hub + 2 listeners | under 35% average CPU of one big core **[verify]**; no thermal warning in 30 min |
| Battery, rider, screen off, 1 hour | measure and report; aim under 8% |
| Battery, host, screen off, 1 hour | measure and report; aim under 15% |
| Crash-free | no crash in the full manual test run |
| Cold start to Ride screen | under 2 s on Jacob's phone |

Hold wake locks and Wi-Fi locks only while connected. Release everything on disconnect.

---

## 12. Test setup at home

### 12.1 Parts

- **PC (Windows, "jackydesktop")**: Android Studio tools, the test voice server, the Android emulator, the test bot, a desktop browser. `AndroidStudioProjects`, `.android` and `.gradle` folders exist in the user home, so Android Studio is probably installed **[verify]**.
- **Real Android phone**: the host in most tests.
- **Emulator**: a rider.
- All on the home Wi-Fi.

### 12.2 Voice server on the PC

Option A (preferred if Docker Desktop is present): uMurmur in a container, the same software as the router.

- Put a `Dockerfile` and `umurmur.conf` in `tools/test-server/`. Build uMurmur from the pinned source or install the distribution package **[verify]** which is available.
- Create a self-signed certificate at build time.
- Publish `64738/tcp` and `64738/udp`. Run with `umurmurd -d -c /etc/umurmur/umurmur.conf`.
- Use the config of section 17.

Option B: the official Mumble server for Windows. Set its bandwidth limit to 128000 and a server password.

Either way: add a Windows firewall rule for port 64738 TCP and UDP on the private network. **Ask Jacob before installing anything or changing the firewall** (D3, D4).

Before M9, run the main tests against **both** server types if possible, because the slope uses uMurmur and many guides assume the big server.

### 12.3 Emulator facts

- The emulator reaches the PC at `10.0.2.2`. So its server address is `10.0.2.2:64738`.
- The emulator can open connections to the phone's hub by the phone's Wi-Fi address.
- Nothing on the Wi-Fi can open a connection **to** the emulator. So the phone is the host, and the emulator is a rider.
- For web page work on the PC only: run host mode in the emulator, then `adb forward tcp:8080 tcp:8080`, and open `http://localhost:8080`. Remember that `localhost` is treated as secure by browsers. **Final web tests must use the real phone's `http://<ip>:8080` address.**
- Turn on the emulator setting that feeds the PC microphone into the virtual microphone.

### 12.4 Test bot

Build `tools/testbot/`: a small headless Mumble client on the PC (any language with a working Mumble library). It must:

- join as `Bot1`, `Bot2`, …;
- send a 1 kHz tone, or silence, on command;
- record what it hears to a WAV file;
- print talk-state and user events with time stamps.

Use it for automated checks: music reaches a plain client, ducking depth, delay, gaps, range events. The bot also stands in for "a plain Mumble client" when no iPhone is at hand.

### 12.5 Router stand-in

The real router may not be there yet. Until it is:

- Run an OpenWrt root file system in a container or small virtual machine on the PC (`tools/test-router/`) with SSH, `uci`, dnsmasq and a web server **[verify]** what is available for the PC. Use it to develop and test section 7.13 and the config writers of 7.12.
- This stand-in is **not** the real router: other Wi-Fi driver, maybe another web server, no real Wi-Fi clients. Name it clearly as a stand-in in code and reports. Wi-Fi changes are checked only as config output there.
- The join prompt itself (phones showing "Sign in to Wi-Fi") can only be tested with the real router and real phones. Those tests are R-5 to R-8.
- When the router arrives, first read its real setup (web server, Lua or CGI support, free storage, firmware version) and write the findings to `PROGRESS.md` before changing anything. Make a full backup of its settings before the first change.

---

## 13. Test plan

### 13.1 Automated (run on every task)

- Unit tests for: hub marker parse and build, auth and roles, rate limits, upload checks, queue logic, vote logic, ducking curve, range state machine with hysteresis, reconnect backoff, PCM framing and pacing, text cleaning.
- Hub API tests with the Ktor test host for every route and role.
- Compose UI tests for the Ride screen: target sizes (assert ≥ 72 dp by test), lock, talk zone states, both themes, both languages.
- A lint rule or test that fails on hard-coded user text.
- Web: Vitest for the state store and API client; one end-to-end smoke test against a fake hub (the fake is test-only and named `FakeHub`).
- Humla patch tests: each patch has at least one test (JVM where possible, device test where audio is needed).

### 13.2 Automated audio checks with the test bot (A-tests)

| # | Check | Pass |
|---|---|---|
| A-1 | Bot sends tone, emulator rider hears it (level meter) | tone seen within 300 ms |
| A-2 | Phone talks, bot records | voice present, no gap over 60 ms |
| A-3 | DJ plays a 60 s sweep, bot records | present for 60 s, no gap over 40 ms, level steady |
| A-4 | Ducking: bot talks during music | music drops to 25% ± 5% in ≤ 200 ms, returns after silence |
| A-5 | DJ end marker on pause | bot sees the DJ stop talking within 300 ms |
| A-6 | Server limit 48000 | DJ lowers bitrate, warning shown, no dropped music |
| A-7 | Kill and restore the server | all clients talk again within 5 s of return |
| A-8 | Hub marker | bot gets the private message on connect and on `!hub` |
| A-9 | Chat from web | bot receives `[Web] name: text` |
| A-10 | 30-minute soak: voice + music + 2 listeners | no crash, no gap, memory stable |
| A-11 | Capture mode with a test player app | bot hears the captured tone; the app's own voice output is not in it |
| A-12 | Listen stream at weak signal (limit the link rate on the PC) | no stall longer than 1 s; else enable the Opus path |

### 13.3 Manual tests with Jacob (M-tests)

Write each as a short script with expected results, in simple English. Run them when the build is ready and record the result in `PROGRESS.md`.

| # | Test |
|---|---|
| M-1 | Phone and emulator talk both ways over the home server |
| M-2 | Screen off and phone in a pocket for 10 minutes: voice still works |
| M-3 | Earwear: all three audio modes, talk key, earwear button, alert sounds |
| M-4 | Gloves: every ride-mode action with ski gloves on, also with a wet screen |
| M-5 | Bright light: Snow theme readable outdoors |
| M-6 | Music: folder, queue, skip, ducking; music quality in each audio mode |
| M-7 | Web page from the PC browser and from a second phone: members, chat, music, upload, listen |
| M-8 | Range: walk away until the signal is lost and come back; warnings and reconnect |
| M-9 | Korean: Jacob reads every screen and the web page |
| M-10 | Plain Mumble client (desktop now, iPhone when possible): hears voice and music, sees the hub link, can mute the DJ |
| M-11 | Capture: play from another music app |
| M-12 | Battery: 1 hour as host and 1 hour as rider |
| M-13 | With the real router: full run against uMurmur on the router |

### 13.4 Router tests (R-tests)

R-1 to R-4 run on the stand-in first and again on the real router. R-5 to R-8 need the real router and real phones.

| # | Test | Pass |
|---|---|---|
| R-1 | Router area connects over SSH, pins the host key, refuses a changed key | as stated |
| R-2 | Each Wi-Fi setting writes the right config; bad values are refused in the app | config matches; no bad value reaches the router |
| R-3 | Safe apply: change the Wi-Fi password, then block the app from coming back | old settings return by themselves within 2 minutes |
| R-4 | Voice server settings: write, test with `umurmurd -t`, restart; a broken config is not applied | as stated |
| R-5 | Join prompt on Android: join the Wi-Fi with a phone that never saw it | "Sign in" notification appears; one tap shows the light page |
| R-6 | Join prompt on iPhone, in mode 2 and in mode 3 | sheet opens by itself; after "Continue" in mode 3 it shows "Done" and the Mumble app can connect; write down how mobile data behaves in each mode |
| R-7 | `http://slope.lan/` and any plain `http://` address from a normal browser | lands on the hub page; with no host online, the static page shows |
| R-8 | Admin page `http://192.168.8.1/` still works with the join prompt on; the prompt switches off when the router gets an uplink | as stated |
| R-9 | First-time setup wizard on a router reset to factory state | voice server, config and join prompt are in place; running it twice changes nothing |
| R-10 | "Get the Android app" from the light page and from Chrome | APK downloads and installs |

---

## 14. Milestones

Do them in order. A milestone is finished only when its exit checks pass.

### M0 — Setup

- Ask D1, D2, D3. Check the toolchain on the PC and list what is missing.
- Create the repo, layout, version catalog, GPL v3 license, `PROGRESS.md`.
- Fork Humla, add it as a submodule, init its submodules, build the spongycastle jars, build the native code on Windows.
- Exit: an empty app with the Humla module builds to a debug APK from the command line.

### M1 — Test server and baseline voice

- Ask D4. Set up the server (12.2) and the test bot (12.4).
- Minimal screen: connect, hold to talk, user list.
- Exit: M-1 passes with unmodified Humla. A-1 and A-2 pass.

### M2 — Voice app core (L1 → L2)

- Sections 7.1, 7.2, 7.3, 7.4 (L1 and L2 parts).
- Foreground service, Wi-Fi binding, reconnect, talk modes, hardware keys, sounds.
- Ride screen by section 9, both themes, pocket lock.
- Exit: A-7, M-2, M-3, M-4 pass. UI size tests pass.

### M3 — Humla patches

- P1 to P8 with tests and `docs/HUMLA_PATCHES.md`.
- Exit: all patch tests pass; M-1 still passes with the patched library; default behavior unchanged.

### M4 — DJ engine (L1 → L2)

- Section 7.5 L1 and L2, 7.6 L2.
- Exit: A-3, A-4, A-5, A-6, M-6 pass.

### M5 — Hub server

- Sections 7.7 and 8 (without listen audio).
- Hub client in rider apps, telemetry, discovery.
- Exit: API tests pass for every route and role; A-8 passes; the emulator rider finds the hub by itself.

### M6 — Web page

- Section 7.8 L2 parts, served from the APK.
- Exit: A-9 passes; M-7 passes without upload and listen.

### M7 — Full level (L3)

- Capture mode, votes, requests, upload, per-rider music controls.
- Listen in the browser (8.4).
- Range warning (7.9). Languages (7.10). Host handover. Host tools. Diagnostics.
- Light page (7.8) and app download (7.14).
- Router control (7.13) and the join prompt config writers (7.12), built against the stand-in (12.5).
- Exit: A-10, A-11, A-12, M-7, M-8, M-9, M-11 pass. R-1 to R-4 pass on the stand-in.

### M8 — Hardening

- Security review (section 10) with fixes, `docs/SECURITY.md`.
- Performance and battery against section 11; fix or report each miss.
- Accessibility pass. Error messages for every failure path, in both languages.
- Remove all test-only code from the release build. Check there is no mock data.
- Exit: M-10 and M-12 pass; no open "high" finding in the security review.

### M9 — Release

- Ask D7. Release build signed with Jacob's keystore (he types the password; you never read it).
- `docs/USER_GUIDE` in English and Korean (install by file, first run, riding, problems), `docs/HOST_GUIDE` (router config, host mode, PIN, music).
- Final full run of all A-tests and M-tests on the release APK.
- Ask before deleting temporary files (1.6).
- Exit: every box of section 15 that does not need the real router is checked. Write clear steps for M10.

### M10 — Real router (start as soon as the router is there; ask D10)

This milestone can start at any point after M1 if the router arrives early. Do not wait for M9.

- Read the real router setup and back it up (12.5).
- Run the first-time setup wizard (R-9). Fix what differs from the stand-in.
- Join prompt on real phones in every mode (R-5 to R-8). Ask D11 with the results.
- Full voice and music run on the router's voice server (M-13).
- Range walk test with the real router (M-8 again) and battery test (M-12 again).
- Exit: all R-tests and M-13 pass. Section 15 is fully checked. Only then is the product done.

---

## 15. Definition of done

Check every box. Write the evidence (test name or file) next to each in `PROGRESS.md`.

**Voice**
- [ ] Connects to uMurmur and to the big Mumble server; remembers the certificate.
- [ ] Three talk modes work; hardware talk key and earwear button work.
- [ ] Three audio modes work with the real earwear, or a documented reason for removing "Auto".
- [ ] All traffic stays on Wi-Fi with mobile data on.
- [ ] Voice survives screen off and a 30-minute soak.
- [ ] Auto reconnect within 5 s.

**Music**
- [ ] DJ plays local files into the channel; a plain Mumble client hears it.
- [ ] Queue, shuffle, repeat, seek, volume, notification controls.
- [ ] Ducking meets A-4.
- [ ] Capture from another app works on Android 10+ and excludes the app's own sound.
- [ ] Votes, requests and uploads work with the limits of section 10.
- [ ] Per-rider music off and music volume.

**Hub and web page**
- [ ] Hub starts with host mode; riders find it without typing.
- [ ] Web page: members with live talking, chat both ways, music control, upload, listen with two volumes.
- [ ] Works offline in Chrome, Safari, Firefox and Edge from a plain `http://<ip>` address.
- [ ] Roles and PIN enforced on every route (tests).
- [ ] Web listeners are visible to everyone.

**Glove UI**
- [ ] Every ride-mode control meets section 9.1 (automated size test plus M-4).
- [ ] Pocket lock, over-lock-screen use, Snow and Night themes.
- [ ] Sound and vibration on every ride-mode action.

**Range warning**
- [ ] Own signal states with tone, speech and vibration.
- [ ] Left / back / may-be-out-of-range notes for other riders; no false note on a planned leave.

**Languages**
- [ ] Every string in English and Korean in app and web; Jacob approved the Korean (M-9).

**Join prompt and router**
- [ ] A phone that joins the Wi-Fi shows its own sign-in prompt, and the prompt shows the light page (Android and iPhone, R-5, R-6).
- [ ] `http://slope.lan/` reaches the hub from any browser; a static page shows when no host is online.
- [ ] The three prompt modes work and can be changed from the host app; Jacob chose the default.
- [ ] The prompt switches off when the router has an uplink; the admin page keeps working.
- [ ] The host app changes Wi-Fi name, password, channel and power with safe apply (R-3).
- [ ] The host app shows devices, controls the voice server, backs up and restores, reboots, and opens the full admin page.
- [ ] The first-time setup wizard sets up a factory-state router (R-9).
- [ ] "Get the Android app" works from the hub (R-10).

**Quality**
- [ ] All automated tests green. All A-tests, M-tests and R-tests pass.
- [ ] Targets of section 11 met, or each miss reported with numbers and accepted by Jacob.
- [ ] Security review done; no high finding open.
- [ ] No mock data, no fake parts, no TODO, no dead code in the release build.
- [ ] Humla patches documented; GPL v3 license and headers in place.
- [ ] Signed release APK, user guide (en, ko), host guide.
- [ ] `PROGRESS.md` is final; temporary files removed with Jacob's OK.

---

## 16. Risks and things to verify early

| Risk | What to do first |
|---|---|
| Humla native build on Windows fails | Do it in M0. If it cannot be fixed, build the native libraries once in WSL or Docker and commit the build recipe (not the binaries) with clear steps. |
| Two Humla services in one process clash | Test in M3; fall back to a separate process. |
| Music sounds poor through Bluetooth earwear in talk mode | This is a Bluetooth limit: call mode is low quality. Section 7.3 gives riders a choice. Report honest results in M-6. |
| The tee processor is skipped by the player | Check in the first hour of M4; switch to a custom sink if needed. |
| The earwear button does not reach the app in call mode | Test in M-3; keep the volume key as the sure path. |
| Android stops the hub or DJ in the background | Foreground service types and battery exemption; soak test A-10. |
| Browser audio without HTTPS differs by browser | Test listen early in M7 on the real phone address in all four browsers. |
| The hidden marker shows as text in some Mumble client | Check M-10; if it shows, switch to a short visible tag such as `[hub]` at the line end. |
| uMurmur differs from the big server | Run the A-tests against uMurmur from M1 on. |
| Mumla, the plain Android Mumble app, may leave Google Play (its maintainer asked for a successor) | Not a blocker: Android riders use this app. Note it in the user guide. |
| The range of the router is short (about 50–80 m steady, by earlier estimate, not measured) | Range warnings and fast reconnect are the answer in software. Do not promise more. |
| The iPhone sign-in sheet is a cut-down browser | Build the light page for it (7.8). Do not rely on storage, upload, audio or opening Safari there. |
| An iPhone drops the Wi-Fi when the user leaves the sign-in sheet early | This is why mode 3 exists. Test R-6 before choosing the default. |
| In mode 3 phones believe the Wi-Fi has internet | Document it. Offer mode 2 and Off. Jacob chooses. |
| The router's web server setup differs from the notes in 6.5 | Read the real unit first (12.5). Keep the join prompt to config files and one small script. |
| A wrong Wi-Fi setting locks the host out on the slope | Safe apply with automatic restore (7.13, R-3). Backup before the first change. |
| The router has too little free storage | No extra packages for the join prompt. Check free space in the wizard and stop with a clear message if it is too low. |

---

## 17. Server config for the router and the home test

`/etc/umurmur.conf` (the host can change the channel names; the test server has its own copy in `tools/test-server/umurmur.conf`):

```
max_bandwidth = 128000;
welcometext = "Slope voice";
certificate = "/etc/umurmur/certificate.crt";
private_key = "/etc/umurmur/private_key.key";
password = "<group password>";
allow_textmessage = true;
max_users = 12;

channels = (
    { name = "WiFiVC"; parent = ""; description = "WiFiVC"; noenter = true; },
    { name = "Slope"; parent = "WiFiVC"; position = 1; },
    { name = "Lift"; parent = "WiFiVC"; position = 2; }
);

default_channel = "Slope";
```

Notes:

- `max_bandwidth` was 48000 in the first hub plan. Music needs 128000.
- The DJ counts as one user. Size `max_users` as riders + 1 DJ + 2 spare.
- The password placeholder is filled by Jacob. Do not commit a real password.
- On the router the voice server address is `192.168.8.1` and the port is 64738.

Join prompt on the router (a sketch of the idea, **not tested** — adapt it to the real firmware):

```
# dnsmasq: answer every name with the router address
address=/#/192.168.8.1

# web server, default virtual host (any Host header that is not the admin address):
#   test requests of a released device  -> the expected success answer
#       Apple:   200, body <HTML><HEAD><TITLE>Success</TITLE></HEAD><BODY>Success</BODY></HTML>
#       Android: 204, empty body (paths ending in /generate_204)
#   Host "slope.lan" and everything else -> 302 to the landing address
# landing address: http://<host-phone-ip>:<hub-port>/?portal=1
#   (written by the host app; a static help page when no host is online)
# admin address 192.168.8.1 -> the normal router admin page, unchanged
```

---

## 18. References

- Humla: `https://gitlab.com/quite/humla` (mirror `https://github.com/quite/humla`)
- Mumla (example use of Humla): `https://gitlab.com/quite/mumla` (mirror `https://github.com/quite/mumla`)
- uMurmur: `https://github.com/umurmur/umurmur`
- Earlier project pages by the same owner (ask Jacob for links if needed): "Pocket Wi-Fi hub plan" (router setup, cost, user guide) and "Slope voice setups" (overview of all setups).
