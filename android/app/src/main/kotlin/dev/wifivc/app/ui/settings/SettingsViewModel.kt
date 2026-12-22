package dev.wifivc.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.Speech
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.room.myChannel
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.ui.hasHostTab
import dev.wifivc.engine.Link
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [voiceInstalled] is null while it is not known yet. */
data class SettingsUi(
    val settings: AppSettings,
    val voiceInstalled: Boolean?,
    /** Joined, or trying to. */
    val joined: Boolean = false,
    val connected: Boolean = false,
    /** Then the bottom bar has the way to the host page. */
    val hasHostTab: Boolean = false,
    /** The voice channel that this rider is in. */
    val channel: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: SettingsStore,
    room: VoiceRoom,
    speech: Speech,
) : ViewModel() {
    val ui: StateFlow<SettingsUi?> = combine(store.settings, speech.available, room.state) { all, voice, state ->
        SettingsUi(all, voice, state.link != Link.Offline, state.link == Link.Connected, hasHostTab(state, all), state.myChannel())
    }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    fun change(update: (AppSettings) -> AppSettings) {
        viewModelScope.launch { store.change(update) }
    }

    fun leave() = RoomService.leave(context)

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
