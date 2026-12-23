# WiFiVC: guide for the host

The host carries the router and the phone that plays the music. Riders read [USER_GUIDE.md](USER_GUIDE.md).

## 1. Set up the router (once, at home)

You need the GL-AR300M16-Ext router, a USB battery, and a cable to your home router.

1. Connect the **WAN** port of the router to your home router. Power it on and wait 2 minutes.
2. Join the Wi-Fi that is printed on the router. Open `http://192.168.8.1` and choose an admin password.
   Write down the firmware version that the page shows.
3. Install WiFiVC on your phone and go through its 6 steps.
4. Open **Me**, **Become the host**, **Router**. Sign in with the admin password. It stays encrypted on this phone.
5. Tap **Set up the router**, then **Start the setup**. The app does five things, and you can run them again at any time:
   1. Saves the old settings on this phone
   2. Adds the WiFiVC files
   3. Installs the voice server
   4. Starts the voice server
   5. Turns on the join prompt
6. Tap **Choose the Wi-Fi name**. Use a password with 12 letters or more.
   Your phone must come back through the new Wi-Fi within 90 seconds. If not, the old settings return.

The app puts the voice password on your phone by itself.

## 2. Before a trip

- [ ] Phone, router and battery are charged. The router needs less than 2 W.
- [ ] Your playlist is downloaded in your music app, or your songs are files in one folder on the phone.
- [ ] You have tried the music at home with flight mode and Wi-Fi on. See section 4.
- [ ] iPhone riders have installed **Mumble**. They cannot do it on the slope.
- [ ] Riders know the Wi-Fi name, its password and the PIN.

## 3. On the slope

1. Power on the router. Wait 1 to 2 minutes.
2. Join its Wi-Fi with your phone. If Android says that there is no internet, choose to stay connected.
3. Open WiFiVC and touch **Join**.
4. Open **Music** and touch **Host DJ**. Your phone is now the host and the DJ. If you never chose a group PIN, the app makes one.
5. Touch **Play another app** and start your playlist. See section 4.
6. Open **Host**. Others scan the QR code there, or open `slope.lan`. The group PIN is next to the code. Touch the code to make it bigger.

The top of the Ride screen shows the name of your Wi-Fi, and whether it is the Wi-Fi of the group. Touch it once to allow
the location. Android tells an app the Wi-Fi name only with this permission.

Carry the router high and outside the bag if you can. Your body and other people make the signal weaker.

## 4. Music

There are two ways, and you can change between them at any time.

### A playlist of your music app

The group hears what the app plays, also without internet when the playlist is downloaded.

1. **Music**, **Host DJ**, **Play another app**, then **YouTube Music**, **Spotify** or **Other**. The first two only show when
   they are on the phone. Android asks for the microphone the first time, and for a recording every time. If it asks what to share,
   choose the whole screen. WiFiVC takes only the sound, never the picture. After that, YouTube Music or Spotify opens by itself.
   With these two buttons the group hears only that app. With **Other** it hears every app that plays media or a game.
2. Touch **Allow access** and turn on **WiFiVC**. Only the first time. Then you and the riders see the songs and
   can control them. Without it the group only hears the music.
   If Android says "Restricted setting": open the app info of WiFiVC, touch the three dots, then
   **Allow restricted settings**, and try again.
3. Start the playlist in the music app. The tab **Music** then looks like the player of YouTube Music or Spotify.

| Music app | What we know |
|---|---|
| YouTube Music | Works on a Galaxy S24 Ultra with a downloaded playlist and no internet: sound, title, playlist, pause, next, previous and choosing a song. Start the whole playlist: for one song alone, YouTube Music has no next song. |
| Spotify | By reports it does not let other apps record its sound. Then nobody hears it. Try it at home first. |
| Others | Not tested. Try yours at home with a second device. |

### Songs that are files on your phone

1. **Music**, **Music settings**, **Music folders**, **Add a folder**. Choose the folder with your songs. Only the first time.
2. **Music**, **Add songs**.

To change the order or remove a song, touch the song. Its buttons open below it. Riders with the PIN can add and upload songs.

### Who controls the music

You control it on the Ride screen, in the notification, or in **Music**. Riders with the PIN can also
play, pause, go to the next song and choose a song, in the app and on the channel page.

The notification has the buttons for the music only while a song plays or waits. The microphone and **Leave** (the door) are always
there. When the host leaves, the page and the music stop for everybody.

To keep the music to yourself, turn off **Music**, **Riders may control the music**. Riders can
then only vote to skip a song. Quieter music while somebody talks is in the same place.

On the Ride screen touch the tile of the DJ, next to your own. There you set the **Music volume for everybody**, from 0 to 100, how much
the music goes down while somebody talks, and if riders may control it. The app keeps these settings. Each rider can also set the
music for their own ears, by touching the same tile.

## 5. People

- **Riders** shows everybody with battery and signal.
- To remove a person, touch them and then **Remove**. This needs the admin password of the
  voice server. The app knows it when it has set up the router itself.
- Touch **Host**, **Group PIN**, **New PIN** when the group changes. Everybody then needs the new PIN.
- You can turn off **Ask for a PIN** in the same place. Then everybody on your Wi-Fi can chat and choose music, and the
  join page shows the voice password to everybody on the Wi-Fi. Do this only if you trust everybody who has the Wi-Fi password.

### Chat history

Open **Host**, **Chat history**:

| Choice | What it does |
|---|---|
| Keep | The chat stays until you clear it. |
| 24 hours | Every message is deleted after a day. Older messages go as soon as you choose this. |
| This session only | The chat is deleted when you stop hosting. |

**Clear the chat now** deletes everything at once, on your phone, on the page and in the WiFiVC app of the riders. You
cannot undo it. The Mumble app keeps its own copy on each iPhone; WiFiVC cannot delete that.

### Race

1. For a resort in the tab **Map** you need no preparation, see "Slope map" below. For other slopes, save them once: open
   **Host**, **Race**. Type a name and the length from the slope map, in m, km or ft. Or measure the length: stand still at the start and touch **I am at the start**. Ride down, stand still at the
   finish and touch **I am at the finish**. Each takes about 10 seconds with a good signal, and up to 4 minutes without
   one. Then touch **Save the slope**.
2. Touch **Start a race**, there or on the Ride screen (the note, then **Race**), and say on which slope:
   - **Find my run by GPS:** the race starts at once. Ride with **Go** and **Goal**, and the app names the run on the way or at
     the goal. When it is not sure, it asks you at the bottom.
   - **Runs that begin near you**, **Choose on the map**, or one of your saved slopes.
   - **Type the slope:** a name and a length, for this race only.

   Your own choice always wins, and it turns the GPS off for this race. During the race touch the name of the slope to change it:
   the times stay, and the speeds are calculated again. The rules and the length appear in the chat. Without a length there is no speed.
3. Each rider writes `/go` at the start and `/goal` at the bottom, or uses the button in the app or on the page.
   In Mumble they write it in the channel chat. The slash is important: a plain "go" is only chat.
   After a wrong start, touch the X next to **Goal** or write `/cancel`: the run gets no time.
   You can also record for a rider: on the Ride screen touch their name, then **Go**, and **Goal** when they are down. **Cancel**
   throws the run away. The time runs in the tile of each rider who is on the way.
4. The chat shows the time, the estimated speed and the rank. Each rider can try again as often as they like: only a better
   time replaces the old one. **All runs** shows every try.
5. **Reset** begins an empty ranking on the same slope. The old one moves to **Earlier**. There you can open it, save it, or
   delete it if it was a mistake.
6. **Save** keeps a leaderboard on this phone with a title. You find it under **Me**, **Saved leaderboards**.
7. **End** stops the race after a question. The chat shows the final ranking, and the leaderboard moves to **Earlier**.

**Earlier** keeps the last 20 leaderboards for 24 hours, also when the app closes. Save what you want to keep longer.

Your phone measures the time when the command arrives. So a rider who is out of range at the start or at the bottom gets
no exact time. The speed is an estimate: length divided by time.

A length that you measure in **Host**, **Race** is a straight line through the air, with the height difference in it. Curves are not in it, so the real way
is longer. The app shows how many metres the length can be wrong. It uses GPS only while you measure. It keeps the two
places only until the app closes, and it saves only the name and the length.

### Slope map

1. Open **Map** and choose the resort. Northstar (CA) and Appalachian Ski Mtn (NC) are there as examples.
2. Touch a run on the map or in the list. You see its difficulty, length, height difference and steepness. **Race on this
   run** starts a race there.
3. Touch the button with the target to see where you are. Then the nearest runs are first in the list.
4. Behind the runs is a picture of the ground in summer. The button with the layers hides it. Resorts that you add have no picture.

To change a resort, touch the gear, or open **Host**, **Resorts and runs**. There you can change names, the location, the
difficulty and the length, and add or delete runs and resorts. Your own runs are at the top under **My runs**, each with a trash can.
Slopes that you saved for a race are in **Resorts and runs** too. For a run of your own, stand at its top and at its bottom and touch
the two buttons, so that the GPS can find it later.

The lengths come from a public map, and nobody has checked them. Compare them with the slope map of the resort. The ones of
Appalachian are probably too short. Your phone keeps your position to itself: the group sees only the name and the length of the run.
The map does not show which runs are open.

## 6. Another host

If another phone becomes the host, your app asks you. **Hand over to …** stops your music and sends the group to that
phone. It also gives that phone's page your PIN, so do it only with somebody you know.

### Voice channels

Open **Router**, **Voice server**, **Voice channels**. Change the names, add or remove channels (1 to 8) and touch
**Save**. Everybody starts in channel 1. Saving cuts off the voice for some seconds. Android riders come back by
themselves. iPhone riders have to connect again in Mumble, so do it before you ride.

## 7. The join prompt

Under **Router**, **Join prompt**:

| Setting | What riders see |
|---|---|
| Show once | The page opens once. It does not open again for 12 hours after **Stay on this Wi-Fi**, also when you forget the Wi-Fi. After that the phone treats the Wi-Fi as normal. Good for iPhones. |
| Show at every join | The page opens each time. Other apps keep their mobile data. iPhones may complain or leave the Wi-Fi. |
| Off | Nothing opens. Riders open `slope.lan` by themselves. |

The page helps to set up the voice app: the address, the port, and what to do when it does not connect. For the dashboard
it has the button **Copy the address**. Riders close the page, open their browser and paste. The page itself cannot open
the browser on every phone. With **Show once**, copying also does the same as **Stay on this Wi-Fi**.

The dashboard works while you host. Before that the page says **No host yet**. It looks again
every 5 seconds and changes by itself. For this the app needs the router password: sign in once under **Router**. If
**Host** says that `slope.lan` does not lead here yet, do that.

The page never shows the voice password while the group has a PIN. Riders see it on the dashboard, under **Voice**.

The prompt turns itself off while the router has internet.

On Android it can be a notification, **Sign in to Wi-Fi network**, and not a window. If it does not come: update
WiFiVC, sign in to the router once under **Router**, then leave the Wi-Fi and join it again. The update makes the
prompt work on phones that did not show it before. After **Stay on this Wi-Fi**, Android can say "limited connection". That is
normal, because there is no internet.

**Full admin page** opens the router's own page inside the app, for everything that WiFiVC does not show.

## 8. When something does not work

| Problem | Try this |
|---|---|
| The voice server does not run | **Router**, **Voice server**, **Restart the voice server** |
| "This is a different router" | Did you reset the router? Then choose **It is my router**. If not, check which Wi-Fi your phone is on. |
| You changed the Wi-Fi and cannot come back | Wait 2 minutes. The old settings return. |
| The router does not react | Turn it off and on. Wait 2 minutes. |
| "Other Wi-Fi" on the big button | The phone is on another Wi-Fi. Touch the button and choose the Wi-Fi of the group. |
| Mumble or Mumla stays on "Connecting" | Turn mobile data off, only while joining. Turn VPNs off. |
| Nothing helps | Hold the reset button of the router for 10 seconds. Then run step 1 again, or **Backup**, **Restore**. |
| Nobody hears your music app | Does it play on the phone? Try YouTube Music to compare. Some apps do not let others record their sound. |
| The songs of your music app do not show | **Music**, **Allow access**. Then start the song again. |
| Music has gaps | Use a lower **Music quality** under **Music**, **Advanced**. Go closer to the riders. |

To get help, open **Me**, **Advanced**, **Diagnostics**, **Save as a file**. The file has no passwords.

## Try it at home without the router

At home the PC does the work of the router: it runs the voice server. The phone is the host, as on the slope.
The PC is also the second rider. For work on the code itself, read [DEVELOPMENT.md](DEVELOPMENT.md).

| Device | Job |
|---|---|
| PC | Voice server (Docker), second rider (Mumble), web page (browser) |
| Phone | WiFiVC app, host, music |

Phone and PC must be on the same home network. Do not use a guest Wi-Fi. Run all commands in the project folder.

### PC

1. Turn off every VPN on the PC. It can block the phone.
2. Start Docker Desktop. Then start the voice server:
   `docker compose -f tools/test-server/compose.yaml up -d umurmur`
3. Windows must allow port 64738 for TCP and UDP from other devices.
4. Find the address of the PC: run `ipconfig` and take the IPv4 address of the home network, for example `192.168.1.20`.
5. Install Mumble: `winget install --id Mumble.Mumble.Client -e`

### Phone (Samsung Galaxy)

1. **Settings**, **About phone**, **Software information**: touch **Build number** 7 times.
2. **Settings**, **Developer options**: turn on **USB debugging**. If it is blocked, turn off
   **Settings**, **Security and privacy**, **Auto Blocker** for the test.
3. Connect the cable. Allow the PC on the phone. Then on the PC, in PowerShell:
   `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r android\app\build\outputs\apk\debug\app-debug.apk`
4. Turn off every VPN on the phone and join the home Wi-Fi.
5. Open WiFiVC and go through the setup. Step 4 is different at home:
   1. Touch **More server settings**, then **Home test**.
   2. Type the address of the PC and the password `test-voice`. It is only for this test server.
   3. Touch **Save**, then **Back**, then **Next**.
6. After the setup touch **Join**. You see **Connected**.

### Talk

1. Use a headset on the PC. Without it you hear an echo.
2. Open Mumble on the PC. Add a server: address `127.0.0.1`, port `64738`, any name, password `test-voice`.
   Accept the certificate.
3. Hold the big button on the phone and talk. Then talk on the PC.

### Host

1. On the phone: **Music**, **Host DJ**.
2. Start the music with section 4: your music app, or a folder with songs.
3. On the PC open the address that the phone shows on the **Host** tab. Type a name and the PIN.
4. Touch **Listen here**. Then open **Music** on the page: pause, go to the next song, choose a song of the playlist.
5. Lock the phone for 2 minutes. The PC must still hear the music.

### When something does not work

| Problem | Try this |
|---|---|
| The phone stays on "Joining…" | VPN off on both. Same Wi-Fi. Is the address of the PC still the same? |
| "Wrong password" | The password of the test server is `test-voice`. |
| "This may be a false server" | Only if you have built the test server again: **The router is new, trust it**. |
| The PC cannot open the page | Type `http://` in front. VPN off. The app must still say **You are the host**. |
| The PC does not find the phone by cable | Copy `app-debug.apk` to the phone and open it there in **My Files**. |

When you finish: `docker compose -f tools/test-server/compose.yaml stop`, and turn **Auto Blocker** on again.
On the slope change back: **Me**, **Voice server**, **Router**, **Save**.
