package dev.wifivc.app.ui.riders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.core.result
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.model.RunMark
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class RidersViewModel @Inject constructor(
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val messages: Messages,
    private val host: HostControl,
) : ViewModel() {
    val ui: StateFlow<RidersUi?> = combine(room.state, settings.settings, ::ridersUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    fun join(channelId: UInt) = room.engine.joinChannel(channelId)

    fun setVolume(name: String, volume: Int) {
        viewModelScope.launch { settings.change { it.copy(riderVolumes = withRiderVolume(it.riderVolumes, name, volume)) } }
    }

    fun setMusicOn(on: Boolean) {
        viewModelScope.launch { settings.change { it.copy(musicOn = on) } }
    }

    fun setMusicVolume(volume: Int) {
        viewModelScope.launch { settings.change { it.copy(musicVolume = volume) } }
    }

    fun remove(memberId: String) {
        result { room.engine.kick(memberId) }.orTell(messages)
    }

    fun mark(memberId: String, mark: RunMark) {
        host.markRun(memberId, mark).orTell(messages)
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
