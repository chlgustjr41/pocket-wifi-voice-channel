# WiFiVC: guide for riders

WiFiVC lets your group talk on the slope without internet. A small router in the host's bag makes the Wi-Fi.
한국어: [USER_GUIDE.ko.md](USER_GUIDE.ko.md)

## What you need from the host

- The Wi-Fi name and its password
- The group PIN (4 digits), if the host uses one

## iPhone

### At home, before the trip

The Wi-Fi on the slope has no internet, so install the voice app before you go.

1. Open the App Store and install **Mumble** (by Mikkel Krautz). It is free.
2. Open it once and allow the microphone.

### On the slope

1. Join the group's Wi-Fi. A page opens by itself. It shows how to set up the voice app.
2. Tap **Copy the address**. Then tap **Done**, open **Safari** and paste it. You can also type `slope.lan`.
3. Type your name, and the group PIN if it asks. Tap **Join**. The music page opens. Your name is at the top.
4. Tap **Connect**, then **Connect in Mumble**. Later you find this under **Voice**. If nothing happens, type the values from the page into Mumble: **Favourite Servers**, then **+**. The user name is your choice.
5. Accept the certificate when Mumble asks.

**Mumble stays on "Connecting"?** Turn mobile data off, only while you join. You can turn it on again when you are connected.

Keep the page in Safari to control the music, to chat and to see who is online. You talk in Mumble.

### Music

Open **Music** on the page. You see the song and the playlist of the host. While YouTube Music or Spotify plays, the player has its name and its colors. If the host allows it, you can pause,
go to the next song and choose a song. This changes the music for everybody. If not, you can vote to skip.

## Android

You need Android 8 or newer, on a phone with a 64-bit ARM processor. Almost every phone since 2018 has one.

1. Join the group's Wi-Fi. Tap **Sign in** if your phone shows it.
2. Tap **Copy the address**, open your browser and paste it, or type `slope.lan`. Type your name, and the group PIN if it asks.
3. Open **Voice** and tap **Download the Android app**. If the button is missing, the host has turned it off.
4. Open the file. If your phone asks, allow installs from this browser.
5. Open WiFiVC and follow the 6 steps. The voice password is on the web page, under **Voice**.

You can also use another Mumble app for Android, for example Mumla.

## Ride with the Android app

| Do this | And this happens |
|---|---|
| Hold the big button | You talk. Let go to stop. |
| Hold the talk key (a volume key) | The same, also with the screen off. Choose the key in **Me**, **Sound and mic**. |
| Look at the riders | You are the first. The bars show who speaks and how loud. |
| Touch your own name | You change how loud the others hear you. The buttons for mic, sound and earwear are here too. |
| Touch a rider | You change how loud you hear this rider. Nobody else hears the change. |
| Touch the DJ, next to your name | You change how loud the music is for you. The host changes it for everybody. |
| Touch the name of the channel | You see all voice channels. Touch one to go there. |
| Touch the note | You control the music and its volume for you, see the next songs, and see the race. |
| Touch **Lock** | Snow and sleeves cannot press buttons. Hold **Hold 2 s to unlock** to open. |
| Touch the red **Leave** | You leave the voice channel. |
| Touch the bar at the bottom | **Ride**, **Chat**, **Music**, **Map** and **Me** (sound, volume of each rider, name, theme). Hosts also have **Host**. |

Names, channels and music open in the place of the talk button. Close them with the cross, or wait 15 seconds.

Volumes go from 0 to 100. 25 is normal, 100 is the loudest. Use minus and plus, slide on the number, or touch the
number to type it.

Under **Me**, **Sound and mic** you choose how you talk:

- **Hold to talk**: you talk while you touch the button.
- **Toggle to talk**: one touch starts, the next one stops.
- **Just talk**: your mic opens when you speak louder than a limit. Change the limit under **Advanced**.

**Sound effects** on the same page turns off the tone of the buttons, or the tone when **Just talk** opens the mic.
**Me**, **Button and text size** makes the whole app smaller or bigger.

### Race

When the host starts a race, a **Go** button appears above the talk button. Touch it at the start and touch **Goal** at the bottom. The X next to it throws the run away. The chat
shows your time, your rank and your estimated speed. On an iPhone use the same buttons on the page, or write `/go` and `/goal` in the chat. The slash is important.

Try again as often as you like: only a better time replaces your old one. In the app, touch the note, then **Race**, to see the ranking,
all runs and the earlier leaderboards. **Save** keeps a leaderboard on your phone, under **Me**, **Saved leaderboards**.

The host can record **Go** and **Goal** for you. While somebody is on the way, their time runs next to their name.

### Slope map

The tab **Map** shows the runs of a resort, also without internet: choose the resort, then touch a run. The button with the target
shows where you are and puts the nearest runs first. Only your phone knows your position. The map does not show which runs are open.

### Commands in the chat

They work in the app, on the page and in the chat of Mumble. Everybody sees the answer.

| Write | What happens |
|---|---|
| `/go`, `/goal` | You start, you are down. Only during a race. |
| `/cancel` | Your run gets no time. |
| `/rank` | The ranking of the race. |
| `/currentTrack` | The song that plays now. |
| `/nextTrack` | Skips the song. Only when the host lets riders control the music. |
| `/help` | This list. |

With gloves, turn on the touch sensitivity setting of your phone. On a Galaxy it is under Settings, Display.

### Sound with earwear

Open **Me**, then **Sound and mic**.

- **Earwear**: you talk and listen with the earwear. Music sounds like a phone call.
- **Phone mic**: music sounds best. Keep the phone in a chest pocket.
- **Auto**: good sound, and the earwear microphone only while you talk. Starting to talk takes a moment.

### What the app tells you

| You hear or see | Do this |
|---|---|
| Wrong Wi-Fi, with a name | Your phone is on that Wi-Fi. Touch the big button and choose the Wi-Fi of the group. |
| **Show the Wi-Fi name** | Touch it and allow the location. Android needs this for the name. It is not needed to talk. |
| Weak signal | Go closer to the host. The router is in the host's bag. |
| Connection lost | Nothing. The app tries for 5 minutes, and again when the Wi-Fi is back. |
| No answer | The app tried for 5 minutes. Touch the big button to try again. |
| No Wi-Fi, or Other Wi-Fi | Touch the big button and choose the Wi-Fi of the group. |
| "… may be out of range" | Wait for that rider. |

## The page that opens when you join the Wi-Fi

Phones look for a sign-in page on every new Wi-Fi. The router uses this to show you the group's page. It
does not read what you do on the internet, and pages with `https://` are never changed.

After **Stay on this Wi-Fi** your phone treats this Wi-Fi as normal. Some phones then stop using mobile data until you
leave the Wi-Fi.

## When something does not work

| Problem | Try this |
|---|---|
| `slope.lan` does not open | Type `http://slope.lan` with `http://` in front. Turn off VPN and "Private Relay" for this Wi-Fi. |
| Mumble or Mumla stays on "Connecting" | Turn mobile data off, only while you join the voice channel. Turn your VPN off. |
| The page says that no host is online | The host has to start the host mode. Then the page changes by itself. You can still talk. |
| Android says that the app was not installed | The phone is too old for it. Use Mumla and the web page. |
| Wrong PIN | Ask the host. After 5 wrong tries, wait a minute. |
| Name already in use | Wait 15 seconds, or choose another name. |
| No sound in the browser on an iPhone | Turn off the silent switch. |
| No one hears you | Is your microphone off? In the app, touch the big button once. In Mumble, look at the mute button. |
| Out of range often | Trees, people and the bag all make the signal weaker. Ask the host to carry the router high. |
