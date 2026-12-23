package dev.wifivc.app.slope

/** What the host has to answer after a run. */
sealed interface SlopeQuestion {
    /** The app is not sure. [runs] fit best, and there may be none. */
    data class Which(val runs: List<Run>) : SlopeQuestion

    /** The race is on another run. */
    data class OtherRun(val run: Run) : SlopeQuestion

    /** The host has not ridden all of it. */
    data class Length(val run: Run, val rodeM: Int) : SlopeQuestion
}

/** What happens after a run. [found] is the slope of the race from now on. */
data class Arrival(val found: Run? = null, val question: SlopeQuestion? = null)

/** Finds the slope of one race from the rides of the host. Every ride begins with [go] and ends with [goal]. */
internal class Recognizer(private val runs: List<Run>, known: Run? = null) {
    /** The run that the race is on. */
    var known: Run? = known
        private set
    private var ride: RunMatcher? = null
    private var foundOnThisRide = false

    fun go() {
        ride = RunMatcher(runs)
        foundOnThisRide = false
    }

    /** Returns the run in the moment when it is sure, and only for a race without one. */
    fun place(fix: Fix): Run? {
        val ride = ride ?: return null
        ride.add(fix)
        if (known != null) return null
        return ride.guess(atGoal = false).sure?.run?.also {
            known = it
            foundOnThisRide = true
        }
    }

    fun goal(): Arrival {
        val guess = ride?.guess(atGoal = true) ?: return Arrival()
        ride = null
        val sure = guess.sure
        val before = known
        if (before != null && !foundOnThisRide) {
            return Arrival(question = sure?.takeIf { it.run.id != before.id }?.let { SlopeQuestion.OtherRun(it.run) })
        }
        if (sure == null) return if (before == null) Arrival(question = SlopeQuestion.Which(guess.best.map { it.run })) else Arrival()
        known = sure.run
        val rodeM = (sure.rode * sure.run.metres / ROUND_M).toInt() * ROUND_M
        val question = SlopeQuestion.Length(sure.run, rodeM).takeIf { sure.rode < MOST_OF_IT && rodeM > 0 }
        return Arrival(sure.run.takeIf { it.id != before?.id }, question)
    }

    /** The host has decided. */
    fun use(run: Run) {
        known = run
    }

    private companion object {
        const val MOST_OF_IT = 0.8
        const val ROUND_M = 10
    }
}
