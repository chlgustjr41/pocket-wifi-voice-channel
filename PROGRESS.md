# PROGRESS

Spec: `android/PRODUCTION.md`. App name: **WiFiVC**, package `dev.wifivc.app`. The spec still says "SlopeTalk".

## Status

| Part | State |
|---|---|
| Voice engine (Rust) | done, tested against uMurmur and the big Mumble server |
| DJ music engine (Rust) | done, tested |
| Hub server (Rust) | done, tested |
| Web page (TypeScript) | done, tested in Chromium only |
| Router scripts and router control (Rust, shell) | done, tested on a stand-in, not on the real router |
| Android app | in work |
| Guides, release build | open |
| Tests with the real phone, iPhones, earwear and router | open, needs Jacob |

## Decisions

- 2026-12-19: Android app only. An own iPhone app is for the future. iPhone riders talk in the existing Mumble app and use the web page for the channel view.
- 2026-12-19: Rust for the voice engine, music engine, hub, router control and test bot. Kotlin with Compose for the screens. TypeScript with React for the web page. This replaces Humla and the JVM hub of the spec.
- 2026-12-19: Jacob approved: Rust, Android SDK 36 and its command-line tools, Docker, and port 64738 in the Windows firewall.
- 2026-12-19: The landing page shows how to install and connect first. The voice password shows only after the PIN.
- The app is built with SDK 36, because SDK 37 is not installed.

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

## Test results

All voices, songs and settings in these tests are generated test data.

| Test | Result |
|---|---|
| Rust unit tests | all pass |
| Live voice tests against uMurmur (6) and the room tests (8) | pass |
| Stress: 300 connects, 4 at a time | pass |
| Web page tests (65) | pass; page is 91.4 KB compressed |
| Web page by eye in Chromium: start, sign-in page, PIN, riders, music, reorder, remove, upload; Korean at phone size | pass |
| Contrast in both themes | 7:1 or better |
| Router stand-in (5 live tests, 158 s) | pass, see below |

The **router stand-in** is OpenWrt 22.03.7 in Docker (`tools/test-router`). It has no real Wi-Fi radio.

| Router test | Result on the stand-in |
|---|---|
| R-1 changed key | stops before the password is sent |
| R-2 change Wi-Fi name | new settings arrive; bad values refused; confirm only after the router uses them |
| R-3 not confirmed | old settings back after 90.1 s, also after a power cut |
| R-4 voice server crash | back after 1.2 s; a broken config is not used |
| R-7, R-8, R-9 | parts that need no phone: join prompt and its modes, first setup run twice: pass |
| R-5, R-6, R-10 | need real phones |

## Open tasks

- [ ] Finish and review the app screens, merge the router screen
- [ ] Emulator tests: A-1, A-2, A-10 (30 minutes), A-11, A-12, lock, notification, Korean, Night
- [ ] Security and code review of the app
- [ ] User guide (English, Korean), host guide
- [ ] Release build

## Needs Jacob

1. A friend with an iPhone: does the old Mumble app start, and does "Connect in Mumble" work? Which iOS version?
2. Router firmware version (shown at `http://192.168.8.1`), and the router for the R-tests.
3. Earwear model.
4. The S24 Ultra for the M-tests.
5. Keystore for the release build. Jacob makes it himself.
6. Check of the Korean texts.
7. Default of the join prompt: at every join, once, or off.
8. May a fixed uMurmur build be installed if the crash shows on the real router?
