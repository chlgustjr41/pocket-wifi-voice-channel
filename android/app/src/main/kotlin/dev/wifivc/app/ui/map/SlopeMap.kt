package dev.wifivc.app.ui.map

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toSize
import dev.wifivc.app.slope.Fix
import dev.wifivc.app.slope.Ground
import dev.wifivc.app.slope.Level
import dev.wifivc.app.slope.Point
import dev.wifivc.app.slope.Resort
import dev.wifivc.app.slope.Run
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.Type
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The colors of the signs on American slopes. Black would not be seen at night, so there it is white. */
internal fun Level.color(palette: Palette): Color = when (this) {
    Level.Easy -> if (palette.isDark) Color(0xFF5BE49B) else Color(0xFF0B7A3B)
    Level.Intermediate -> if (palette.isDark) Color(0xFF7DB8FF) else Color(0xFF0B57C4)
    Level.Advanced, Level.Expert -> palette.screen.text
    Level.Unknown -> palette.quiet
}

/** What part of the map is on the screen. North is always up. */
@Stable
internal class MapView {
    private var size by mutableStateOf(Size.Zero)
    private var bounds = Rect.Zero
    private var middle by mutableStateOf(Offset.Unspecified)
    private var zoom by mutableFloatStateOf(1f)

    /** Pixels for each metre when everything is on the screen. */
    private val whole: Float get() = if (bounds.isEmpty || size == Size.Zero) 1f else MARGIN * min(size.width / bounds.width, size.height / bounds.height)
    private val scale: Float get() = whole * zoom
    val isClose: Boolean get() = zoom >= NAMES_FROM

    fun resize(new: Size) {
        size = new
    }

    fun show(all: Rect) {
        bounds = all
        middle = all.center
        zoom = 1f
    }

    /** [y] counts to the north, the screen to the south. */
    fun toScreen(x: Float, y: Float): Offset = if (middle.isSpecified) Offset((x - middle.x) * scale + size.width / 2, (middle.y - y) * scale + size.height / 2) else Offset.Zero

    fun pixels(metres: Float): Float = metres * scale

    fun move(finger: Offset, by: Offset, factor: Float) {
        if (!middle.isSpecified) return
        val fromMiddle = finger - Offset(size.width / 2, size.height / 2)
        val before = scale
        zoom = (zoom * factor).coerceIn(1f, CLOSEST)
        // The place under the fingers stays under them.
        val shift = fromMiddle * (1 / before - 1 / scale)
        goTo(middle.x + shift.x - by.x / scale, middle.y - shift.y + by.y / scale)
    }

    fun zoomBy(factor: Float) = move(Offset(size.width / 2, size.height / 2), Offset.Zero, factor)

    fun goTo(x: Float, y: Float) {
        middle = Offset(x.coerceIn(bounds.left, bounds.right), y.coerceIn(bounds.top, bounds.bottom))
    }

    fun lookAt(x: Float, y: Float) {
        zoom = max(zoom, NAMES_FROM)
        goTo(x, y)
    }

    companion object {
        private const val MARGIN = 0.9f
        private const val CLOSEST = 16f
        private const val NAMES_FROM = 2.5f
    }
}

/** The ground of a resort seen from an airplane. It comes with the app, so it needs no internet. */
@Composable
private fun rememberPicture(resort: Resort, show: Boolean): ImageBitmap? {
    val assets = LocalContext.current.assets
    val hasPicture = show && resort.picture?.size == CORNERS
    return produceState<ImageBitmap?>(null, resort.id, hasPicture) {
        value = if (!hasPicture) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    // Half the memory, and nobody sees the difference behind the lines.
                    val small = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                    assets.open("resorts/${resort.id}.jpg").use { BitmapFactory.decodeStream(it, null, small) }?.asImageBitmap()
                } catch (e: IOException) {
                    null.also { Log.w("SlopeMap", "no picture of ${resort.id}", e) }
                }
            }
        }
    }.value
}

/** Lines in metres around the middle of the resort. */
private class Drawing(resort: Resort) {
    val ground = Ground(resort.center)
    val runs: List<Pair<Run, List<Offset>>> = resort.runs.filter { it.points.size >= 2 }.map { it to it.points.map(::place) }
    val lifts: List<List<Offset>> = resort.lifts.filter { it.points.size >= 2 }.map { it.points.map(::place) }
    val bounds: Rect = (runs.flatMap { it.second } + lifts.flatten()).let { all ->
        if (all.isEmpty()) {
            Rect(-NOTHING_M, -NOTHING_M, NOTHING_M, NOTHING_M)
        } else {
            Rect(all.minOf { it.x }, all.minOf { it.y }, all.maxOf { it.x }, all.maxOf { it.y }).inflate(EDGE_M)
        }
    }

    /** Where the picture of the ground belongs. North is the bottom of the rectangle, because y counts to the north. */
    val picture: Rect? = resort.picture?.takeIf { it.size == CORNERS }?.let { (south, west, north, east) ->
        Rect(place(Point(south, west)), place(Point(north, east)))
    }

    fun place(point: Point) = Offset(ground.x(point.longitude).toFloat(), ground.y(point.latitude).toFloat())

    private companion object {
        const val NOTHING_M = 500f
        const val EDGE_M = 40f
    }
}

/** All runs of a resort from above, drawn from the saved lines, so it needs no internet. Two fingers zoom, a touch chooses a run. */
@Composable
internal fun SlopeMap(resort: Resort, chosen: Run?, here: Fix?, showPicture: Boolean, view: MapView, words: String, onChoose: (Run?) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val drawing = remember(resort) { Drawing(resort) }
    val picture = rememberPicture(resort, showPicture)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val choose by rememberUpdatedState(onChoose)
    LaunchedEffect(resort.id, drawing.bounds) { view.show(drawing.bounds) }
    LaunchedEffect(chosen?.id) {
        chosen?.points?.takeIf { it.isNotEmpty() }?.let { points -> drawing.place(points[points.size / 2]).let { view.lookAt(it.x, it.y) } }
    }
    Canvas(
        modifier
            .fillMaxSize()
            .semantics { contentDescription = words }
            .onSizeChanged { view.resize(it.toSize()) }
            .pointerInput(view) { detectTransformGestures { finger, by, zoom, _ -> view.move(finger, by, zoom) } }
            .pointerInput(view, drawing) {
                detectTapGestures { finger ->
                    val nearest = drawing.runs.minByOrNull { (_, line) -> line.awayFrom(finger, view) }
                    choose(nearest?.first?.takeIf { nearest.second.awayFrom(finger, view) <= FINGER.toPx() })
                }
            },
    ) {
        if (picture != null) drawing.picture?.let { ground ->
            val from = view.toScreen(ground.left, ground.bottom)
            val to = view.toScreen(ground.right, ground.top)
            drawImage(picture, dstOffset = from.round(), dstSize = IntSize((to.x - from.x).roundToInt(), (to.y - from.y).roundToInt()))
            // A little fog, so that the runs stay the clearest thing.
            drawRect(palette.screen.area.copy(alpha = 0.3f), from, Size(to.x - from.x, to.y - from.y))
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        for (lift in drawing.lifts) drawLine(if (picture == null) palette.quiet else palette.screen.text, view.toScreen(lift[0].x, lift[0].y), view.toScreen(lift.last().x, lift.last().y), 1.5.dp.toPx(), pathEffect = dash)
        fun draw(run: Run, line: List<Offset>, color: Color, width: Float) {
            val path = Path()
            line.forEachIndexed { i, place -> view.toScreen(place.x, place.y).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            // On forest and rock a line needs an edge.
            if (picture != null) drawPath(path, palette.screen.area, style = Stroke(width + 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val effect = if (run.level == Level.Expert) PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx())) else null
            drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
        }
        for ((run, line) in drawing.runs) draw(run, line, run.level.color(palette), 3.dp.toPx())
        drawing.runs.firstOrNull { it.first.id == chosen?.id }?.let { (run, line) ->
            draw(run, line, palette.main.area, 9.dp.toPx())
            draw(run, line, run.level.color(palette), 3.dp.toPx())
            val top = view.toScreen(line[0].x, line[0].y)
            drawCircle(palette.main.area, 8.dp.toPx(), top)
            drawCircle(palette.main.text, 4.dp.toPx(), top)
        }
        val taken = mutableListOf<Rect>()
        val named = drawing.runs.filter { view.isClose || it.first.id == chosen?.id }.sortedBy { it.first.id != chosen?.id }
        for ((run, line) in named) {
            val at = line[line.size / 2].let { view.toScreen(it.x, it.y) }
            if (at.x !in 0f..size.width || at.y !in 0f..size.height) continue
            val color = if (run.id == chosen?.id) palette.main else palette.card
            label(measurer, run.name, at, color.area, color.text, taken)
        }
        if (here != null) {
            val at = drawing.place(Point(here.latitude, here.longitude)).let { view.toScreen(it.x, it.y) }
            drawCircle(palette.host.area.copy(alpha = 0.25f), max(view.pixels(here.errorM.toFloat().coerceAtMost(WORST_CIRCLE_M)), 12.dp.toPx()), at)
            drawCircle(palette.screen.area, 9.dp.toPx(), at)
            drawCircle(palette.host.area, 7.dp.toPx(), at)
        }
    }
}

/** A name, but only where no other name is. */
private fun DrawScope.label(measurer: TextMeasurer, name: String, at: Offset, area: Color, color: Color, taken: MutableList<Rect>) {
    val text = measurer.measure(name, Type.hint, maxLines = 1)
    val space = 4.dp.toPx()
    val wide = text.size.width + 2 * space
    val left = (at.x - wide / 2).coerceIn(0f, max(0f, size.width - wide))
    val top = (at.y - text.size.height / 2f).coerceIn(0f, max(0f, size.height - text.size.height))
    val box = Rect(left, top, left + wide, top + text.size.height)
    if (taken.any { it.overlaps(box) }) return
    taken += box
    drawRoundRect(area.copy(alpha = 0.88f), box.topLeft, box.size, CornerRadius(space))
    drawText(text, color, Offset(left + space, top))
}

private fun List<Offset>.awayFrom(finger: Offset, view: MapView): Float = zipWithNext { a, b ->
    val from = view.toScreen(a.x, a.y)
    val way = view.toScreen(b.x, b.y) - from
    val long = way.getDistanceSquared()
    val t = if (long == 0f) 0f else (((finger - from).x * way.x + (finger - from).y * way.y) / long).coerceIn(0f, 1f)
    (finger - from - way * t).getDistance()
}.min()

private val FINGER = 28.dp
private const val CORNERS = 4
private const val WORST_CIRCLE_M = 200f
