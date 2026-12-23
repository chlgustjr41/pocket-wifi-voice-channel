package dev.wifivc.app.slope

import dev.wifivc.app.R
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.AppScope
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.Slope
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.RunState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** [on]: the GPS names the slope of this race. [question]: only the host can answer it. */
data class FinderState(val on: Boolean = false, val question: SlopeQuestion? = null, val problem: SlopeProblem? = null)

/** Where the host is in this race. [race] is false before it begins and after it. */
internal data class HostRide(val race: Boolean, val state: RunState = RunState.NONE, val since: ULong? = null)

/** Null while the voice is lost for a moment. The ride goes on, but nobody can say so. */
internal fun RoomState.hostRide(): HostRide? {
    if (race == null || hub?.isMine != true) return HostRide(race = false)
    return members.firstOrNull { it.id == myId }?.let { HostRide(race = true, it.run, it.runSince) }
}

/**
 * Follows the host from "/go" to "/goal" while a race is on, until the race is over or the host
 * chooses the slope by hand. No place is kept after the goal, and none leaves this phone.
 */
internal class RideFollower(
    private val recognizer: Recognizer,
    private val answers: Flow<Answer>,
    private val found: (Run) -> Unit,
    private val ask: (SlopeQuestion) -> Unit,
) {
    suspend fun follow(rides: Flow<HostRide>) {
        var riding = false
        // The race shows up a moment after it was started.
        rides.distinctUntilChanged().dropWhile { !it.race }.takeWhile { it.race }.collectLatest { ride ->
            when (ride.state) {
                RunState.RUNNING -> {
                    recognizer.go()
                    riding = true
                    withTimeoutOrNull(LONGEST_RIDE_MS) { answers.collect { answer -> recognizer.place(answer.fix)?.let(found) } }
                }
                RunState.DOWN -> if (riding) {
                    riding = false
                    val arrival = recognizer.goal()
                    arrival.found?.let(found)
                    arrival.question?.let(ask)
                }
                // One good answer now makes the next one fast, when the ride begins.
                RunState.NONE -> {
                    riding = false
                    withTimeoutOrNull(WARM_UP_MS) { answers.first { it.fix.errorM <= RunMatcher.WORST_ERROR_M } }
                }
            }
        }
    }

    private companion object {
        /** Like in the hub, which forgets such a ride. */
        const val LONGEST_RIDE_MS = 60 * 60_000L
        const val WARM_UP_MS = 5 * 60_000L
    }
}

/** The slope of the race: found by GPS, or chosen by the host. What the host chooses always wins. */
@Singleton
class SlopeFinder @Inject constructor(
    private val room: VoiceRoom,
    private val host: HostControl,
    private val resorts: ResortStore,
    private val locator: Locator,
    private val messages: Messages,
    @AppScope private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(FinderState())
    private var following: Job? = null
    private var recognizer: Recognizer? = null

    val state: StateFlow<FinderState> = _state

    /** Starts a race without a slope, or takes the one that is on, and finds the slope by GPS. */
    fun recognize(korean: Boolean) {
        val problem = locator.problem()
        if (problem != null) return _state.update { it.copy(problem = problem) }
        if (room.state.value.race == null && host.startRace(null, korean).orTell(messages) !is AppResult.Done) return
        follow()
    }

    /** The host knows the slope. This starts the race, or changes the slope of the one that is on. */
    fun choose(slope: Slope?, korean: Boolean) {
        stop()
        if (room.state.value.race == null) host.startRace(slope, korean).orTell(messages) else if (slope != null) tell(slope)
    }

    /** The host answers a question with one of the runs. The GPS goes on. */
    fun answer(run: Run, metres: Int = run.metres) {
        recognizer?.use(run)
        dismiss()
        tell(run.slope.copy(metres = metres))
    }

    /** A new ranking on the run that the host has just ridden. The old one stays under "Earlier". */
    fun changeRun(run: Run, korean: Boolean) {
        dismiss()
        if (host.startRace(run.slope, korean).orTell(messages) is AppResult.Done) recognizer?.use(run)
    }

    fun dismiss() = _state.update { it.copy(question = null) }

    private fun stop() {
        following?.cancel()
        following = null
        recognizer = null
        _state.value = FinderState()
    }

    private fun follow() {
        stop()
        _state.value = FinderState(on = true)
        following = scope.launch {
            val recognizer = Recognizer(resorts.now().chosen?.runs.orEmpty())
            this@SlopeFinder.recognizer = recognizer
            RideFollower(recognizer, locator.answers(), found = ::found, ask = ::ask).follow(room.state.mapNotNull { it.hostRide() })
            _state.value = FinderState()
        }
    }

    private fun found(run: Run) {
        dismiss()
        tell(run.slope)
    }

    private fun ask(question: SlopeQuestion) {
        _state.update { it.copy(question = question) }
        messages.show(Message.News(R.string.slope_news_question))
    }

    /** The hub tells everybody in the chat. */
    private fun tell(slope: Slope) {
        val race = room.state.value.race ?: return
        host.setRaceSlope(race.id, slope).orTell(messages)
    }
}
