package dev.wifivc.app.ui.ride

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.core.orTell
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.network.problemFor
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.Link
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.RunState
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RideViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val messages: Messages,
    router: AudioRouter,
    wifi: WifiLink,
) : ViewModel() {
    private val mayRecord = MutableStateFlow(context.mayRecord())
    private var runningSince: Long? = null

    private val phone = combine(
        flow {
            while (true) {
                emit(wifi.signal() to wifi.batteryPercent())
                delay(REFRESH_MS)
            }
        },
        mayRecord,
        wifi.state,
        settings.settings.map { it.server.host }.distinctUntilChanged(),
    ) { (signal, battery), mayRecord, network, host -> PhoneView(signal, battery, mayRecord, network.problemFor(host)) }

    val ui: StateFlow<RideUi?> = combine(room.state, settings.settings, router.view, phone, room.chat.chat) { room, all, audio, phone, chat ->
        rideUi(room, all, audio, phone, chat.unread).withClock()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** The hub measures the time. This one is only for the button. */
    private fun RideUi.withClock(): RideUi {
        runningSince = if (run?.state == RunState.RUNNING) runningSince ?: SystemClock.elapsedRealtime() else null
        return copy(run = run?.copy(since = runningSince))
    }

    fun join() = RoomService.join(context)

    /** After Android has asked the rider, or when the rider comes back from the settings. */
    fun microphoneAnswered() {
        mayRecord.value = context.mayRecord()
        if (mayRecord.value && room.state.value.link != Link.Offline) RoomService.microphoneAllowed(context)
    }

    fun talk(down: Boolean) = room.engine.talkKey(down)

    /** For screen readers, which cannot hold a button. */
    fun toggleTalk() = room.engine.talkButton()

    fun setMuted(muted: Boolean) = room.engine.setSilence(muted, deafened = false)

    fun setSilent(silent: Boolean) = room.engine.setSilence(muted = silent, deafened = silent)

    fun player(action: PlayerAction) {
        viewModelScope.launch { room.ask { player(action) }.orTell(messages) }
    }

    /** The hub listens for "go" and "goal" in the chat. */
    fun say(word: String) {
        viewModelScope.launch { room.sendChat(word).orTell(messages) }
    }

    fun setMusic(on: Boolean) {
        viewModelScope.launch { settings.change { it.copy(musicOn = on) } }
    }

    fun setMusicLevel(level: Int) {
        viewModelScope.launch { settings.change { it.copy(musicLevel = level.coerceIn(0, AppSettings.MAX_LEVEL)) } }
    }

    private companion object {
        const val REFRESH_MS = 2_000L
        const val KEEP_MS = 5_000L
    }
}
