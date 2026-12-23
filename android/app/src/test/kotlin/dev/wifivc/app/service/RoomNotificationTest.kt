package dev.wifivc.app.service

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.wifivc.app.R
import dev.wifivc.app.hub
import dev.wifivc.app.member
import dev.wifivc.app.otherApp
import dev.wifivc.app.player
import dev.wifivc.app.queueItem
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomNotificationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dj = member("DJ", kind = MemberKind.DJ)
    private val hosting = EMPTY_ROOM.copy(link = Link.Connected, hub = hub(isMine = true), members = listOf(dj), player = player())
    private val talkAndLeave = listOf(R.string.action_mute, R.string.action_leave).map(context::getString)

    private fun build(state: RoomState): Notification = RoomNotification(context).build(state, context)

    private fun words(state: RoomState) = build(state).actions.map { it.title.toString() }

    private fun inFront(state: RoomState) = build(state).extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)?.toList()

    @Test
    fun `the host with music has all four buttons`() {
        assertEquals(listOf(R.string.action_pause, R.string.action_next).map(context::getString) + talkAndLeave, words(hosting))
        assertEquals(context.getString(R.string.action_play), words(hosting.copy(player = player(PlayerStatus.PAUSED))).first())
        // Always on the screen without opening it: play or pause, the microphone, and leaving.
        assertEquals(listOf(0, 2, 3), inFront(hosting))
        assertEquals(listOf(0, 1), inFront(EMPTY_ROOM))
    }

    @Test
    fun `a song that waits can be started`() {
        val waiting = hosting.copy(player = player(PlayerStatus.IDLE, item = null), queue = listOf(queueItem(1UL)))
        assertEquals(context.getString(R.string.action_play), words(waiting).first())
    }

    @Test
    fun `without music there are no music buttons`() {
        assertEquals(talkAndLeave, words(hosting.copy(members = emptyList())))
        assertEquals(talkAndLeave, words(hosting.copy(player = player(PlayerStatus.IDLE, item = null))))
        assertEquals(talkAndLeave, words(hosting.copy(app = otherApp(name = null))))
        assertEquals(talkAndLeave, words(hosting.copy(hub = hub())))
        assertEquals(talkAndLeave, words(EMPTY_ROOM))
    }
}
