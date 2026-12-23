# WiFiVC: working on a PC

How to build, test and try WiFiVC on a PC, without the router and without other riders.
Everything that this guide calls "test" is test data. Never use it on the slope.

Run every command in PowerShell, in the project folder, unless a step says another folder.

## 1. Tools

| Tool | For |
|---|---|
| Rust, with `cargo-ndk` and the targets `aarch64-linux-android` and `x86_64-linux-android` | The engine, the hub, the router control and the test bot |
| Node.js 24 | The web page |
| Android Studio (for its Java), the Android SDK 36 and the NDK 28.0.12433566 | The app |
| Docker Desktop | The test voice servers and the router stand-in |

In every new PowerShell window, set Java first:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
```

## 2. The parts

| Folder | What is in it |
|---|---|
| `engine/` | Rust: voice engine, music engine (DJ), hub with the web server, router control, test bot |
| `android/` | The app. Its build also builds the engine and the web page. |
| `web/` | The web page of the hub. The app carries it. |
| `router/` | The files that the app puts on the router |
| `tools/test-server/` | Voice servers in Docker, for tests |
| `tools/test-router/` | A stand-in for the router in Docker, for tests |
| `tools/resorts/` | Makes the resort files of the app from public map data |

## 3. Checks that need no device

```powershell
cd engine; cargo fmt --all --check; cargo clippy --workspace --all-targets; cargo test --workspace; cd ..
cd web; npm ci; npm run lint; npm test; cd ..
cd android; .\gradlew testDebugUnitTest lintDebug; cd ..
```

## 4. Test voice servers

Start Docker Desktop. Then:

```powershell
docker compose -f tools/test-server/compose.yaml up -d
```

| Server | Port | Use |
|---|---|---|
| `umurmur` | 64738 | The same server as on the router. For the app, for Mumble on the PC, and for most live tests. |
| `umurmur-low` | 64739 | The same, with a low bandwidth limit |
| `mumble-server` | 64740 | The official Mumble server |

- The password of all three is `test-voice`. It is test data, only for these servers.
- Mumble on the PC: address `127.0.0.1`, port `64738`.
- The app in the emulator: **Home test**, address `10.0.2.2`, password `test-voice`.
- The app on a phone: **Home test**, the address of the PC in the home network (`ipconfig`), password `test-voice`.
  Windows must allow TCP and UDP on port 64738. Turn off a VPN on the PC if the phone cannot connect.

Live tests against these servers. Run them in `engine/`, one at a time:

```powershell
cargo test -p wifivc-testbot --test live_voice -- --ignored --test-threads=1
cargo test -p wifivc-core --test live_room -- --ignored --test-threads=1
```

The music test measures gaps. Run it when the PC is quiet: a game or a build at the same time can make it fail.

## 5. Router stand-in

The stand-in runs OpenWrt in Docker. It is not the real router, which has the firmware of GL.iNet.

```powershell
docker compose -f tools/test-router/compose.yaml up -d --build --force-recreate
cd engine; cargo test -p wifivc-router --test stand_in -- --ignored --test-threads=1; cd ..
```

Its SSH port is `127.0.0.1:2222`. The tests start each step from a fresh stand-in.

## 6. The web page alone

With a made-up hub (PIN `1234`), in two windows in `web/`:

```powershell
node scripts/mock-hub.mjs
npm run dev
```

With a name, a music app plays: `node scripts/mock-hub.mjs "YouTube Music"` or `Spotify`.

With the real hub and no phone: start the test voice servers (section 4), then in `engine/`:

```powershell
cargo run -p wifivc-core --example host -- 127.0.0.1:64738 127.0.0.1 2468 fake-app
```

This is a host without a screen. `2468` is its test PIN. `fake-app` plays a made-up music app with a playlist of
tones; put song files there to play them from a queue. Then run `npm run dev` in `web/` and open the address that
it shows.

## 7. The app

Build and install by cable:

```powershell
cd android; .\gradlew assembleDebug; cd ..
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r android\app\build\outputs\apk\debug\app-debug.apk
```

- The emulator needs Android 10 (API 29) or newer for the music of another app.
  Start it without a window so that it stays out of the way:
  `& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd <name> -no-window -no-snapshot-save`
- Release builds: see "Build and release" in `PROGRESS.md`.

### The page of a phone on the PC

The hub listens only on the Wi-Fi address of the phone. When the PC is in the same Wi-Fi, open the address that
the app shows under **Channel page**.

Over the cable instead: run the first command in its own window and leave it open. Use the Wi-Fi address of the
phone and the port of the page.

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell "toybox nc -s 127.0.0.1 -p 9377 -L toybox nc 192.168.8.184 8080"
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" forward tcp:8081 tcp:9377
```

Then open `http://127.0.0.1:8081`. To end it: close the first window and run
`adb forward --remove tcp:8081`.

## 8. Clean up

```powershell
docker compose -f tools/test-server/compose.yaml down
docker compose -f tools/test-router/compose.yaml down
```

This removes the containers. Docker keeps the images, so the next `up -d` is fast. To free the space as well,
add `--rmi all` to both commands.
