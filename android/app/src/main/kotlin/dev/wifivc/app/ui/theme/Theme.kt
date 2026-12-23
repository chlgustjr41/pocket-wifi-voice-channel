package dev.wifivc.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wifivc.app.settings.ThemeChoice

/** The sizes that the rider can choose for the whole app, in percent. */
val SIZE_CHOICES = listOf(80, 90, 100, 110, 120)

/** Sizes for hands in gloves. The numbers come from the specification, section 9.1. */
object Sizes {
    /** The smallest thing to touch while riding. */
    val touch = 72.dp
    /** Main actions. */
    val mainTouch = 96.dp
    /** Controls that are used indoors, without gloves. */
    val indoorTouch = 56.dp
    val gap = 16.dp
    val edge = 16.dp
    val corner = 20.dp
    val icon = 28.dp
    val bigIcon = 40.dp
    /** Big enough to hit without looking, and still small enough to see who is here. */
    const val TALK_ZONE_SHARE = 0.24f
    val talkZone = 168.dp
    /** A panel takes the place of the talk zone and may be higher. */
    const val PANEL_SHARE = 0.66f
    /** The box of the music and the race. The riders stay in sight above it. */
    const val MEDIA_SHARE = 0.58f
}

object Type {
    private val base = TextStyle(lineBreak = LineBreak.Heading)

    // Full lines, and no line break inside a Korean word.
    private val reading = LineBreak.Paragraph.copy(wordBreak = LineBreak.WordBreak.Phrase)

    val body = TextStyle(lineBreak = reading, fontSize = 20.sp, lineHeight = 27.sp)
    val strong = body.copy(fontWeight = FontWeight.Bold)
    val title = base.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
    val name = base.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
    val banner = base.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Black)
    val zone = base.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Black)
    val talk = base.copy(fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Black)

    /** The words below the icons of the bottom bar. Five of them have to fit. */
    val tab = body.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)

    /** Hints on screens that are used indoors. */
    val hint = body.copy(fontSize = 18.sp, lineHeight = 25.sp)
}

private const val LARGEST_FONT_SCALE = 1.5f

val LocalPalette = staticCompositionLocalOf { Night }

@Composable
fun ThemeChoice.palette(): Palette = when (this) {
    ThemeChoice.Auto -> if (isSystemInDarkTheme()) Night else Snow
    ThemeChoice.Snow -> Snow
    ThemeChoice.Night -> Night
}

@Composable
fun WiFiVcTheme(palette: Palette, sizePercent: Int = 100, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val scale = sizePercent.coerceIn(SIZE_CHOICES.first(), SIZE_CHOICES.last()) / 100f
    // Only dialogs, text fields and switches of the library look at these.
    val scheme = (if (palette.isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = palette.main.area,
        onPrimary = palette.main.text,
        background = palette.screen.area,
        onBackground = palette.screen.text,
        surface = palette.screen.area,
        onSurface = palette.screen.text,
        surfaceVariant = palette.card.area,
        onSurfaceVariant = palette.quiet,
        outline = palette.line,
        error = palette.danger.area,
        onError = palette.danger.text,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalContentColor provides palette.screen.text,
            LocalTextStyle provides Type.body,
            LocalTextSelectionColors provides TextSelectionColors(palette.main.area, palette.main.area.copy(alpha = 0.3f)),
            LocalDensity provides Density(density.density * scale, density.fontScale.coerceAtMost(LARGEST_FONT_SCALE)),
            content = content,
        )
    }
}
