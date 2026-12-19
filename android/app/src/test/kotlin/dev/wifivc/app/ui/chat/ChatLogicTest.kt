package dev.wifivc.app.ui.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.connected
import dev.wifivc.app.room.Chat
import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.engine.HubView
import dev.wifivc.engine.Link
import dev.wifivc.engine.model.Role
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatLogicTest {
    private fun hub(role: Role?) = HubView("Mina", "http://192.168.8.2:8080", null, false, role, myId = "w:1")

    @Test
    fun `offline riders cannot write`() {
        assertEquals(ChatAccess.Offline, chatAccess(EMPTY_ROOM))
        assertEquals(ChatAccess.Offline, chatAccess(EMPTY_ROOM.copy(link = Link.Connecting)))
    }

    @Test
    fun `without a hub the voice server carries the chat`() {
        assertEquals(ChatAccess.Open, chatAccess(connected()))
    }

    @Test
    fun `members and the host may write`() {
        assertEquals(ChatAccess.Open, chatAccess(connected { copy(hub = hub(Role.MEMBER)) }))
        assertEquals(ChatAccess.Open, chatAccess(connected { copy(hub = hub(Role.HOST)) }))
    }

    @Test
    fun `a guest needs the group PIN`() {
        assertEquals(ChatAccess.NeedsPin, chatAccess(connected { copy(hub = hub(Role.GUEST)) }))
    }

    @Test
    fun `a hub that has not answered yet is offline`() {
        assertEquals(ChatAccess.Offline, chatAccess(connected { copy(hub = hub(null)) }))
    }

    @Test
    fun `the screen gets the lines, the draft and the name`() {
        val chat = Chat(hasOlder = true, unread = 4)
        val ui = chatUi(connected(), chat, draft = "Hi", sending = true, loadingOlder = true, myName = "Joon")
        assertEquals("Hi", ui.draft)
        assertEquals(4, ui.unread)
        assertEquals(true, ui.hasOlder)
        assertEquals(true, ui.sending)
        assertEquals(true, ui.loadingOlder)
        assertEquals("Joon", ui.myName)
    }

    @Test
    fun `the time of a line is hours and minutes in the zone of the phone`() {
        val seoul = TimeZone.getTimeZone("Asia/Seoul")
        // 2026-01-01 05:05:09 UTC is 14:05 in Seoul.
        val at = 1_767_243_909_000L
        assertEquals("14:05", clockTime(at, seoul))
        assertEquals("05:05", clockTime(at, TimeZone.getTimeZone("UTC")))
    }
}
