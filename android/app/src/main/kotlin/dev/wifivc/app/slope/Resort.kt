package dev.wifivc.app.slope

import dev.wifivc.app.settings.Slope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class Level {
    @SerialName("easy")
    Easy,

    @SerialName("intermediate")
    Intermediate,

    @SerialName("advanced")
    Advanced,

    @SerialName("expert")
    Expert,

    @SerialName("unknown")
    Unknown,
}

/** A place on the map. [up] is the height in metres. */
data class Point(val latitude: Double, val longitude: Double, val up: Double? = null)

/** One way down. Without a [line] the host can choose it, but the app cannot recognize it. */
@Serializable
data class Run(
    val id: String,
    val name: String,
    val level: Level = Level.Unknown,
    val metres: Int,
    val dropM: Int? = null,
    /** Somebody has compared the length with a second source. */
    val checked: Boolean = false,
    /** From the top to the bottom: latitude, longitude and, where it is known, the height. */
    val line: List<List<Double>> = emptyList(),
) {
    @Transient
    val points: List<Point> = line.filter { it.size >= 2 }.map { Point(it[0], it[1], it.getOrNull(2)) }

    /** What the race needs. */
    val slope: Slope get() = Slope(name, metres)

    /** Height for each 100 m of way, or null when the drop is not known. */
    val steepness: Int? get() = dropM?.takeIf { metres > 0 && it >= 0 }?.let { (it * 100.0 / metres).roundToInt() }
}

@Serializable
data class Lift(val name: String = "", val line: List<List<Double>> = emptyList()) {
    @Transient
    val points: List<Point> = line.filter { it.size >= 2 }.map { Point(it[0], it[1]) }
}

@Serializable
data class Resort(
    val id: String,
    val name: String,
    val region: String = "",
    val latitude: Double,
    val longitude: Double,
    val runs: List<Run> = emptyList(),
    val lifts: List<Lift> = emptyList(),
    /** The corners of the picture of the ground: south, west, north, east. Only resorts from the app have one. */
    val picture: List<Double>? = null,
) {
    val center: Point get() = Point(latitude, longitude)

    /** A run with the same id takes the place of the old one. */
    fun with(run: Run): Resort = copy(runs = (runs.filter { it.id != run.id } + run).sortedBy { it.name.lowercase() })

    fun without(run: String): Resort = copy(runs = runs.filter { it.id != run })
}

/** An id that is not in [taken], made from a name in any language. */
internal fun newId(name: String, taken: Collection<String>): String {
    val word = name.lowercase().map { if (it.isLetterOrDigit()) it else '-' }.joinToString("").trim('-').ifEmpty { "new" }
    return generateSequence(1) { it + 1 }.map { if (it == 1) word else "$word-$it" }.first { it !in taken }
}

/** Metres to the east and to the north of one place. Exact enough within a resort. */
internal class Ground(private val middle: Point) {
    private val east = METRES_PER_DEGREE * cos(middle.latitude * PI / 180)

    fun x(longitude: Double) = (longitude - middle.longitude) * east

    fun y(latitude: Double) = (latitude - middle.latitude) * METRES_PER_DEGREE

    companion object {
        const val METRES_PER_DEGREE = 6_371_000 * PI / 180
    }
}

internal fun metresBetween(a: Point, b: Point): Double = Ground(a).let { hypot(it.x(b.longitude), it.y(b.latitude)) }

/** A run on the ground, ready for many questions about the nearest place on it. */
internal class Track(val run: Run, ground: Ground) {
    private val x = DoubleArray(run.points.size) { ground.x(run.points[it].longitude) }
    private val y = DoubleArray(run.points.size) { ground.y(run.points[it].latitude) }
    private val start = DoubleArray(x.size).also { for (i in 1 until it.size) it[i] = it[i - 1] + hypot(x[i] - x[i - 1], y[i] - y[i - 1]) }

    /** On the map, without the height. */
    val length: Double get() = start.last()

    /** [away]: metres to the line. [along]: how far down the nearest place of the line is. */
    class Nearest(val away: Double, val along: Double)

    fun nearest(px: Double, py: Double): Nearest {
        var away = Double.MAX_VALUE
        var along = 0.0
        for (i in 1 until x.size) {
            val dx = x[i] - x[i - 1]
            val dy = y[i] - y[i - 1]
            val long = dx * dx + dy * dy
            val t = if (long == 0.0) 0.0 else (((px - x[i - 1]) * dx + (py - y[i - 1]) * dy) / long).coerceIn(0.0, 1.0)
            val d = hypot(px - x[i - 1] - t * dx, py - y[i - 1] - t * dy)
            if (d < away) {
                away = d
                along = start[i - 1] + t * (start[i] - start[i - 1])
            }
        }
        return Nearest(away, along)
    }

    fun toTop(px: Double, py: Double): Double = hypot(px - x[0], py - y[0])
}

/** [away]: metres to the nearest place of the run. [toTop]: metres to where it begins. */
data class NearRun(val run: Run, val away: Int, val toTop: Int)

/** Every run that has a line, the nearest first. */
internal fun List<Run>.near(here: Point): List<NearRun> {
    val ground = Ground(here)
    return filter { it.points.size >= 2 }.map { run ->
        val track = Track(run, ground)
        NearRun(run, track.nearest(0.0, 0.0).away.roundToInt(), track.toTop(0.0, 0.0).roundToInt())
    }.sortedBy { it.away }
}
