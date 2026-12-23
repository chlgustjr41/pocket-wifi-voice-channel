package dev.wifivc.app.slope

import kotlin.math.min
import kotlin.math.sqrt

/** How well one run fits the way down. [away]: the usual distance to its line. [rode]: the part of it, 0 to 1. */
data class Match(val run: Run, val away: Double, val rode: Double)

/** [best]: the runs that fit, the best first. [sure]: the one that it must be. */
data class Guess(val best: List<Match>, val sure: Match?)

/**
 * Compares one way down with the runs of a resort. One place fits several runs, because
 * many begin together. The whole way usually fits only one.
 */
internal class RunMatcher(runs: List<Run>) {
    private class Trial(val track: Track) {
        var sum = 0.0
        var first = 0.0
        var last = 0.0
    }

    private val ground = runs.firstOrNull { it.points.size >= 2 }?.let { Ground(it.points[0]) }
    private val trials = if (ground == null) emptyList() else runs.filter { it.points.size >= 2 }.map { Trial(Track(it, ground)) }.filter { it.track.length >= SHORTEST_M }
    private var count = 0

    fun add(fix: Fix) {
        if (ground == null || fix.errorM > WORST_ERROR_M) return
        val x = ground.x(fix.longitude)
        val y = ground.y(fix.latitude)
        for (trial in trials) {
            val nearest = trial.track.nearest(x, y)
            // One wild answer must not decide.
            trial.sum += min(nearest.away, FAR_M).let { it * it }
            if (count == 0) trial.first = nearest.along
            trial.last = nearest.along
        }
        count++
    }

    /** On the way, a run and a longer one with the same beginning look the same. [atGoal] the longer part that was ridden decides. */
    fun guess(atGoal: Boolean): Guess {
        if (count == 0) return Guess(emptyList(), null)
        val all = trials.map { trial ->
            Match(trial.track.run, sqrt(trial.sum / count), ((trial.last - trial.first) / trial.track.length).coerceIn(0.0, 1.0))
        }.filter { it.away < FAR_M * NEAR_ENOUGH }.sortedBy { it.away }
        val nearest = all.firstOrNull() ?: return Guess(emptyList(), null)
        val equal = all.filter { !it.isFartherThan(nearest) }
        val best = if (atGoal) equal.maxBy { it.rode } else nearest
        val rivals = equal.filter { it != best && !(atGoal && it.rode < best.rode * LESS_RIDDEN) }
        val enough = best.rode >= ENOUGH && best.rode * best.run.metres >= SHORTEST_M * ENOUGH_OF_SHORT
        val sure = best.takeIf { it.away <= CLOSE_M && enough && rivals.isEmpty() }
        return Guess((listOf(best) + all.filter { it != best }).take(MOST), sure)
    }

    private fun Match.isFartherThan(best: Match) = away > best.away * TIMES_FARTHER && away > best.away + METRES_FARTHER

    /** First values, from a simulation with the real lines. Real rides will change them. */
    companion object {
        const val WORST_ERROR_M = 30.0
        const val SHORTEST_M = 95.0
        private const val FAR_M = 100.0
        private const val NEAR_ENOUGH = 0.9
        private const val CLOSE_M = 35.0
        private const val TIMES_FARTHER = 1.5
        private const val METRES_FARTHER = 8.0
        private const val ENOUGH = 0.25
        private const val ENOUGH_OF_SHORT = 0.6
        private const val LESS_RIDDEN = 0.7
        private const val MOST = 3
    }
}
