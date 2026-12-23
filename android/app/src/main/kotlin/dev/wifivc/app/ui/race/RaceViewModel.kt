package dev.wifivc.app.ui.race

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.BoardStore
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.settings.saved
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
    val slopes: List<Slope>,
    val slope: SlopeState = SlopeState(),
    /** The race that is on now. */
    val race: Race? = null,
    /** The leaderboards before it, the newest first. */
    val races: List<Race> = emptyList(),
    /** This phone is the host, so it can start one. */
    val mayStart: Boolean = true,
)

@HiltViewModel
class RaceViewModel @Inject constructor(
    private val settings: SettingsStore,
    private val host: HostControl,
    private val meter: SlopeMeter,
    private val messages: Messages,
    private val boards: BoardStore,
    room: VoiceRoom,
) : ViewModel() {
    private var measuring: Job? = null

    val ui: StateFlow<RaceUi?> = combine(settings.settings, meter.state, room.state) { all, slope, state ->
        RaceUi(all.host.slopes, slope, state.race, state.races, mayStart = state.hub?.isMine == true)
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

    /** A slope with the same name gets the new length. */
    fun save(slope: Slope) {
        meter.clear()
        viewModelScope.launch { settings.change { it.copy(host = it.host.copy(slopes = it.host.slopes.with(slope))) } }
    }

    fun remove(slope: Slope) {
        viewModelScope.launch { settings.change { it.copy(host = it.host.copy(slopes = it.host.slopes - slope)) } }
    }

    fun start(slope: Slope?, korean: Boolean) {
        host.startRace(slope, korean).orTell(messages)
    }

    fun stop() {
        host.stopRace().orTell(messages)
    }

    fun reset() {
        host.resetRace().orTell(messages)
    }

    fun delete(id: ULong) {
        host.deleteRace(id).orTell(messages)
    }

    /** On this phone, also when the group is gone. */
    fun keep(race: Race, title: String) {
        viewModelScope.launch {
            boards.save(race.saved(title))
            messages.show(Message.News(R.string.race_kept))
        }
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}

internal fun List<Slope>.with(slope: Slope): List<Slope> =
    if (any { it.name == slope.name }) map { if (it.name == slope.name) slope else it } else this + slope
