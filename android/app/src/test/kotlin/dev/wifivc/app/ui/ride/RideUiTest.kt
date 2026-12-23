package dev.wifivc.app.ui.ride

import dev.wifivc.engine.model.RunState
import dev.wifivc.app.race
import dev.wifivc.app.network.problemFor
import dev.wifivc.app.network.WifiState
import dev.wifivc.app.network.NameHidden
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.network.WifiView
import dev.wifivc.app.network.wifiView
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.channel
import dev.wifivc.app.connected
import dev.wifivc.app.hub
import dev.wifivc.app.member
import dev.wifivc.app.otherApp
import dev.wifivc.app.player
import dev.wifivc.app.queueItem
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/** Runs on Robolectric, because the sound paths use Android classes. */
@RunWith(AndroidJUnit4::class)
class RideUiTest {
    private val settings = AppSettings()

    private fun ui(room: RoomState, settings: AppSettings = this.settings, phone: PhoneView = PhoneView(), unread: Int = 0) =
        rideUi(room, settings, AudioView(), phone, unread)

    // The word at the top

    @Test
    fun `each link gives its own status`() {
        assertEquals(RideStatus.Offline, ui(EMPTY_ROOM).status)
        assertEquals(RideStatus.Connecting, ui(EMPTY_ROOM.copy(link = Link.Connecting)).status)
        assertEquals(RideStatus.Lost, ui(EMPTY_ROOM.copy(link = Link.Waiting)).status)
        assertEquals(RideStatus.Failed, ui(EMPTY_ROOM.copy(link = Link.Failed(LinkProblem.WrongPassword))).status)
        assertEquals(RideStatus.Connected, ui(connected()).status)
    }

    @Test
    fun `a bad signal beats silence and silence beats a muted microphone`() {
        assertEquals(RideStatus.SignalEdge, ui(connected { copy(signal = SignalLevel.EDGE, deafened = true, muted = true) }).status)
        assertEquals(RideStatus.SignalWeak, ui(connected { copy(signal = SignalLevel.WEAK, muted = true) }).status)
        assertEquals(RideStatus.Silent, ui(connected { copy(deafened = true, muted = true) }).status)
        assertEquals(RideStatus.Muted, ui(connected { copy(muted = true) }).status)
    }

    @Test
    fun `good and unknown signals do not change the status`() {
        assertEquals(RideStatus.Connected, ui(connected { copy(signal = SignalLevel.GOOD) }).status)
        assertEquals(RideStatus.Connected, ui(connected { copy(signal = SignalLevel.UNKNOWN) }).status)
    }

    @Test
    fun `a link that is not up gives a status that cannot talk`() {
        assertFalse(ui(EMPTY_ROOM).isConnected)
        assertFalse(ui(EMPTY_ROOM.copy(link = Link.Waiting)).isConnected)
        assertTrue(ui(connected { copy(signal = SignalLevel.EDGE) }).isConnected)
        assertTrue(ui(connected { copy(muted = true) }).isConnected)
    }

    // The talk zone

    @Test
    fun `offline the zone joins the chosen server`() {
        val zone = ui(EMPTY_ROOM).zone
        assertEquals(Zone.Join(settings.server), zone)
    }

    @Test
    fun `connecting and waiting are both joining`() {
        assertEquals(Zone.Joining, ui(EMPTY_ROOM.copy(link = Link.Connecting)).zone)
        assertEquals(Zone.Joining, ui(EMPTY_ROOM.copy(link = Link.Waiting)).zone)
    }

    @Test
    fun `a failed join shows the problem`() {
        val zone = ui(EMPTY_ROOM.copy(link = Link.Failed(LinkProblem.NameInUse))).zone
        assertEquals(Zone.Trouble(LinkProblem.NameInUse), zone)
    }

    @Test
    fun `without the microphone the zone asks for it, also when muted`() {
        assertEquals(Zone.AllowMic, ui(connected(), phone = PhoneView(mayRecord = false)).zone)
        assertEquals(Zone.AllowMic, ui(connected { copy(muted = true) }, phone = PhoneView(mayRecord = false)).zone)
    }

    @Test
    fun `muted and deafened riders get the unmute zone`() {
        assertEquals(Zone.Muted(deafened = false), ui(connected { copy(muted = true) }).zone)
        assertEquals(Zone.Muted(deafened = true), ui(connected { copy(muted = true, deafened = true) }).zone)
    }

    @Test
    fun `the talk zone follows the mode and the air`() {
        for (mode in TalkMode.entries) {
            val chosen = settings.copy(talk = TalkChoice(mode = mode))
            assertEquals(Zone.Talk(mode, onAir = false), ui(connected(), chosen).zone)
            assertEquals(Zone.Talk(mode, onAir = true), ui(connected { copy(talking = true) }, chosen).zone)
        }
    }

    // The music bar

    @Test
    fun `without a host or a DJ there is no music`() {
        assertEquals(MusicBar.NoDj, ui(connected()).music)
        // Somebody who is not the DJ does not count.
        assertEquals(MusicBar.NoDj, ui(connected { copy(members = listOf(member("Mina"))) }).music)
    }

    private fun music(room: RoomState, chosen: AppSettings = settings) = ui(room, chosen).music as MusicBar.Music

    private val wind = player(PlayerStatus.PLAYING, queueItem(1UL, "Wind"))
    private val dj = member("DJ_Mina", kind = MemberKind.DJ)

    @Test
    fun `the host plays and pauses for everybody, and has the volume in the music app`() {
        val playing = connected { copy(hub = hub(isMine = true, Role.HOST), player = wind) }
        assertEquals(MusicBar.Music("Wind", "Band", MusicButtons.Player, playing = true, MusicBar.Order(shuffle = false, Repeat.OFF), volume = null, lengthMs = 180_000), music(playing))
        assertFalse(music(playing.copy(player = player(PlayerStatus.PAUSED, queueItem(1UL, "Wind")))).playing)
        assertEquals(MusicButtons.None, music(playing.copy(player = null)).buttons)
    }

    @Test
    fun `riders control the music only when they may`() {
        val room = connected { copy(members = listOf(dj), hub = hub(), player = wind) }
        assertEquals(MusicButtons.Player, music(room).buttons)
        assertEquals(MusicButtons.None, music(room.copy(hub = hub(ridersControl = false))).buttons)
        assertEquals(MusicButtons.None, music(room.copy(hub = hub(role = Role.GUEST))).buttons)
        assertEquals(MusicButtons.None, music(room.copy(hub = null)).buttons)
        val quiet = music(room, settings.copy(musicOn = false, musicVolume = 3))
        assertEquals(MusicBar.Volume(on = false, level = 3), quiet.volume)
    }

    @Test
    fun `the host controls another app only when it tells what it plays`() {
        val known = connected { copy(hub = hub(isMine = true, Role.HOST), player = wind, app = otherApp()) }
        assertEquals(MusicButtons.Player, music(known).buttons)
        assertEquals(MusicButtons.None, music(known.copy(player = player(item = null), app = otherApp(name = null, songs = 0))).buttons)
    }

    // The way down

    @Test
    fun `my own run needs a hub that lets me write`() {
        val me = member("me", id = "m:me", run = RunState.RUNNING, runSince = 5u)
        val room = connected { copy(members = listOf(me), hub = hub(), race = race("Powder", null, emptyList())) }
        assertEquals(RunUi(racing = true, state = RunState.RUNNING, since = 5), ui(room).run)
        assertEquals(RunUi(racing = false, state = RunState.RUNNING, since = 5), ui(room.copy(race = null)).run)
        assertEquals(null, ui(room.copy(hub = null)).run)
        assertEquals(null, ui(room.copy(hub = hub(role = Role.GUEST))).run)
    }

    // The Wi-Fi

    @Test
    fun `a missing or another Wi-Fi explains why it cannot connect`() {
        val none = PhoneView(wifi = WifiView(group = "Slope Wi-Fi", problem = WifiProblem.NoWifi))
        val waiting = EMPTY_ROOM.copy(link = Link.Waiting)
        assertEquals(Zone.WrongWifi(WifiProblem.NoWifi, "Slope Wi-Fi"), ui(waiting, phone = none).zone)
        assertEquals(Zone.WrongWifi(WifiProblem.NoWifi, "Slope Wi-Fi"), ui(waiting.copy(link = Link.Failed(LinkProblem.NoAnswer)), phone = none).zone)
        // Other problems are about the server, and a connection that works is never questioned.
        assertEquals(Zone.Trouble(LinkProblem.WrongPassword), ui(waiting.copy(link = Link.Failed(LinkProblem.WrongPassword)), phone = none).zone)
        assertEquals(Zone.Talk(TalkMode.HOLD, onAir = false), ui(connected(), phone = none).zone)
    }

    @Test
    fun `the addresses tell whether it is the Wi-Fi of the group`() {
        val wifi = WifiState("192.168.8.55", "192.168.8.1", 24)
        assertEquals(null, wifi.problemFor("192.168.8.1"))
        assertEquals(WifiProblem.OtherWifi, wifi.copy(address = "192.168.1.20").problemFor("192.168.8.1"))
        assertEquals(null, WifiState("10.0.3.7", null, 16).problemFor("10.0.200.1"))
        assertEquals(WifiProblem.NoWifi, null.problemFor("192.168.8.1"))
        // Nobody knows where a name leads, so there is no warning.
        assertEquals(null, wifi.problemFor("slope.lan"))
        assertEquals(null, wifi.problemFor("192.168.8.1.5"))
    }

    @Test
    fun `the names tell two routers with the same addresses apart`() {
        val state = WifiState("192.168.8.55", "192.168.8.1", 24)
        fun view(name: String?, group: String?, hidden: NameHidden? = null) = wifiView(state, name, "192.168.8.1", group, hidden)
        assertEquals(WifiProblem.OtherWifi, view("Cafe", "Group").problem)
        assertEquals(null, view("Group", "Group").problem)
        // The first time, or without the permission, only the address counts.
        assertEquals(null, view("Cafe", null).problem)
        assertEquals(null, view(null, "Group", NameHidden.NotAllowed).problem)
        assertEquals(NameHidden.NotAllowed, view(null, "Group", NameHidden.NotAllowed).hidden)
    }

    @Test
    fun `where the voice works, the Wi-Fi is right`() {
        val other = PhoneView(wifi = WifiView("Cafe", "Group", WifiProblem.OtherWifi))
        assertTrue(ui(connected(), phone = other).rightWifi)
        assertFalse(ui(EMPTY_ROOM, phone = other).rightWifi)
        assertTrue(ui(EMPTY_ROOM, phone = PhoneView(wifi = WifiView("Group", "Group"))).rightWifi)
        // Nobody knows yet.
        assertFalse(ui(EMPTY_ROOM, phone = PhoneView(wifi = WifiView("Cafe", null))).rightWifi)
    }

    // Riders and the rest

    @Test
    fun `only others in my channel are shown`() {
        val room = connected {
            copy(
                channels = listOf(channel(1u, "Slope"), channel(2u, "Lift")),
                members = listOf(
                    member("me", id = "m:me"),
                    member("Mina"),
                    member("Joon", channelId = 2u),
                    member("Nobody", channelId = null),
                    member("DJ_Mina", kind = MemberKind.DJ),
                    member("Web", kind = MemberKind.WEB, channelId = null),
                ),
            )
        }
        assertEquals(listOf("me", "Mina"), ui(room).riders.map { it.name })
        assertEquals(listOf("me", "DJ_Mina", "Mina"), ui(room).tiles.map { it.name })
    }

    @Test
    fun `the DJ has an own tile, and only the host gets its settings`() {
        val room = connected { copy(members = listOf(dj), hub = hub()) }
        assertEquals(dj, ui(room).dj)
        assertEquals(null, ui(room).djChoice)
        val elsewhere = room.copy(members = listOf(dj.copy(channelId = 2u)))
        assertEquals(null, ui(elsewhere).dj)
        val mine = ui(elsewhere.copy(hub = hub(isMine = true, Role.HOST)))
        assertEquals(dj.id, mine.dj?.id)
        assertEquals(settings.host, mine.djChoice)
        assertEquals(null, ui(connected()).dj)
    }

    @Test
    fun `phone values and the unread count go through`() {
        val result = ui(connected(), phone = PhoneView(signalDbm = -60), unread = 3)
        assertEquals(-60, result.signalDbm)
        assertEquals(3, result.unread)
    }

    @Test
    fun `the name of my channel is shown`() {
        assertEquals("Slope", ui(connected()).channel)
        assertEquals(null, ui(EMPTY_ROOM).channel)
    }
}
