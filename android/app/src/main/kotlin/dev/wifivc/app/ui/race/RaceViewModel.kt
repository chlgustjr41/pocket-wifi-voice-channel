package dev.wifivc.app.ui.race

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.slope.SlopeEnd
import dev.wifivc.app.slope.SlopeMeter
import dev.wifivc.app.slope.SlopeState
import dev.wifivc.engine.model.Race
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RaceUi(
    val courseM: Int,
    val slope: SlopeState = SlopeState(),
    /** The race that is on now. */
    val race: Race? = null,
    /** This phone is the host, so it can start one. */
    val mayStart: Boolean = true,
)

@HiltViewModel
class RaceViewModel @Inject constructor(
    private val settings: SettingsStore,
    private val host: HostControl,
    private val meter: SlopeMeter,
    private val messages: Messages,
    room: VoiceRoom,
) : ViewModel() {
    private var measuring: Job? = null

    val ui: StateFlow<RaceUi?> = combine(settings.settings, meter.state, room.state) { all, slope, state ->
        RaceUi(all.host.courseM, slope, state.race, mayStart = state.hub?.isMine == true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** Goes on while the host looks at another page. */
    fun measure(end: SlopeEnd) {
        val before = measuring
        measuring = viewModelScope.launch {
            before?.cancelAndJoin()
            meter.measure(end)
        }
    }

    fun cancel() {
        measuring?.cancel()
    }

    fun setLength(metres: Int) {
        viewModelScope.launch { settings.change { it.copy(host = it.host.copy(courseM = metres)) } }
    }

    fun start(korean: Boolean) {
        viewModelScope.launch { host.startRace(korean).orTell(messages) }
    }

    fun stop() {
        host.stopRace().orTell(messages)
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
