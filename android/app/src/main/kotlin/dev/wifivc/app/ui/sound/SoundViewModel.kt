package dev.wifivc.app.ui.sound

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.Link
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [active] is false while nobody uses the sound, so nothing is known about it. */
data class SoundUi(val mode: AudioMode, val active: Boolean, val audio: AudioView)

@HiltViewModel
class SoundViewModel @Inject constructor(private val settings: SettingsStore, router: AudioRouter, room: VoiceRoom) : ViewModel() {
    val ui: StateFlow<SoundUi?> = combine(settings.settings, router.view, room.state) { all, audio, state ->
        SoundUi(all.audioMode, state.link != Link.Offline, audio)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun choose(mode: AudioMode) {
        viewModelScope.launch { settings.change { it.copy(audioMode = mode) } }
    }
}
