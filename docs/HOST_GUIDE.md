# WiFiVC: guide for the host

The host carries the router and the phone that plays the music. Riders read [USER_GUIDE.md](USER_GUIDE.md).

## 1. Set up the router (once, at home)

You need the GL-AR300M16-Ext router, a USB battery, and a cable to your home router.

1. Connect the **WAN** port of the router to your home router. Power it on and wait 2 minutes.
2. Join the Wi-Fi that is printed on the router. Open `http://192.168.8.1` and choose an admin password.
   Write down the firmware version that the page shows.
3. Install WiFiVC on your phone and go through its 6 steps.
4. Open **Menu**, **Host**, **Router**. Sign in with the admin password. It stays encrypted on this phone.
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
- [ ] Your music is in one folder on the phone.
- [ ] iPhone riders have installed **Mumble**. They cannot do it on the slope.
- [ ] Riders know the Wi-Fi name, its password and the PIN.

## 3. On the slope

1. Power on the router. Wait 1 to 2 minutes.
2. Join its Wi-Fi with your phone. If Android says that there is no internet, choose to stay connected.
3. Open WiFiVC and touch **Join**.
4. Open **Menu**, **Host**. Choose the **Group PIN** and touch **Become the host**.
5. Touch **Add a folder** and choose the folder with your songs. Only the first time.
6. Others scan the QR code on this screen, or open `slope.lan`.

Carry the router high and outside the bag if you can. Your body and other people make the signal weaker.

## 4. Music

| To do this | Touch |
|---|---|
| Play, pause, next | The Ride screen, the notification, or **Menu**, **Music** |
| Choose songs | **Add songs** |
| Change the order | **Up** and **Down** next to a song |
| Music from another app | **Play another app**. Android asks for the microphone the first time, and for a recording every time. Choose the app or the whole screen. Some apps do not allow it, and then nobody hears them. |
| Quieter music while somebody talks | **Host**, **Host settings** |

Riders with the PIN can add songs, upload songs and vote to skip. A song is skipped when enough riders vote.

## 5. People

- **Riders** shows everybody with battery and signal.
- To remove a person, touch them and then **Remove from the channel**. This needs the admin password of the
  voice server. The app knows it when it has set up the router itself.
- Touch **New PIN** when the group changes. Everybody then needs the new PIN.

## 6. Another host

If another phone becomes the host, your app asks you. **Hand over to …** stops your music and sends the group to that
phone. It also gives that phone's page your PIN, so do it only with somebody you know.

## 7. The join prompt

Under **Router**, **Join prompt**:

| Setting | What riders see |
|---|---|
| Show once | The page opens once. After **Continue** the phone treats the Wi-Fi as normal. Good for iPhones. |
| Show at every join | The page opens each time. Other apps keep their mobile data. iPhones may complain or leave the Wi-Fi. |
| Off | Nothing opens. Riders open `slope.lan` by themselves. |

The prompt turns itself off while the router has internet.

**Full admin page** opens the router's own page inside the app, for everything that WiFiVC does not show.

## 8. When something does not work

| Problem | Try this |
|---|---|
| The voice server does not run | **Router**, **Voice server**, **Restart the voice server** |
| "This is a different router" | Did you reset the router? Then choose **It is my router**. If not, check which Wi-Fi your phone is on. |
| You changed the Wi-Fi and cannot come back | Wait 2 minutes. The old settings return. |
| The router does not react | Turn it off and on. Wait 2 minutes. |
| Nothing helps | Hold the reset button of the router for 10 seconds. Then run step 1 again, or **Backup**, **Restore**. |
| Music has gaps | Use a lower **Music quality** in the host settings. Go closer to the riders. |

To get help, open **Settings**, **Diagnostics**, **Save as a file**. The file has no passwords.

## Try it at home without the router

`tools/test-server` runs the same voice server on a PC with Docker. Phones must be on the same Wi-Fi as the PC,
and Windows must allow port 64738. In the app, choose the server **Home test** and type the address of the PC.
