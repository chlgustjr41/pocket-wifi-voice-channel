# Security

WiFiVC runs on a small Wi-Fi that has no internet. The people on it are friends. This page says what
protects the group, what does not, and why.

## Who may do what

| Who | How we know | May |
|---|---|---|
| Anybody in Wi-Fi range | - | See the name of the Wi-Fi |
| Guest | Has the Wi-Fi password | See the web page, the member list and the song |
| Member | Has the group PIN | Chat, add songs, vote, upload, listen, get the voice password. Control the music, if the host allows it |
| Voice user | Has the voice password | Talk and listen |
| Host | Is the app on the host phone | Control the music, remove people, change settings |
| Router | The host has typed the admin password | Change the Wi-Fi, the voice server and the join prompt |

The server checks the role on every request. The web page only hides what would be refused anyway.

## What protects the group

- **PIN.** 4 digits. 5 wrong PINs from one device block that device for 60 seconds.
- **Sessions.** 128 random bits. A new PIN ends all member sessions.
- **Limits.** Chat, votes, uploads, searches and downloads have a limit for each device.
- **The music app of the host.** Riders can send it only fixed commands: play, pause, next, previous, another
  position, and a song of the playlist that the app has shown. They never see anything else of the phone. The
  host can turn this off. Guests see only the song that plays, not the playlist.
- **Uploads.** Only real audio files, checked by their content. They have a size limit and a total limit.
  Files get a name from their content, so a file name can never choose a place on the disk.
- **Text from others** is always shown as text, never as a page or a command. Names have strict rules.
- **Identity of the host.** Each host phone has its own key. The app sends the PIN only to a host that has
  proved its key, or to one that the old host has named.
- **Voice server.** The app remembers its certificate. When it changes, also after a new address, the app warns
  before it sends the password.
- **Router.** The app remembers the key of the router and stops before it sends the password when the key
  has changed. It runs a fixed list of commands. Values never become part of a command. Nothing from the
  web page or from other riders can reach this part.
- **The router's own page** comes to the host phone through the same safe connection. Other apps on the phone
  cannot use this way: it asks for a new secret at each visit and closes with the page. The app opens no other
  page, and plain HTTP is off for every other address.
- **Passwords on the phone** are encrypted with a key that stays in the key chip of the phone. They are not
  in backups, logs or the diagnostics file.
- **Wi-Fi changes** go back by themselves when the host phone cannot come back within 90 seconds.

## What we accept, and why

1. **The web page uses plain HTTP.** A device without internet cannot get a certificate that browsers trust.
   So somebody who has the Wi-Fi password could read the PIN or the voice password on the air.
   Use a good Wi-Fi password, and do not use these passwords anywhere else.
2. **Names are not proof.** A web visitor can use the same name as somebody in the voice app. The list shows
   which one uses the web page. Somebody with the voice password can take the name of a person who is away.
3. **Handing over as the host gives the PIN away.** When you choose "Let them be the host", your app moves to
   that phone with the PIN. Do it only with somebody you know.
4. **Group PINs are in a private file of the app**, not in the key chip. Other apps cannot read it.
5. **The voice server on the router is old.** OpenWrt 22.03 has uMurmur 0.2.20. It can crash when several
   connections die at the same moment. The router starts it again after 1 second, and the app joins again by
   itself.
6. **The voice server file on the router holds the passwords as text.** Only the admin of the router can read
   it. Router backups hold them too, and stay inside the app.
7. **The join prompt answers every web address with the group's page.** It does so only for plain `http://`
   pages, and only while the router has no internet. Pages with `https://` simply do not open.
8. **The first visit counts.** The app cannot know the key of a router or the certificate of a voice server that
   it has never seen. It remembers what it sees first. Do the first setup at home, with nobody else on the Wi-Fi.
9. **"Open the channel page" gives the browser of the host phone the rights of the host.** The key for that is in
   the part of the address that browsers do not send, and the page removes it at once. It ends when hosting ends.
10. **The playlist of another music app needs the access to notifications.** Android has no smaller permission for
    this. The app tells Android to keep every kind of notification away from it, and disconnects as soon as
    Android has connected it. The host gives the access by hand, and can take it back in the settings of the phone.
    Without it the group still hears the music.

## Before a trip

- Choose a Wi-Fi password with 12 letters or more.
- Choose a new PIN when the group changes.
- Change the admin password of the router from its first value.
