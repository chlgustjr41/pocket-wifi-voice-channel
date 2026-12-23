# WiFiVC

A voice channel for a group on the ski slope, over your own small Wi-Fi. No internet and no mobile data needed.

One person carries a pocket Wi-Fi router and a USB battery. Everybody joins its Wi-Fi and can talk, hear the same music,
chat and race. The voice server runs on the router. The music, the chat and the web page run on the phone of the host.

## What it does

- **Talk:** hold to talk, or just talk. Several voice channels, and a volume for each rider.
- **Music for everybody:** the host plays song files, or shares the sound of a music app such as YouTube Music. Riders can
  vote to skip a song, or control the music when the host allows it. Some apps or songs can block the sharing.
- **Race:** the host saves a slope with its length, measures it by GPS, or lets the GPS find the run. Riders record their runs and see a leaderboard.
- **Slope map:** the runs of a resort without internet, the nearest first. Two resorts are in the app, and you can add your own.
- **Chat:** in the app, on the web page and in Mumble, with commands such as `/go`, `/goal` and `/rank`.
- **Web page:** music, riders and chat in any browser at `slope.lan`, protected by a group PIN.
- **Join prompt:** a page that opens when a phone joins the Wi-Fi and helps to set up the voice app.
- English and Korean, a dark and a light theme, and big buttons for gloves.

## Which phones work

| Phone | How it joins |
|---|---|
| Android 8 or newer, 64-bit | The WiFiVC app. A host needs Android 10 or newer to share the sound of a music app. |
| iPhone | The free app **Mumble** for the voice, and the web page for everything else |

**An iPhone app is planned, but it is not made yet.** Until then, iPhone riders use Mumble and the web page. They have to
install Mumble at home, because the Wi-Fi on the slope has no internet.

The host needs an Android phone.

## The router

WiFiVC is made for small travel routers. They fit in a pocket, run from a USB battery, and make a Wi-Fi where there is no
other network. The app sets up the router by itself: the voice server, the address `slope.lan` and the join prompt.

| | GL.iNet GL-AR300M16-Ext | GL.iNet GL-MT300N-V2 ("Mango") |
|---|---|---|
| Tried with WiFiVC | **Yes** | Not yet. It should work: it has the same kind of firmware and as much memory. |
| Antennas | 2 outside | Inside |
| Wi-Fi | 2.4 GHz | 2.4 GHz |
| Memory | 128 MB RAM, 16 MB flash | 128 MB RAM, 16 MB flash |
| Power, by the maker | 5 V by micro-USB, less than 2 W | 5 V by micro-USB, less than 2.75 W |

Similar routers can work too, when they have:

- the firmware of GL.iNet or OpenWrt, with SSH and the `opkg` package manager
- the package `umurmur-mbedtls` for their firmware
- internet by cable once, at home, for the setup

**Range:** a small router does not cover a whole ski area. The group has to stay near it. Carry it high and outside the
bag, because bodies and hills make the signal weaker. The app warns when the signal gets weak and joins again by itself.

## Start

There is no finished app to download yet. Build it first, see [Working on a PC](docs/DEVELOPMENT.md). Then:

1. At home, connect the router to the internet by cable, and to power.
2. Install the app on the phone of the host. Sign in to the router in the app and tap **Set up the router**.
3. Choose the name and the password of the Wi-Fi in the app.
4. On the slope, power on the router, join its Wi-Fi, open the app and touch **Join**.
5. The others join the Wi-Fi and open `slope.lan`, or scan the QR code in the app.

## Guides

| Guide | For |
|---|---|
| [Host guide](docs/HOST_GUIDE.md) | Router setup, music, race, and what to do when something does not work |
| [User guide](docs/USER_GUIDE.md), [한국어](docs/USER_GUIDE.ko.md) | Riders with an iPhone or an Android phone |
| [Security](docs/SECURITY.md) | What protects the group, and what does not |
| [Working on a PC](docs/DEVELOPMENT.md) | Building, testing, and trying it without a router |
| [Progress](PROGRESS.md) | Decisions, test results and open tests |

## State

This is a hobby project in work. Voice, music and the router setup were tried with a Galaxy S24 Ultra and a real
GL-AR300M16-Ext. A long day on the slope, iPhones in the group and many kinds of headphones are not tested yet.

**Do not use it for emergencies.** Keep your phone charged, and know the number of the ski patrol.

## How it is built

| Folder | What is in it |
|---|---|
| `engine/` | Rust: voice, music, the hub with its web server, and the router control |
| `android/` | The Android app, Kotlin with Jetpack Compose |
| `web/` | The web page, TypeScript with React |
| `router/` | The shell scripts that the app puts on the router |
| `tools/` | Test servers in Docker, and the tool that makes the resort files |

The voice uses the protocol of [Mumble](https://www.mumble.info), so Mumble apps can join. The server on the router is
[uMurmur](https://github.com/umurmur/umurmur).

## License

[GPL 3.0](LICENSE). The resort files in `android/app/src/main/assets/resorts/` are made from OpenStreetMap,
© OpenStreetMap contributors, and are under the [ODbL](https://opendatacommons.org/licenses/odbl/1-0/). WiFiVC is not connected to GL.iNet, Mumble, YouTube or Spotify.
