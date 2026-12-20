package dev.wifivc.app.ui.ride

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

    @Test
    fun `the host plays and pauses for everybody`() {
        val playing = connected { copy(hub = hub(isMine = true, Role.HOST), player = player(PlayerStatus.PLAYING, queueItem(1UL, "Wind"))) }
        assertEquals(MusicBar.Host("Wind", playing = true), ui(playing).music)
        val paused = connected { copy(hub = hub(isMine = true, Role.HOST), player = player(PlayerStatus.PAUSED, queueItem(1UL, "Wind"))) }
        assertEquals(MusicBar.Host("Wind", playing = false), ui(paused).music)
        val idle = connected { copy(hub = hub(isMine = true, Role.HOST), player = null) }
        assertEquals(MusicBar.Host(null, playing = false), ui(idle).music)
    }

    @Test
    fun `a rider with a DJ switches music for their own ears`() {
        val dj = member("DJ_Mina", kind = MemberKind.DJ)
        val room = connected { copy(members = listOf(dj), hub = hub(), player = player(PlayerStatus.PLAYING, queueItem(1UL, "Wind"))) }
        assertEquals(MusicBar.Rider("Wind", on = true), ui(room).music)
        assertEquals(MusicBar.Rider("Wind", on = false), ui(room, settings.copy(musicOn = false)).music)
    }

    @Test
    fun `the host controls another app only when it tells what it plays`() {
        val known = connected { copy(hub = hub(isMine = true, Role.HOST), player = player(PlayerStatus.PLAYING, queueItem(1UL, "Wind")), app = otherApp()) }
        assertEquals(MusicBar.Host("Wind", playing = true), ui(known).music)
        assertEquals(MusicBar.OtherSound, ui(known.copy(player = player(item = null), app = otherApp(name = null, songs = 0))).music)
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
        assertEquals(listOf("Mina"), ui(room).riders.map { it.name })
    }

    @Test
    fun `phone values and the unread count go through`() {
        val result = ui(connected(), phone = PhoneView(signalDbm = -60, battery = 80), unread = 3)
        assertEquals(-60, result.signalDbm)
        assertEquals(80, result.battery)
        assertEquals(3, result.unread)
    }

    @Test
    fun `the host name comes from the hub`() {
        assertEquals("Mina", ui(connected { copy(hub = hub()) }).hostName)
        assertEquals(null, ui(connected()).hostName)
    }
}
