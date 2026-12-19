# PROGRESS

Spec: `android/PRODUCTION.md`

## Status

Preparation only. No app code exists yet. Waiting for the answers under "Open questions".

## Done

- [x] Read the full spec.
- [x] Checked the PC toolchain, the iPhone app, the router package and Rust libraries (2026-12-19).
- [x] Set up the local Git repo. No remote.

## Decisions

- 2026-12-19: build the Android app only. An own iPhone app is for the future. Until then iPhone riders use an existing Mumble app.
- 2026-12-19: iPhone riders talk in the existing Mumble app and use the web page for the channel view (channels, members, who is talking, chat, music).
- 2026-12-19: Jacob wants Rust for the voice part and the mobile app where it is possible. The exact split is open question 1.

## Hardware

| Item | Value |
|---|---|
| Host phone | Galaxy S24 Ultra |
| Router | GL-AR300M16-Ext: 650 MHz CPU, 128 MB RAM, 16 MB flash, 2.4 GHz Wi-Fi only, under 2 W |
| Power | 10000 mAh battery |
| Riders | 3 to 4 iPhones |
| Router firmware version | not known yet |
| Earwear model | not known yet |

## Findings that change the spec

1. **iPhone app.** The original "Mumble" app (App Store id 443472808) is still listed and free, but its last update was 2017-09-13. Nobody has tested it on the riders' iOS versions for this project.
   Newer apps from other developers: "Wumble" (id 6800497060, needs iOS 26.5, no ratings) and "Mumble Voip - Team Speak Mumla" (id 6767414017, iOS 15 and up, in-app purchases, 1 rating). Neither is tested.
2. **No App Store on the slope.** The router Wi-Fi has no internet, so an iPhone cannot install the app through it. Users also report that App Store links do not open from the iPhone sign-in sheet. Apple has not confirmed this.
3. **Landing page.** It must show install and connect steps first. This replaces "name and PIN first" in section 7.8.
   Page order for iPhone: 1. install Mumble, 2. tap "Connect in Mumble", 3. open the channel view in Safari at `http://slope.lan/`.
   The public source of the original Mumble app opens `mumble://name:password@address:port` links and connects (`MUApplicationDelegate.m`). Not tested with the App Store version, and not known for the newer apps. The link holds the group password, so show it only after the PIN. Always show the typed-in steps as well.
4. **Voice server package.** OpenWrt 22.03 has `umurmur-mbedtls` 0.2.20 for `mips_24kc` (36 KB). The spec was checked against newer uMurmur source, so the bandwidth limit and text messages must be tested again on 0.2.20.
5. **PC network.** The network profile is Public and a VPN adapter is active. Both can stop the phone from reaching a test server on the PC.

## Toolchain on the PC

| Part | State |
|---|---|
| Android Studio, adb 35.0.2, emulator with one virtual phone | present |
| JDK 21 | present (inside Android Studio) |
| Node 24, Git 2.47 | present |
| Docker | installed, engine was not running |
| Android NDK | 28.0 present; 25.1 needed only for Humla |
| Android SDK 36, SDK command-line tools | missing |
| Rust, cargo-ndk | missing |

## Open questions

1. Rust voice core with Kotlin screens, or Humla as in the spec?
2. Are there other Android riders?
3. App name and package id.
4. May the missing build parts be installed?
5. Router firmware version, and is the router here now?
6. Earwear model.

## Test results

None. Nothing is built.
