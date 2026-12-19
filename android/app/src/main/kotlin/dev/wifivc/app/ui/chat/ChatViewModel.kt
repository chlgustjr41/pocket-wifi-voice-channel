package dev.wifivc.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val room: VoiceRoom,
    private val messages: Messages,
    settings: SettingsStore,
) : ViewModel() {
    private val draft = MutableStateFlow("")
    private val sending = MutableStateFlow(false)
    private val loadingOlder = MutableStateFlow(false)

    val ui: StateFlow<ChatUi?> = combine(
        room.state,
        room.chat.chat,
        settings.settings,
        combine(draft, sending, loadingOlder, ::Triple),
    ) { state, chat, all, (draft, sending, loadingOlder) ->
        chatUi(state, chat, draft, sending, loadingOlder, all.riderName)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    fun type(text: String) {
        draft.value = text.take(MAX_CHAT_CHARS)
    }

    /** The text stays in the field until the hub has taken it. */
    fun send() {
        val text = draft.value.trim()
        if (text.isEmpty() || sending.value) return
        sending.value = true
        viewModelScope.launch {
            if (room.sendChat(text).orTell(messages) is AppResult.Done) {
                draft.update { if (it.trim() == text) "" else it }
            }
            sending.value = false
        }
    }

    fun loadOlder() {
        if (loadingOlder.value) return
        loadingOlder.value = true
        viewModelScope.launch {
            room.loadOlderChat()
            loadingOlder.value = false
        }
    }

    fun askForPin() = room.engine.askForPin()

    fun markRead() = room.chat.markRead()

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
