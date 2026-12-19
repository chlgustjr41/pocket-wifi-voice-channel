package dev.wifivc.app.ui.ride

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.core.result
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.PlayerAction
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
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
    private val mayRecord = MutableStateFlow(checkMicrophone())

    private val phone = combine(
        flow {
            while (true) {
                emit(wifi.signal() to wifi.batteryPercent())
                delay(REFRESH_MS)
            }
        },
        mayRecord,
    ) { (signal, battery), mayRecord -> PhoneView(signal, battery, mayRecord) }

    val ui: StateFlow<RideUi?> = combine(room.state, settings.settings, router.view, phone, room.chat.chat) { room, all, audio, phone, chat ->
        rideUi(room, all, audio, phone, chat.unread)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    fun join() = RoomService.join(context)

    /** After Android has asked the rider, or when the rider comes back from the settings. */
    fun microphoneAnswered() {
        mayRecord.value = checkMicrophone()
        if (mayRecord.value) RoomService.microphoneAllowed(context)
    }

    fun talk(down: Boolean) = room.engine.talkKey(down)

    /** For screen readers, which cannot hold a button. */
    fun toggleTalk() = room.engine.talkButton()

    fun setMuted(muted: Boolean) = room.engine.setSilence(muted, deafened = false)

    fun playPause(play: Boolean) {
        result { room.engine.player(if (play) PlayerAction.Play else PlayerAction.Pause) }.orTell(messages)
    }

    fun setMusic(on: Boolean) {
        viewModelScope.launch { settings.change { it.copy(musicOn = on) } }
    }

    private fun checkMicrophone() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val REFRESH_MS = 2_000L
        const val KEEP_MS = 5_000L
    }
}
