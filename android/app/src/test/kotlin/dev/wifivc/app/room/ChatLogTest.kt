package dev.wifivc.app.room

import dev.wifivc.engine.model.ChatMessage
import dev.wifivc.engine.model.ChatPage
import dev.wifivc.engine.model.ChatSource
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatLogTest {
    private val log = ChatLog()

    private fun message(id: Int) = ChatMessage(id.toULong(), id.toULong(), "Mina", "Text $id", ChatSource.VOICE)

    @Test
    fun `what the host deletes goes, and private words stay`() {
        log.addPage(ChatPage(listOf(message(1), message(2)), hasMore = true), isNewest = true)
        log.add(message(3))
        log.addPrivate("Joon", "Only for you")
        log.remove(until = 2uL)
        assertEquals(listOf("Text 3", "Only for you"), log.chat.value.lines.map { it.text })
        assertEquals(2, log.chat.value.unread)
        log.remove(until = 3uL)
        assertEquals(Chat(log.chat.value.lines, hasOlder = false, unread = 1), log.chat.value)
        assertEquals(listOf(LineKind.Private), log.chat.value.lines.map { it.kind })
    }
}
