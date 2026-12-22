package dev.wifivc.app.slope

import kotlin.math.roundToInt

/** Slope maps use all of these. */
enum class LengthUnit(val symbol: String, internal val metres: Double) {
    Metre("m", 1.0),
    Kilometre("km", 1000.0),
    Foot("ft", 0.3048),
}

/** What the hub takes, see `COURSE_M` there. */
private val POSSIBLE_M = 10..20_000

/**
 * Reads a length the way people copy it: "1250", "1,250", "1.250" or "1.25".
 * Null when it is no number, or no length of a slope.
 */
internal fun metresOf(typed: String, unit: LengthUnit): Int? {
    val text = typed.filterNot { it.isWhitespace() || it == '\u00a0' }
    val marks = text.filter { it == '.' || it == ',' }
    val last = text.lastIndexOfAny(charArrayOf('.', ','))
    val hasDecimals = when {
        marks.isEmpty() -> false
        // "1,250.5": the last one is the decimal point.
        marks.toSet().size == 2 -> true
        marks.length > 1 -> false
        // Nobody gives metres or feet with three decimals, but "1.250 km" is common.
        else -> unit == LengthUnit.Kilometre || text.length - last - 1 != THOUSAND_DIGITS
    }
    val whole = if (hasDecimals) text.take(last) else text
    val decimals = if (hasDecimals) text.drop(last + 1) else ""
    val digits = whole.filterNot { it == '.' || it == ',' }
    if (digits.isEmpty() || digits.length > MOST_DIGITS || !(digits + decimals).all { it in '0'..'9' }) return null
    return ("$digits.${decimals}0".toDouble() * unit.metres).roundToInt().takeIf { it in POSSIBLE_M }
}

private const val THOUSAND_DIGITS = 3
private const val MOST_DIGITS = 6
