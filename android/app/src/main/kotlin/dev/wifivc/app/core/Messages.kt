package dev.wifivc.app.core

import androidx.annotation.StringRes
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A short message above any screen. */
sealed interface Message {
    /** Something did not work. */
    data class Trouble(val problem: Problem) : Message

    data class News(@param:StringRes val text: Int, val detail: String = "") : Message
}

/** The last message. A new one replaces the old one. */
@Singleton
class Messages @Inject constructor() {
    private val _current = MutableStateFlow<Message?>(null)
    val current: StateFlow<Message?> = _current

    fun show(message: Message) {
        _current.value = message
    }

    fun close() {
        _current.value = null
    }
}

/** Shows what went wrong, if something did. */
fun <T> AppResult<T>.orTell(messages: Messages): AppResult<T> = onFailure { messages.show(Message.Trouble(it)) }
