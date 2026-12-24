# PROGRESS

Spec: `android/PRODUCTION.md`. App name: **WiFiVC**, package `dev.wifivc.app`. The spec still says "SlopeTalk".

## Status

| Part | State |
|---|---|
| Voice engine (Rust) | done, tested against uMurmur and the big Mumble server |
| DJ music engine (Rust) | done, tested |
| Hub server (Rust) | done, tested |
| Web page (TypeScript) | done, tested in Chromium. Edge and Firefox show it. Safari is open |
| Router scripts and router control (Rust, shell) | done, tested on a stand-in. Jacob set up the real router with the app on 2026-12-21; its voice server and `slope.lan` answer |
| Android app (Kotlin) | done, tested on the emulator and on the S24 Ultra with the router Wi-Fi. The new screens, the race, the slope measurement and the new reconnect (2026-12-22) have only automated tests, see M-14 to M-19. The map, the resorts and the recognition of the run (2026-12-23) work on the emulator with made-up GPS, see M-20 to M-22 |
| Guides | done, the Korean needs a check by Jacob |
| Release build | builds and runs; the signature needs Jacob's keystore |
| Tests with the real phone, iPhones, earwear and router | S24 Ultra and router partly done (see "Tests for Jacob"). iPhones and earwear open |

## Decisions

- 2026-12-19: Android app only. An own iPhone app is for the future. iPhone riders talk in the existing Mumble app and use the web page for the channel view.
- 2026-12-19: Rust for the voice engine, music engine, hub, router control and test bot. Kotlin with Compose for the screens. TypeScript with React for the web page. This replaces Humla and the JVM hub of the spec.
- 2026-12-19: Jacob approved: Rust, Android SDK 36 and its command-line tools, Docker, and port 64738 in the Windows firewall.
- 2026-12-19: The landing page shows how to install and connect first. The voice password shows only after the PIN.
- 2026-12-19: The music app of the host phone is a second music source next to the folders (Jacob's request). Riders with the PIN may control the music, for both sources. The spec gives this only to the host. The host can turn it off, and the volume for everybody stays with the host. New player actions in the hub: `jump`, `shuffle`, `repeat`. New event: `app`.
- 2026-12-22: New home of the app (Jacob's choice): the bottom bar of design A with the colors of design C. Ride, Chat, Music, Me, and Host in its own color. Music buttons, the own music volume, mic, sound and the volume of each rider are on the Ride screen. To make room, two numbers of section 9.1 of the spec changed for this screen: the talk zone is 36% (at least 240 dp) and not 45% (280 dp), and the space between buttons is 10 dp and not 16 dp. Every button is still 72 dp or more. M-4 has to show if gloves can live with it.
- 2026-12-22: Arrival and race work with commands in the chat: `/go` and `/goal`, also `/출발` and `/도착`. Without the slash it is only chat. So iPhone riders in Mumble can take part. The hub measures the time. The speed is length divided by time, because Mumble cannot send a position. The flag "down" stays 15 minutes, a run without a goal is forgotten after 60 minutes, and the best run of each rider counts.
- 2026-12-22: After a lost connection the app tries for 5 minutes, then it rests. It goes on when the Wi-Fi comes back or when the rider touches the button. It compares the address of the phone with the address of the voice server to tell "other Wi-Fi". With the location permission it also compares the name of the Wi-Fi with the one it remembered after a good connection. Without the permission only the address counts, and with a server name in place of an address it cannot tell.
- 2026-12-22: The app may ask for the exact location (Jacob's request). It is for two things only: the name of the Wi-Fi, and the length of the slope for the host. It asks when somebody touches one of them, never at the start, and everything else works without it. Positions stay in the memory. Only the length is saved and shared. The name of the group's Wi-Fi is saved on the phone and is not in the diagnostics file.
- 2026-12-22: The length of the slope is the straight line between two GPS places, with the height difference. Each place is a weighted average of 10 s of standing still, with an error of 15 m or better. The error on the screen does not get smaller with more samples, because GPS errors of the same minute are alike.
- 2026-12-22: New order of the screens (Jacob's request). Ride has two views: riders, and controls. The Go button is only there during a race. Music has one button for the next step: Host DJ, then Play another app. It also has all music settings. Host has the channel page, router, race and riders. Me has the sound page, the profile and the app. Advanced settings are closed everywhere. The old menu and settings screens are gone.
- 2026-12-22: The DJ host has no music volume in the app. The volume for the group is fixed at 80%, and each rider has an own volume.
- 2026-12-22: The web page is the music dashboard first (Jacob's request). It opens with the song, the name and the PIN, and then goes to Music. The help for Mumble is under Voice. This replaces the install steps as the first thing on the page. The sign-in window of the phone keeps the session until it closes.
- 2026-12-22: Chat in the app and on the page: own messages on the right in the main color, the others on the left with a name. What somebody writes in Mumble and on the page under the same name is the same rider.
- 2026-12-22: Ride screen (Jacob's request): the channel name opens the list of voice channels, and one touch changes the channel. The controls have an icon button that is colored while they show. The button "I am down" is gone from the app and the page; race buttons only show during a race. `/goal` in the chat still sets the flag.
- 2026-12-22: The host can type the length of the slope in m, km or ft (10 m to 20 km), with or without marks: "1,250", "1.250" and "1.25 km". The app shows the metres before it saves.
- 2026-12-22: The host adds and removes voice channels, 1 to 8. The limit is in the router code (`good_channels`) and in the app.
- 2026-12-22: Chat history (Jacob's request): keep (as before), 24 hours, or this session only, and a button to clear it now. The hub deletes the messages on the phone and tells every page and app. With "this session only" a new session also starts empty when the app was killed. What Mumble shows on an iPhone cannot be deleted from here.
- 2026-12-22: The two fixed voice servers can have an own name. Without one they are "Router" (before: "Slope") and "Home test". "Me" and the server page also show the voice channel that the rider is in.
- 2026-12-22: Ride screen, second change (Jacob's request). It has one view. The riders are in the middle, my own name first, with bars that show who speaks and how loud. The talk zone is smaller: 24% of the screen, at least 168 dp (spec: 45%, 280 dp). Channels, music and race, one rider, or my own settings take its place for a moment. They close with a cross or after 15 seconds without a touch. To talk, the rider closes the panel first; the talk key always works. "Leave" is a red button at the top.
- 2026-12-22: All volumes go from 0 to 100. 100 is 4 times the normal loudness and 25 is normal. A limiter keeps loud voices clean. Older settings are changed to the new numbers once. The mic volume works after the "Just talk" limit, so it does not change when the mic opens.
- 2026-12-22: The join page only helps to set up the voice app. The dashboard opens in the browser. The page has the voice password only when the host turns the PIN off. For that the router needs two things: the signed-in app has said "no PIN", and the host page says it at this moment. The first alone could be old, and the second alone could come from anybody who takes the address of the host.
- 2026-12-22: Race: the host saves slopes with a name and a length and chooses one at the start. The chat says "rank" and "estimated speed".
- 2026-12-22: Exact numbers: slide, minus and plus, or type. The app has five sizes (80% to 120%). The tones for buttons and for "Just talk" can be turned off.
- 2026-12-22: Leaderboards (Jacob's request). The host resets the ranking and the race goes on. The old ones stay under "Earlier" for 24 hours, 20 at most, in `races.json` of the hub. The host can delete one for everybody. Every run is in a list, 200 at most. A rider saves a leaderboard with a title on the own phone (`boards.json`). Only the app shows all this, the page does not yet. Guests without the PIN get only the ranking of now.
- 2026-12-22: The Music tab looks like the player of YouTube Music or Spotify while that app plays: neutral surfaces, the color only as an accent, the cover on the phone that plays. The app is known by its name. The panel on the Ride screen always has the normal look (Jacob's request).
- 2026-12-22: The list in Android's own window for sharing cannot be changed by an app. So the Music tab has a button for each of the two apps. From Android 14 on, such a button asks only for the whole screen, without a list of apps, and the music app opens when the sound is on. The group then hears only this app.
- 2026-12-22: Music and race on the Ride screen share one box with a fixed height (58% of the screen).
- 2026-12-22: All chat commands go through one place in the hub, so they work from Mumble, the page and the app. The answers are cards: a title, then one fact in each line. They go to everybody. The same command twice within 3 s gets one answer, so two riders cannot skip two songs by accident.
- 2026-12-22: The host can record go, goal and cancel for a rider. The hub sends the start time once, and each device counts by itself. A muted rider never looks like talking.
- 2026-12-22: The web page is as high as the part of the screen that the keyboard leaves free. Only the lists scroll, so the text field stays.
- 2026-12-22: `/nextTrack` from Mumble needs no group PIN, because Mumble cannot send one. It only works while **Riders may control the music** is on, and nobody in Mumble counts as the host, whatever their name is.
- 2026-12-22: The player on the web page has the colors and the name of YouTube Music or Spotify while that app plays (Jacob's request), in both themes. Other apps keep the normal look. The colors are the same as in `MusicLook.kt`.
- 2026-12-22: The join prompt has no button for the dashboard any more, because it did nothing on a real phone. It has the address `http://slope.lan` and a copy button. In the mode "Show once", copying also lets the phone stay on the Wi-Fi. The router gets the new page after the next sign-in under **Router**.
- 2026-12-22: Chat in the app: the text field and the send button always have the same height, with a gap to the menu below.
- 2026-12-23: Slopes (Jacob's request, `docs/SLOPES.md`): a tab **Map**, a page to edit resorts and runs, and the GPS finds the run of the host in a race. The host can always choose or type the slope, and this wins. Northstar and Appalachian are in the app as examples. No cameras for now, and no GPS of friends.
- 2026-12-23: The exact location is now also for the map and for the recognition. As before: only after a touch, and only the name and the length leave the phone. The recognition is chosen for each race, and no setting keeps it on.
- 2026-12-23: Tried on the emulator with made-up GPS and a test voice server: a ride with the screen off was recognized on the way, a half ride and a ride on another run led to the right questions, and the slope was changed by hand. The panel of the Ride screen and the pocket lock now wait up to 1 minute for the first place, and do not come while somebody types.
- 2026-12-23: The length of a run from the map is the way along its line, and not the straight line. Lengths from the public map say "not checked".
- 2026-12-23 (Jacob's requests): An X next to **Goal** and `/cancel` throw the own run away, after a question. The notification always has the microphone and **Leave**, and the buttons for the music only while a song plays or waits. The map has a picture of the ground from USGS, which can be hidden. Own runs and saved slopes have a trash can in the lists.
- 2026-12-23: The DJ has a tile on the Ride screen (Jacob's request), always the second one. The host sets the volume for everybody there, the lower music while somebody talks, and the control by riders. Everybody else sets the music for their own ears. This replaces the fixed 80% of 2026-12-22; 80 is now only the start value.
- 2026-12-23: New resorts come in with the project skill `add-resort` (Jacob's choice): `tools/resorts/make.mjs` finds the place by name and builds one resort, and Claude compares it with the website of the resort. Tried with Sugar Mountain, NC, and taken out again. No lookup in the app for now. USA only, because the heights and pictures come from USGS.
- The app is built with SDK 36, because SDK 37 is not installed.
- The release is for 64-bit ARM phones only. That keeps the download at about 13 MB.

## Hardware

| Item | Value |
|---|---|
| Host phone | Galaxy S24 Ultra (SM-S928N), Android 17 |
| Router | GL-AR300M16-Ext: 650 MHz CPU, 128 MB RAM, 16 MB flash, 2.4 GHz only |
| Power | 10000 mAh battery |
| Riders | 3 to 4 iPhones |
| Router firmware version | firmware of GL.iNet (its admin page answers); the version number is not read yet |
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
10. **Setup with another server.** A server chosen under "More server settings" was lost in step 4 of the setup, and saving a server forgot its certificate. Both screens now start with what is saved.
11. **Music from another app.** The app takes the sound and, when the host gives the access to notifications, also the song, the playlist and the buttons.
    - YouTube Music 6.49 lets others record its sound. It shows its playlist, and it plays a chosen song although it does not announce that it can. Tested with files on the emulator.
    - YouTube Music 9.50 on the S24 Ultra, with a downloaded playlist and no internet: sound, song, position and the playlist (25 songs) reach the page. Pause, previous, next and choosing a song work from the page. Play from the page is not tried on the phone. YouTube Music writes in its log which app sent each command.
    - When one song is started alone, YouTube Music shares only that song and refuses "next" (error 11 in its log). The page still shows the button.
    - Spotify blocks the recording by its own choice, by reports ([source](https://github.com/timschneeb/RootlessJamesDSP)). On the S24, Spotify 9.2 does not opt out in its app settings and has no block for the whole app. A song can still block it. Not tried with sound yet. We do not work around a block. Other music apps are not tested.
    - Android has no smaller permission than the access to notifications. Our service leaves as soon as Android connects it, and Android 15 then shows all kinds of notifications as off. The access to the player stays.
    - We record no picture. On the S24 Ultra the phone was locked for 2 min 30 s and then for 3 min 24 s. Android shows that the recording did not stop, and Jacob heard the music the whole time. No test bot counted the packets during these locks.
12. **Router Wi-Fi without internet.** With mobile data on, Android 17 used another network than the router Wi-Fi as its main network, most likely mobile data. The app still reached the voice server and served its page over the router Wi-Fi, as designed.
13. **Position slider of the page.** While a song played, each update of the position threw away the rider's move, so most moves were lost. Fixed; a test covers it.
14. **Buttons of earwear.** While WiFiVC plays voice, Android gives it the media buttons of the phone. A button of the earwear may reach WiFiVC instead of the music app. Check with M-3.
15. **A new voice password** is used by the app at the next join, but the page hands it to riders at once. When the two differ, riders get "Wrong password". Seen when the password was changed by hand during a test.
16. **Join prompt on Android.** The router answered every name with `10.64.64.64`. Android has a rule that phone makers can turn on: a private address for the test page means "no internet", and no prompt opens (`NetworkMonitor.java`, `hasPrivateIpAddress`). The S24 Ultra showed no prompt. The address is now `192.0.2.1`, which is not private and does not exist on the internet. The app brings it to a router that is already set up at the next sign-in. The log of the S24 Ultra showed that rule at work. With the new address the prompt appears on it (2026-12-21).
17. **Channel names.** The host changes them under Router, Voice server. The top entry of the voice server is a heading that nobody can join. The app hides it while it is empty. A change restarts the voice server; Mumble on the iPhone does not come back by itself (from its source, not tested).
18. **The join page stayed at "No host yet".** The router asks the phone for `/api/hub` before it sends riders there. The page server never had this address, so the router took every host for gone. The stand-in had an own copy of the address, so its test passed. Now the page server has it, and a test reads the address from the router script and asks the real page server. The app also tells the router about the host right after a sign-in to the router, not only at the start of the host mode.

## Test results

All voices, songs and settings in these tests are generated test data.

### Automated tests

| Test | Result |
|---|---|
| Rust unit tests | 129 pass |
| Live voice tests (9) and room tests (11) against the test servers | pass. The song test failed 2 times in 20 runs, see below |
| Live router tests on the stand-in (6) | pass |
| App tests (576) and Android lint | pass |
| Web page tests (77) | pass; page is 94 KB compressed |
| Contrast in both themes | 7:1 or better |

The song test failed once because more than 0.3 s of a 60 s song was missing. A game started on the PC in the same minute, which is the likely cause. The other 13 runs passed, 6 of them on a quiet PC, each with no gap and no missed frame. On 2026-12-22 it failed again in the same place while other work ran on the PC, and then passed 5 times in a row alone. After the chat commands it failed 2 times in 3 runs, and the test with the low server limit once in 3, while the PC was 50 to 68% busy. Right after, the version before the change and the new one ran in turns: each test passed 3 of 3 times on both, without a gap.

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
| A-11 with YouTube Music | emulator | 12 s of a test song complete, no holes |
| A-11 with a fake music app | emulator | 30 s, no holes, 0 packets lost. In another recording the channel changes to the right song after `jump`, `next`, `previous` and is silent during `pause`, all pressed by a rider on the web page |
| A-11 with YouTube Music 9.50 | S24 Ultra, router Wi-Fi, voice server on the PC | about 1 hour of music to Mumble on the PC without a drop of the connection, and Jacob heard it. A 150 s count at the server: 6,341 packets, none lost |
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
| Playlist of YouTube Music (debug build) | title, artist, position and 3 songs show in the app. Pause, next, previous and choosing a song work from the app |
| Access to notifications is given later | the ride screen shows the song when the host comes back to the app |
| Download of the app from the page | needs the PIN; the file is the same as the installed one |
| Host stops and starts while a browser listens | the sound comes back by itself |

On the S24 Ultra, a guest got the song but no playlist from the hub over the router Wi-Fi.

Still to check for the new music part: the new cards in Korean on a screen, and the riders' control turned off on a real page. The automated tests cover the last one.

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
- [x] Capture from another app, without the app's own sound. A-11 on the emulator. With YouTube Music on the emulator. The host's own music app: M-11.
- [x] Song, playlist and buttons of the music app, also for riders. Engine: `riders_hear_and_control_the_music_app_of_the_host`. Hub: `members_control_the_other_app_only_when_they_may`. Open: the real phone (M-11).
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

Prepare the PC and the phone with "Try it at home without the router" in `docs/HOST_GUIDE.md`.

| Test | Do this | It is right when | Result |
|---|---|---|---|
| M-1 Talk both ways | Touch **Join** on the phone and in a second app (emulator or desktop Mumble). Talk on one, then on the other. | Both hear each other clearly. The name of the talker lights up. | |
| M-2 Pocket | Join, turn the screen off, put the phone in a pocket for 10 minutes. Let the other side talk every minute. Answer with the talk key. | Every sentence is heard, in both directions. Say if the voice comes later than with the screen on. | |
| M-3 Earwear | **Me**, **Sound and mic**: try **Earwear**, **Phone mic** and **Automatic**. In each one talk, listen, play music, use the talk key and the button of the earwear. | Each does what its text says. You hear the alert sounds. | |
| M-6 Music | **Music**, **Host DJ**, then **Music folders**, **Add a folder**. Play, pause, next, change the order. Let somebody talk during a song. | The music gets quieter while somebody talks and then comes back. No gaps. | |
| M-7 Web page | Open the page on the PC and on a second phone. Type the PIN. Chat, add a song, upload a song, touch **Listen**. | Both see the riders and who is talking. Chat arrives in the app and on the page. | |
| M-9 Korean | Change the language to Korean. Read every screen of the app, the web page and `docs/USER_GUIDE.ko.md`. | Every text sounds natural. Write down each one that does not. | |
| M-10 Plain Mumble | Join with Mumble on a PC, and with Mumble on an iPhone. | It hears voices and music, and sees the link to the page in the chat. It can mute the DJ. | |
| M-11 Another music app | Section 4 of the host guide, with your own music app and a downloaded playlist. Flight mode on, Wi-Fi on. Then use the buttons on the web page. Then lock the phone for 2 minutes. | The others hear the song, also with the locked phone. They do not hear their own voices again. The page shows the playlist and its buttons work. | ok with YouTube Music, 2026-12-21. Slider of the page fixed after this test. Spotify not tried |
| M-12 Battery | Charge to 100%. 1 hour as host with music, then 1 hour as rider. Screen off. | Host: less than 15% in the hour. Rider: less than 8%. | |

| M-14 New screens | On Ride touch the channel, the note, a rider and your own name. Look at the bars while somebody talks. Try rider volume 100 with music. Touch **Leave**. Then each tab at the bottom. Open and close the hidden parts. Start YouTube Music with its button in the tab Music, and lock the phone for 2 minutes. Mute one rider and mute yourself while you talk. Open the page on an iPhone, scroll the chat, and write with the keyboard open. | You find each thing without a search. Nothing is cut off. The music app opens by itself, the group hears it also with a locked phone, and the tab Music has its look. A muted rider is not green and has no bars. On the page the text field and the tabs stay in place. | |
| M-15 Race | Host: save a slope with 800 m and start a race on it. One rider uses the app, one the page, one the chat of Mumble. All write `/go`, then `/goal`, or touch the button. One writes a plain "go". One rides two times. Reset, race again, delete the old leaderboard, save the new one. End the race. Then touch a rider and record Go, Cancel, Go and Goal for them. Write `/rank`, `/help`, `/currentTrack`, `/nextTrack` in each of the three chats, and `/rank` also without a race. | The chat shows the rules, each time, the estimated speed and the rank, and the ranking at the end. The plain "go" does nothing. The Go button is only there during the race. Only a better time changes the ranking. The saved one is under Me. The time runs in the tile of the rider and stops at Goal. Each answer is easy to read in Mumble too. | |
| M-16 Reconnect | Turn off the router for 6 minutes, then on. Also join another Wi-Fi once. | "No Wi-Fi" or "Other Wi-Fi" on the button. The app joins by itself when the right Wi-Fi is back. | |
| M-17 Wi-Fi name | On Ride touch **Show the Wi-Fi name** and allow the location. Then join another Wi-Fi. | The name with a check, then "Wrong Wi-Fi" with the other name. | |
| M-18 One-touch DJ | **Music**, **Host DJ**, **Play another app**, **Open the music app**, start a playlist. | Music plays for the others. The right music app opens. | |

### Outside, with the router

| Test | Do this | It is right when | Result |
|---|---|---|---|
| M-13 Full run | Set up the router with `docs/HOST_GUIDE.md`, step by step. Then ride with everybody for 30 minutes. | Everybody can talk and hears the music. Nothing in the guide is wrong or missing. | |
| M-4 Gloves | With ski gloves, also with a wet screen: talk, **Silence**, **Hear again**, **Lock**, unlock, next song, volume. | Every button works at the first try. Snow on the screen presses nothing while it is locked. | |
| M-19 Length of the slope | Measure a slope two times. Compare with the slope map. | Both results are close to each other, within the error on the screen. Also write down how long the GPS took. | |
| M-20 Resorts | At home open **Map** and look at each run that you know, in both resorts. Compare names, difficulty and lengths with the map of the resort. | You find each run. Correct wrong lengths in the app and write them down. | |
| M-21 Find my run | Start a race with **Find my run by GPS**. Ride 5 different runs, 2 times each, with the phone in the pocket and the screen off. Write down the real run, and what the app said and when. | At least 9 of 10 are right at the goal, and no wrong run is set. The voice works all the time. | |
| M-22 Friends and choice | One friend in Mumble races with you on a found run. Then change the slope by hand during the race. | The friend sees the run in the chat, and both get a speed. Your choice stays. | |
| M-23 Cancel, notification, picture | On the S24 Ultra: start a run and throw it away with the X. Look at the notification with and without a song, and leave with it from the home screen. Look at the map with the picture in the sun. | No time in the ranking. **Leave** is there without opening the notification. The runs are easy to see on the picture. | |
| M-24 DJ tile | Play music as the host. On Ride touch the tile of the DJ and change the volume for everybody while a friend listens in Mumble and one on the page. | Both hear the change at once. After a new start of the app the number is the same. | |
| M-5 Bright light | Use the Snow theme in the sun. | You can read names and buttons without shade. | |
| M-8 Range | Walk away until the connection is lost. Come back. | The app warns before the loss, and joins again by itself within 5 seconds when the Wi-Fi is back. | |
| R-5 Join prompt, Android | Failed on the S24 Ultra with the old address. After the fix (finding 16): update the app, sign in to the router once, forget the Wi-Fi and join it again. | "Sign in" appears. One tap shows the group's page. | 2026-12-21, S24 Ultra, real router: the prompt appears. 2026-12-22: the page came, but it stayed at "No host yet" (finding 18). Then the dashboard button did nothing, so a copy button replaced it. Repeat with the new app: sign in to the router once, host, then join the Wi-Fi, copy the address and paste it in the browser. |
| R-6 Join prompt, iPhone | The same with an iPhone, with **Show once** and with **Show at every join**. | The page opens by itself. **Copy the address** says "Copied", and the address can be pasted in Safari. Mumble connects. Write down if mobile data still works. | |
| R-10 App from the page | On another Android phone open `slope.lan`, type the PIN, touch **Download the Android app**. | The app downloads, installs and joins. | |

R-1 to R-4 and R-7 to R-9 run again on the real router when it is here. Before the first change the app saves the old settings.

## Needs Jacob

1. A friend with an iPhone: does the old Mumble app start, and does "Connect in Mumble" work? Which iOS version?
2. Router firmware version (shown at `http://192.168.8.1`), and the router for the R-tests.
3. Earwear model.
4. The S24 Ultra for the M-tests that are still empty.
5. Keystore for the release build. Jacob makes it himself.
6. Check of the Korean texts.
7. Default of the join prompt: at every join, once, or off. The first setup now uses "once".
8. May a fixed uMurmur build be installed if the crash shows on the real router?
9. Wording of the license note next to the app download. Now: "Free software under GPL v3. Ask the host for the source code."
10. If you want Spotify: try it with M-11. It may stay silent by its own choice.
11. May the setup install the small router packages `uhttpd`, `px5g-mbedtls` and `iwinfo` if they are missing?
