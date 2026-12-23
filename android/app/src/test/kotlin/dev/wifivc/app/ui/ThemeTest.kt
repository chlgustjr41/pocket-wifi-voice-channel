package dev.wifivc.app.ui

import dev.wifivc.app.ui.music.MusicLook
import dev.wifivc.app.ui.music.with
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.wifivc.app.ui.theme.Night
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.Snow
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bright light and gloves: every text must be easy to read. */
class ThemeTest {
    private val palettes = mapOf("Night" to Night, "Snow" to Snow).flatMap { (name, palette) ->
        listOf(name to palette) + MusicLook.entries.map { "$name $it" to palette.with(it) }
    }.toMap()

    private fun contrast(a: Color, b: Color): Double {
        val high = maxOf(a.luminance(), b.luminance()).toDouble()
        val low = minOf(a.luminance(), b.luminance()).toDouble()
        return (high + 0.05) / (low + 0.05)
    }

    private fun Palette.paints() = mapOf("screen" to screen, "card" to card, "plain" to plain, "main" to main, "talk" to talk, "warn" to warn, "danger" to danger, "ready" to ready) + MusicLook.entries.associate { "$it" to it.brand }

    @Test
    fun everyPaintHasContrastOfAtLeast7() {
        for ((name, palette) in palettes) {
            for ((paint, colors) in palette.paints()) {
                val ratio = contrast(colors.area, colors.text)
                assertTrue("$name $paint has only $ratio", ratio >= 7.0)
            }
        }
    }

    @Test
    fun quietTextIsReadableOnTheScreenAndOnCards() {
        for ((name, palette) in palettes) {
            for ((place, paint) in mapOf("screen" to palette.screen, "card" to palette.card)) {
                val ratio = contrast(paint.area, palette.quiet)
                assertTrue("$name quiet text on $place has only $ratio", ratio >= 7.0)
            }
        }
    }

    @Test
    fun theTwoPalettesAreOneDarkAndOneBright() {
        assertTrue(Night.isDark)
        assertTrue(!Snow.isDark)
    }

    @Test
    fun theContrastFunctionKnowsBlackOnWhite() {
        assertTrue(contrast(Color.Black, Color.White) > 20.9)
    }
}
