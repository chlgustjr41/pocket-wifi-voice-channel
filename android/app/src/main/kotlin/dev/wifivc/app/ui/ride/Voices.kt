package dev.wifivc.app.ui.ride

import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

/** The last levels of everybody who speaks, by id, the newest last. From 0 to 1. */
data class Voices(private val levels: Map<String, List<Float>> = emptyMap()) {
    fun of(id: String): List<Float> = levels[id] ?: SILENCE

    /** One moment later. Somebody who has been quiet for a while is no longer in it. */
    fun next(now: Map<String, Float>): Voices {
        val ids = levels.keys + now.keys
        return Voices(ids.associateWith { of(it).drop(1) + (now[it] ?: 0f) }.filterValues { all -> all.any { it > 0f } })
    }

    companion object {
        const val BARS = 9
        const val EVERY_MS = 80L
        private val SILENCE = List(BARS) { 0f }
    }
}

/** Shows how loud somebody speaks. [levels] is read while drawing, so only this gets drawn again. */
@Composable
internal fun VoiceBars(levels: () -> List<Float>, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier) {
        val bars = levels()
        val step = size.width / bars.size
        val thick = step * 0.6f
        bars.forEachIndexed { index, level ->
            val high = (size.height * level).coerceAtLeast(thick)
            drawRoundRect(
                color,
                Offset(index * step + (step - thick) / 2, (size.height - high) / 2),
                Size(thick, high),
                CornerRadius(thick / 2),
                alpha = if (level > 0f) 1f else 0.35f,
            )
        }
    }
}
