package dev.wifivc.app.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.slope.FinderState
import dev.wifivc.app.slope.Fix
import dev.wifivc.app.slope.Locator
import dev.wifivc.app.slope.NearRun
import dev.wifivc.app.slope.Point
import dev.wifivc.app.slope.Resort
import dev.wifivc.app.slope.ResortStore
import dev.wifivc.app.slope.Resorts
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.SlopeFinder
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.metresBetween
import dev.wifivc.app.slope.near
import dev.wifivc.app.slope.newId
import dev.wifivc.engine.model.Race
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where this phone is. [on]: the rider wants to see it. */
data class Here(val on: Boolean = false, val fix: Fix? = null, val problem: SlopeProblem? = null) {
    val point: Point? get() = fix?.let { Point(it.latitude, it.longitude) }
}

data class SlopeUi(
    val resorts: Resorts = Resorts(),
    val here: Here = Here(),
    /** What the host has saved without a resort. */
    val slopes: List<Slope> = emptyList(),
    val race: Race? = null,
    /** This phone is the host, so it says on which slope the race is. */
    val mayRace: Boolean = false,
    val finder: FinderState = FinderState(),
    /** The ground behind the runs. */
    val showPicture: Boolean = true,
) {
    val resort: Resort? get() = resorts.chosen

    /** Every run with a line, the nearest first. Empty without a place. */
    val near: List<NearRun> = here.point?.let { resorts.chosen?.runs?.near(it) }.orEmpty()

    /** Another resort, when the phone is there and not at the chosen one. */
    val otherResort: Resort?
        get() {
            val at = here.point ?: return null
            val nearest = resorts.all.minByOrNull { metresBetween(at, it.center) } ?: return null
            return nearest.takeIf { it.id != resort?.id && metresBetween(at, it.center) < AT_RESORT_M }
        }

    private companion object {
        const val AT_RESORT_M = 8_000.0
    }
}

@HiltViewModel
class SlopeViewModel @Inject constructor(
    private val store: ResortStore,
    private val locator: Locator,
    private val finder: SlopeFinder,
    private val settings: SettingsStore,
    room: VoiceRoom,
) : ViewModel() {
    /** Counts up when the rider has allowed something, so that the GPS tries again. */
    private val wanted = MutableStateFlow(0)

    /** The GPS works only while somebody looks at the places, and only after a touch. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val here: Flow<Here> = wanted.flatMapLatest { tries ->
        val problem = if (tries == 0) null else locator.problem()
        if (tries == 0 || problem != null) {
            flowOf(Here(on = false, problem = problem))
        } else {
            locator.answers().conflate().map { Here(on = true, it.fix) }.onStart { emit(Here(on = true)) }
        }
    }

    val ui: StateFlow<SlopeUi?> = combine(store.resorts, here, settings.settings, room.state, finder.state) { resorts, here, all, room, finder ->
        SlopeUi(resorts, here, all.host.slopes, room.race, room.hub?.isMine == true, finder, all.mapPicture)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    /** Without the GPS, for places that only show the race. */
    val finding: StateFlow<FinderState> = finder.state

    fun locate() = wanted.update { it + 1 }

    fun cannotLocate(): Boolean = locator.problem() != null

    fun stopLocating() {
        wanted.value = 0
    }

    fun choose(resort: String?) = run { store.choose(resort) }

    fun recognize(korean: Boolean) = finder.recognize(korean)

    fun race(slope: Slope?, korean: Boolean) = finder.choose(slope, korean)

    fun answer(run: Run, metres: Int) = finder.answer(run, metres)

    fun changeRun(run: Run, korean: Boolean) = finder.changeRun(run, korean)

    fun dismiss() = finder.dismiss()

    /** A new one gets an id. The name, the region and the place of an old one change. */
    fun saveResort(id: String?, name: String, region: String, place: Point) = run {
        if (id != null) return@run store.change(id) { it.copy(name = name, region = region, latitude = place.latitude, longitude = place.longitude) }
        val new = Resort(newId(name, store.now().all.map { it.id }), name, region, place.latitude, place.longitude)
        store.save(new)
        store.choose(new.id)
    }

    fun showPicture(show: Boolean) = run { settings.change { it.copy(mapPicture = show) } }

    /** One that belongs to no resort. */
    fun removeSlope(slope: Slope) = run { settings.change { it.copy(host = it.host.copy(slopes = it.host.slopes - slope)) } }

    fun removeResort(id: String) = run { store.remove(id) }

    fun restore(id: String) = run { store.restore(id) }

    fun restoreRemoved() = run { store.restoreRemoved() }

    fun saveRun(resort: String, run: Run) = run {
        store.change(resort) { all -> all.with(if (run.id.isEmpty()) run.copy(id = newId(run.name, all.runs.map { it.id })) else run) }
    }

    fun removeRun(resort: String, run: String) = run { store.change(resort) { it.without(run) } }

    private fun run(work: suspend () -> Unit) {
        viewModelScope.launch { work() }
    }

    private companion object {
        const val KEEP_MS = 2_000L
    }
}
