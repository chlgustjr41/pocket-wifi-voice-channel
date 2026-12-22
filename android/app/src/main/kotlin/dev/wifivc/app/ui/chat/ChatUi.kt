package dev.wifivc.app.ui.chat

import dev.wifivc.app.room.Chat
import dev.wifivc.app.room.ChatLine
import dev.wifivc.app.room.LineKind
import dev.wifivc.app.room.canChat
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** The same limit as on the web page. */
internal const val MAX_CHAT_CHARS = 500

/** Whether this rider may write, and if not, why. */
enum class ChatAccess {
    Open,

    /** There is a hub and the rider has not given it the group PIN. */
    NeedsPin,

    /** No connection, or the hub cannot be reached. */
    Offline,
}

data class ChatUi(
    val lines: List<ChatLine>,
    val hasOlder: Boolean,
    val loadingOlder: Boolean,
    val unread: Int,
    val access: ChatAccess,
    val draft: String,
    val sending: Boolean,
    val myName: String,
)

/** Without a hub, the chat goes over the voice server. */
internal fun chatAccess(room: RoomState): ChatAccess {
    val hub = room.hub
    return when {
        room.link != Link.Connected -> ChatAccess.Offline
        hub == null -> ChatAccess.Open
        hub.role == null -> ChatAccess.Offline
        hub.role.canChat -> ChatAccess.Open
        else -> ChatAccess.NeedsPin
    }
}

internal fun chatUi(room: RoomState, chat: Chat, draft: String, sending: Boolean, loadingOlder: Boolean, myName: String) =
    ChatUi(chat.lines, chat.hasOlder, loadingOlder, chat.unread, chatAccess(room), draft, sending, myName)

/**
 * Also what I wrote on the web page. The same name there and here is the same rider.
 * Private words come from the voice server, and there a name alone proves nothing.
 */
internal fun ChatLine.isMine(myName: String): Boolean = from == myName && (kind == LineKind.Voice || kind == LineKind.Web)

/** The name shows once for several messages in a row. */
internal fun ChatLine.goesOnAfter(before: ChatLine?): Boolean =
    before != null && before.from == from && before.kind == kind && at - before.at < SAME_TALK_MS

private const val SAME_TALK_MS = 5 * 60_000L

/** For example "14:05". */
internal fun clockTime(at: Long, zone: TimeZone = TimeZone.getDefault()): String =
    SimpleDateFormat("HH:mm", Locale.ROOT).apply { timeZone = zone }.format(at)
