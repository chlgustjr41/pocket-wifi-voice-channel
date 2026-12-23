package dev.wifivc.app.room

import dev.wifivc.engine.model.ChatMessage
import dev.wifivc.engine.model.ChatPage
import dev.wifivc.engine.model.ChatSource
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class LineKind { Voice, Web, Private, Listening, Race, Info }

data class ChatLine(val key: String, val at: Long, val from: String, val text: String, val kind: LineKind, /** Null for private words, which no hub knows. */ val id: ULong? = null)

data class Chat(val lines: List<ChatLine> = emptyList(), val hasOlder: Boolean = false, val unread: Int = 0)

/**
 * The chat as it is shown. Lines come from three places: the history of the hub,
 * the hub itself, and the voice server while there is no hub.
 */
class ChatLog {
    private val _chat = MutableStateFlow(Chat())
    private val privateCount = AtomicInteger()

    @Volatile
    private var oldestId: ULong? = null

    val chat: StateFlow<Chat> = _chat

    /** The id to ask the hub for what came before. */
    fun oldest(): ULong? = oldestId

    fun add(message: ChatMessage) = addNew(message.toLine())

    fun addPrivate(from: String, text: String) =
        addNew(ChatLine("p${privateCount.incrementAndGet()}", System.currentTimeMillis(), from, text, LineKind.Private))

    private fun addNew(line: ChatLine) = _chat.update { it.copy(lines = it.lines.with(listOf(line)), unread = it.unread + 1) }

    /** One page of the history. The newest page replaces what came from the voice server. */
    fun addPage(page: ChatPage, isNewest: Boolean) {
        oldestId = page.messages.firstOrNull()?.id ?: oldestId
        _chat.update { old ->
            val kept = if (isNewest) old.lines.filter { it.kind == LineKind.Private } else old.lines
            old.copy(lines = kept.with(page.messages.map { it.toLine() }), hasOlder = page.hasMore)
        }
    }

    /** The host has deleted everything up to [until]. Private words are not in that chat. */
    fun remove(until: ULong) = _chat.update { old ->
        val lines = old.lines.filter { it.id == null || it.id > until }
        val hasOlder = old.hasOlder && lines.any { it.id != null }
        old.copy(lines = lines, hasOlder = hasOlder, unread = minOf(old.unread, lines.size))
    }

    fun markRead() = _chat.update { it.copy(unread = 0) }

    private fun List<ChatLine>.with(new: List<ChatLine>): List<ChatLine> =
        (this + new).associateBy { it.key }.values.sortedBy { it.at }.takeLast(MAX_LINES)

    private fun ChatMessage.toLine() = ChatLine("h$id", at.toLong(), from, text, source.kind, id)

    private val ChatSource.kind: LineKind
        get() = when (this) {
            ChatSource.VOICE -> LineKind.Voice
            ChatSource.WEB -> LineKind.Web
            ChatSource.SYSTEM -> LineKind.Listening
            ChatSource.RACE -> LineKind.Race
            ChatSource.INFO -> LineKind.Info
        }

    private companion object {
        const val MAX_LINES = 1000
    }
}
