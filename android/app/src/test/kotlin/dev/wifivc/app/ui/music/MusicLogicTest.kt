package dev.wifivc.app.ui.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.connected
import dev.wifivc.app.hub
import dev.wifivc.app.member
import dev.wifivc.app.player
import dev.wifivc.app.queueItem
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.HubView
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MusicLogicTest {
    @Test
    fun `nobody can play music without a hub or a DJ`() {
        assertFalse(musicUi(connected(), AppSettings(), 0, false, false, false).available)
        assertTrue(musicUi(connected { copy(hub = hub()) }, AppSettings(), 0, false, false, false).available)
        assertTrue(musicUi(connected { copy(members = listOf(member("DJ", kind = MemberKind.DJ))) }, AppSettings(), 0, false, false, false).available)
    }

    @Test
    fun `the player and the queue go into the screen`() {
        val room = connected {
            copy(
                hub = hub(isMine = true, Role.HOST),
                player = player(PlayerStatus.PAUSED, queueItem(1UL, "Wind"), volume = 70u, shuffle = true, repeat = Repeat.ALL, votes = 1u, needed = 3u),
                queue = listOf(queueItem(2UL, "Snow", "Ari")),
            )
        }
        val ui = musicUi(room, AppSettings(musicOn = false, musicLevel = 40), 5_000, voted = true, canCapture = true, appAllowed = true)
        assertTrue(ui.isHost)
        assertTrue(ui.isMember)
        assertEquals(PlayerStatus.PAUSED, ui.status)
        assertEquals("Wind", ui.now?.title)
        assertEquals(70, ui.volume)
        assertTrue(ui.shuffle)
        assertEquals(Repeat.ALL, ui.repeat)
        assertEquals(1, ui.votes)
        assertEquals(3, ui.votesNeeded)
        assertTrue(ui.voted)
        assertEquals(listOf(MusicRow(2UL, "Snow", "Band", "Ari", mine = false)), ui.queue)
        assertFalse(ui.musicOn)
        assertEquals(40, ui.musicLevel)
        assertTrue(ui.canCapture)
    }

    @Test
    fun `members control the music when the host lets them`() {
        fun mayControl(hub: HubView?) = musicUi(connected { copy(hub = hub) }, AppSettings(), 0, false, false, false).mayControl
        assertTrue(mayControl(hub(isMine = true, Role.HOST, ridersControl = false)))
        assertTrue(mayControl(hub(role = Role.MEMBER)))
        assertFalse(mayControl(hub(role = Role.MEMBER, ridersControl = false)))
        assertFalse(mayControl(hub(role = Role.GUEST)))
        assertFalse(mayControl(null))
    }

    @Test
    fun `a guest is not a member`() {
        assertFalse(musicUi(connected { copy(hub = hub(role = Role.GUEST)) }, AppSettings(), 0, false, false, false).isMember)
    }

    @Test
    fun `without a player the screen is idle and silent`() {
        val ui = musicUi(connected { copy(hub = hub()) }, AppSettings(), 0, false, false, false)
        assertEquals(PlayerStatus.IDLE, ui.status)
        assertNull(ui.now)
        assertEquals(0, ui.volume)
    }

    // Counting the position

    @Test
    fun `a playing song moves on with the clock`() {
        assertEquals(12_000, countedPosition(player(PlayerStatus.PLAYING, positionMs = 10_000UL), arrivedAt = 100, now = 2_100))
    }

    @Test
    fun `a paused song stays where it is`() {
        assertEquals(10_000, countedPosition(player(PlayerStatus.PAUSED, positionMs = 10_000UL), arrivedAt = 100, now = 9_100))
    }

    @Test
    fun `the position never goes past the end`() {
        assertEquals(180_000, countedPosition(player(PlayerStatus.PLAYING, positionMs = 179_000UL), arrivedAt = 0, now = 60_000))
    }

    @Test
    fun `no song has position zero`() {
        assertEquals(0, countedPosition(null, 0, 1_000))
        assertEquals(0, countedPosition(player(item = null), 0, 1_000))
    }

    @Test
    fun `the clock starts counting when a new player arrives`() {
        var time = 1_000L
        val clock = ProgressClock { time }
        val first = player(positionMs = 0UL)
        assertEquals(0, clock.positionMs(first))
        time = 3_000
        assertEquals(2_000, clock.positionMs(first))
        // A new answer from the host starts the count again.
        val second = player(positionMs = 30_000UL)
        assertEquals(30_000, clock.positionMs(second))
        time = 4_000
        assertEquals(31_000, clock.positionMs(second))
    }

    // Steps

    @Test
    fun `seeking stays inside the song`() {
        assertEquals(25_000, seekTarget(10_000, SEEK_MS, 180_000))
        assertEquals(0, seekTarget(5_000, -SEEK_MS, 180_000))
        assertEquals(180_000, seekTarget(175_000, SEEK_MS, 180_000))
        assertEquals(25_000, seekTarget(10_000, SEEK_MS, 0))
    }

    @Test
    fun `only my own songs are mine`() {
        val room = EMPTY_ROOM.copy(hub = hub(), queue = listOf(queueItem(1UL, addedBy = "1"), queueItem(2UL, addedBy = "2")))
        assertEquals(listOf(true, false), musicUi(room, AppSettings(), 0, voted = false, canCapture = false, appAllowed = true).queue.map { it.mine })
        assertEquals(listOf(false, false), musicUi(room.copy(hub = null), AppSettings(), 0, voted = false, canCapture = false, appAllowed = true).queue.map { it.mine })
    }

    @Test
    fun `a row moves one place but not out of the queue`() {
        assertEquals(1u, moveTarget(2, -1, 4))
        assertEquals(3u, moveTarget(2, 1, 4))
        assertNull(moveTarget(0, -1, 4))
        assertNull(moveTarget(3, 1, 4))
    }

    @Test
    fun `the clock text has minutes and two digits of seconds`() {
        assertEquals("0:00", clockText(0))
        assertEquals("3:05", clockText(185_000))
        assertEquals("61:01", clockText(3_661_000))
    }
}
