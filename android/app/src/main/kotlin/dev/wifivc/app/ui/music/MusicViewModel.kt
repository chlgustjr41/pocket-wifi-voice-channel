package dev.wifivc.app.ui.music

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.R
import dev.wifivc.app.audio.MusicApp
import dev.wifivc.app.audio.canCapture
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.core.result
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.model.PlayerAction
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MusicViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val messages: Messages,
    private val host: HostControl,
    musicApp: MusicApp,
) : ViewModel() {
    private val clock = ProgressClock(SystemClock::elapsedRealtime)

    /** The song for which this rider has voted to skip. */
    private val votedFor = MutableStateFlow<ULong?>(null)

    /** The app that the host has chosen here. */
    private val opened = MutableStateFlow<MusicLook?>(null)

    /** Counts the progress on. Nobody collects it while the screen is away. */
    private val ticks = flow {
        while (true) {
            emit(Unit)
            delay(TICK_MS)
        }
    }

    val ui: StateFlow<MusicUi?> = combine(room.state, settings.settings, combine(votedFor, opened, musicApp.cover.map { it?.asImageBitmap() }, ::Triple), musicApp.allowed, ticks) { state, all, (voted, opened, art), appAllowed, _ ->
        val song = state.player?.item?.id
        musicUi(state, all, clock.positionMs(state.player), voted != null && voted == song, canCapture, appAllowed, opened).copy(art = art)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** The short way: everything else keeps its last setting, and a missing group PIN is made. */
    fun hostDj() {
        viewModelScope.launch { host.start().orTell(messages) }
    }

    fun noMusicApp() = messages.show(Message.News(R.string.music_no_app))

    fun player(action: PlayerAction) {
        viewModelScope.launch { room.ask { player(action) }.orTell(messages) }
    }

    fun skipVote() {
        val song = room.state.value.player?.item?.id ?: return
        viewModelScope.launch {
            if (room.ask { voteSkip() }.orTell(messages) is AppResult.Done) votedFor.value = song
        }
    }

    fun move(id: ULong, to: UInt) {
        result { room.engine.moveInQueue(id, to) }.orTell(messages)
    }

    fun remove(id: ULong) {
        viewModelScope.launch { room.ask { removeFromQueue(id) }.orTell(messages) }
    }

    fun clear() {
        result { room.engine.clearQueue() }.orTell(messages)
    }

    fun askForPin() = room.engine.askForPin()

    /** [consent] is what Android gave us after the host agreed to the recording. */
    fun startCapture(consent: Intent, look: MusicLook?) {
        opened.value = look
        RoomService.startCapture(context, consent, look?.app)
    }

    fun stopCapture() = RoomService.stopCapture(context)

    fun setMusicOn(on: Boolean) {
        viewModelScope.launch { settings.change { it.copy(musicOn = on) } }
    }

    fun setMusicVolume(volume: Int) {
        viewModelScope.launch { settings.change { it.copy(musicVolume = volume) } }
    }

    private companion object {
        const val TICK_MS = 500L
        const val KEEP_MS = 5_000L
    }
}
