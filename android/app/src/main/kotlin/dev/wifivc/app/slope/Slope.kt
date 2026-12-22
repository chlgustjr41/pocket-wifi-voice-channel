package dev.wifivc.app.slope

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** One answer of the GPS. The errors are in metres, as the phone tells them. */
data class Fix(val latitude: Double, val longitude: Double, val errorM: Double, val altitude: Double? = null, val altitudeErrorM: Double? = null)

/** The middle of many answers from one place. It never leaves this phone. */
data class Spot(val latitude: Double, val longitude: Double, val errorM: Double, val altitude: Double?, val altitudeErrorM: Double)

/** The straight way from the start to the finish. The true length is probably within [errorM]. */
data class SlopeLength(val metres: Int, val errorM: Int)

/**
 * Better answers count more. The error stays the usual one of an answer: all
 * answers of a few seconds are wrong in the same direction, so many of them do
 * not make it smaller.
 */
internal fun List<Fix>.middle(): Spot {
    fun average(of: List<Fix>, error: (Fix) -> Double, value: (Fix) -> Double): Double {
        val weights = of.map { 1 / error(it).coerceAtLeast(1.0).pow(2) }
        return of.zip(weights).sumOf { (fix, weight) -> value(fix) * weight } / weights.sum()
    }
    val high = filter { it.altitude != null }
    val altitudeError = { fix: Fix -> fix.altitudeErrorM ?: UNKNOWN_ALTITUDE_ERROR_M }
    return Spot(
        latitude = average(this, Fix::errorM, Fix::latitude),
        longitude = average(this, Fix::errorM, Fix::longitude),
        errorM = map(Fix::errorM).average(),
        altitude = if (high.isEmpty()) null else average(high, altitudeError) { it.altitude ?: 0.0 },
        altitudeErrorM = if (high.isEmpty()) 0.0 else high.map(altitudeError).average(),
    )
}

/** Null when the two places are too close together for a useful number. */
internal fun slopeLength(start: Spot, finish: Spot): SlopeLength? {
    val flat = flatDistance(start, finish)
    val drop = if (start.altitude != null && finish.altitude != null) start.altitude - finish.altitude else 0.0
    val length = hypot(flat, drop)
    if (length < SHORTEST_M) return null
    // How much each error changes the length depends on how steep it is.
    val error = hypot(flat / length * hypot(start.errorM, finish.errorM), drop / length * hypot(start.altitudeErrorM, finish.altitudeErrorM))
    return SlopeLength((length / STEP_M).roundToInt() * STEP_M, error.roundToInt().coerceAtLeast(1))
}

/** Along the surface of the earth, without the height. */
private fun flatDistance(a: Spot, b: Spot): Double {
    val (north, south) = Math.toRadians(a.latitude) to Math.toRadians(b.latitude)
    val east = Math.toRadians(b.longitude - a.longitude)
    val half = sin((south - north) / 2).pow(2) + cos(north) * cos(south) * sin(east / 2).pow(2)
    return 2 * EARTH_RADIUS_M * asin(sqrt(half))
}

private const val EARTH_RADIUS_M = 6_371_000.0
private const val UNKNOWN_ALTITUDE_ERROR_M = 20.0
private const val SHORTEST_M = 50.0

/** Single metres would look more exact than they are. */
private const val STEP_M = 10
