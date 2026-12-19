package dev.wifivc.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.audio.SoundCheck
import dev.wifivc.app.audio.Speech
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.SettingsStore
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [voiceInstalled] is null while it is not known yet. */
data class SettingsUi(val settings: AppSettings, val voiceInstalled: Boolean?)

@HiltViewModel
class SettingsViewModel @Inject constructor(private val store: SettingsStore, speech: Speech, soundCheck: SoundCheck) : ViewModel() {
    val ui: StateFlow<SettingsUi?> = combine(store.settings, speech.available, ::SettingsUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** How loud the microphone is. It only runs while somebody collects it. */
    val level: Flow<Float> = soundCheck.level

    fun change(update: (AppSettings) -> AppSettings) {
        viewModelScope.launch { store.change(update) }
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
