package dev.wifivc.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.audio.CuePlayer
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.Problem
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.ui.components.title
import dev.wifivc.engine.Link
import dev.wifivc.engine.Notice
import dev.wifivc.engine.RoomState
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A question that covers the screen until it is answered. */
sealed interface Prompt {
    /** The hub wants to know whether this rider belongs to the group. */
    data class Pin(val hostName: String, val hubId: String, val wasWrong: Boolean) : Prompt

    /** A second phone has become the host. */
    data class OtherHost(val hostName: String, val url: String, val iAmHost: Boolean) : Prompt
}

/** Also for a phone that has been the host before, so the way to host again stays short. */
internal fun hasHostTab(room: RoomState, settings: AppSettings): Boolean = room.hub?.isMine == true || settings.host.pin.isNotEmpty()

data class AppUi(val settings: AppSettings, val connected: Boolean, val talking: Boolean, val prompt: Prompt?, val message: Message?, val unread: Int, val isHost: Boolean)

@HiltViewModel
class AppViewModel @Inject constructor(
    private val room: VoiceRoom,
    private val messages: Messages,
    private val cues: CuePlayer,
    private val host: HostControl,
    settings: SettingsStore,
) : ViewModel() {
    private val prompt = MutableStateFlow<Prompt?>(null)

    /** Null until the settings are read from the disk. */
    val ui: StateFlow<AppUi?> = combine(settings.settings, room.state, prompt, messages.current, room.chat.chat) { all, state, prompt, message, chat ->
        AppUi(all, state.link == Link.Connected, state.talking, prompt, message, chat.unread, isHost = hasHostTab(state, all))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch { room.notices.collect(::onNotice) }
    }

    private fun onNotice(notice: Notice) {
        when (notice) {
            is Notice.PinNeeded -> prompt.value = Prompt.Pin(notice.hostName, notice.hubId, wasWrong = false)
            is Notice.PinWrong -> prompt.value = Prompt.Pin(notice.hostName, notice.hubId, wasWrong = true)
            is Notice.OtherHost -> prompt.value = Prompt.OtherHost(notice.hostName, notice.url, iAmHost = host.status.value != null)
            is Notice.HubRefused -> messages.show(Message.Trouble(Problem.Refused(notice.code)))
            is Notice.MusicFailed -> messages.show(Message.News(R.string.news_music_failed, notice.title))
            is Notice.MusicLimited -> messages.show(Message.News(R.string.news_music_limited, (notice.bitrate / 1000u).toString()))
            is Notice.Denied -> messages.show(Message.News(R.string.news_denied, notice.reason))
            is Notice.PrivateText -> messages.show(Message.News(R.string.news_private_text, notice.name))
            Notice.ConnectionLost -> prompt.value = null
            else -> Unit
        }
    }

    fun answerPin(question: Prompt.Pin, pin: String) {
        room.engine.setPin(question.hubId, pin)
        close(question)
    }

    /** A host stops its own music first and takes the whole group along. */
    fun switchHost(question: Prompt.OtherHost) {
        close(question)
        if (question.iAmHost) {
            viewModelScope.launch { host.stop(movedTo = question.url) }
        } else if (!room.engine.useHub(question.url)) {
            messages.show(Message.Trouble(Problem.NoHub))
        }
    }

    fun close(question: Prompt) = prompt.update { if (it == question) null else it }

    fun closeMessage() = messages.close()

    fun play(cue: Cue) = cues.play(cue, sound = cue != Cue.Press || ui.value?.settings?.alerts?.touchSound != false)
}
