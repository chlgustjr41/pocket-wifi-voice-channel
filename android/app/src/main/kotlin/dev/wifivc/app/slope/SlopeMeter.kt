package dev.wifivc.app.slope

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

enum class SlopeEnd { Start, Finish }

enum class SlopeProblem { NoPermission, LocationOff, NoSignal, TooShort }

/** The GPS works for one end right now. [errorM] is null before its first answer. */
data class Measuring(val end: SlopeEnd, val errorM: Int? = null, val secondsLeft: Int? = null, val moving: Boolean = false)

data class SlopeState(
    val start: Spot? = null,
    val measuring: Measuring? = null,
    val length: SlopeLength? = null,
    val problem: SlopeProblem? = null,
)

/**
 * Measures the slope for the race. The host stands still at the start and again
 * at the finish. Both places stay in the memory of this phone, and only the
 * length goes to the group.
 */
@Singleton
class SlopeMeter @Inject constructor(private val locator: Locator) {
    private val _state = MutableStateFlow(SlopeState())
    val state: StateFlow<SlopeState> = _state

    /** Forgets both places, for the next slope. */
    fun clear() {
        _state.value = SlopeState()
    }

    /** Ends when the place is known, or with a problem. Cancelling stops the GPS. */
    suspend fun measure(end: SlopeEnd) {
        val problem = locator.problem()
        if (problem != null) return _state.update { it.copy(problem = problem) }
        // A new start is a new slope.
        _state.update { if (end == SlopeEnd.Start) SlopeState(measuring = Measuring(end)) else it.copy(measuring = Measuring(end), length = null, problem = null) }
        try {
            val spot = withTimeout(FIND_MS) { spot(end) }
            if (end == SlopeEnd.Start) _state.update { it.copy(start = spot) } else finish(spot)
        } catch (_: TimeoutCancellationException) {
            _state.update { it.copy(problem = SlopeProblem.NoSignal) }
        } finally {
            _state.update { it.copy(measuring = null) }
        }
    }

    private fun finish(finish: Spot) {
        val length = slopeLength(_state.value.start ?: return, finish)
        if (length == null) return _state.update { it.copy(problem = SlopeProblem.TooShort) }
        _state.update { it.copy(length = length) }
    }

    /** Collects good answers for [STAND_MS]. Every step begins again. */
    private suspend fun spot(end: SlopeEnd): Spot {
        val good = mutableListOf<Fix>()
        var since = 0L
        locator.answers().first { (fix, speed, now) ->
            val moving = speed != null && speed > STANDING_MPS
            if (moving || fix.errorM > GOOD_ERROR_M) good.clear() else good += fix
            if (good.size <= 1) since = now
            val left = (STAND_MS - (now - since)).coerceAtLeast(0)
            _state.update { it.copy(measuring = Measuring(end, fix.errorM.toInt(), if (good.isEmpty()) null else ((left + 999) / 1000).toInt(), moving)) }
            good.isNotEmpty() && left == 0L
        }
        return good.middle()
    }

    private companion object {
        /** Without internet the first answer can take minutes. */
        const val FIND_MS = 4 * 60_000L
        const val STAND_MS = 10_000L
        const val GOOD_ERROR_M = 15.0
        const val STANDING_MPS = 1f
    }
}
