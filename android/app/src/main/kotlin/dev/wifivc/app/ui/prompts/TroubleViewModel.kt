package dev.wifivc.app.ui.prompts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TroubleUi(val problem: LinkProblem, val riderName: String, val knownFingerprint: String?)

@HiltViewModel
class TroubleViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    room: VoiceRoom,
) : ViewModel() {
    /** Null when there is no problem any more. */
    val ui: StateFlow<TroubleUi?> = combine(room.state, settings.settings) { state, all ->
        (state.link as? Link.Failed)?.let { TroubleUi(it.problem, all.riderName, all.server.fingerprint) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, (room.state.value.link as? Link.Failed)?.let { TroubleUi(it.problem, "", null) })

    fun retry() = RoomService.join(context)

    /** The rider says that the server really has a new certificate. */
    fun trust(fingerprint: String) {
        viewModelScope.launch {
            settings.changeServer(settings.now().serverId) { it.copy(fingerprint = fingerprint) }
            RoomService.join(context)
        }
    }
}
