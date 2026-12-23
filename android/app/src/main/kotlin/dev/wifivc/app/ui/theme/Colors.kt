package dev.wifivc.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** A color for an area and the color for text on it. Each pair has a contrast of at least 7:1. */
@Immutable
data class Paint(val area: Color, val text: Color)

@Immutable
data class Palette(
    val isDark: Boolean,
    val screen: Paint,
    val card: Paint,
    /** Hints and other text that matters less, on a screen or a card. */
    val quiet: Color,
    /** Borders. Thick and dark in bright light. */
    val line: Color,
    val plain: Paint,
    val main: Paint,
    /** Somebody talks. */
    val talk: Paint,
    val warn: Paint,
    val danger: Paint,
    /** The talk zone while nobody presses it. */
    val ready: Paint,
    /** Only what the host can use has this color. */
    val host: Paint,
    /** Small colored parts without text, for example how far a song is. */
    val accent: Color = main.area,
)

/** For night, fog and indoors. */
val Night = Palette(
    isDark = true,
    screen = Paint(Color(0xFF15122B), Color(0xFFF6F4FF)),
    card = Paint(Color(0xFF262149), Color(0xFFF6F4FF)),
    quiet = Color(0xFFD0CBF0),
    line = Color(0xFF7A72B8),
    plain = Paint(Color(0xFF332D5E), Color(0xFFF6F4FF)),
    main = Paint(Color(0xFFFFD166), Color(0xFF2A1E00)),
    talk = Paint(Color(0xFF5BE49B), Color(0xFF04261A)),
    warn = Paint(Color(0xFFFFA057), Color(0xFF2B1200)),
    danger = Paint(Color(0xFFFF9AA8), Color(0xFF2B0610)),
    ready = Paint(Color(0xFF3B3470), Color(0xFFF6F4FF)),
    host = Paint(Color(0xFF5FE0E6), Color(0xFF002B2E)),
)

/** For sun on snow. */
val Snow = Palette(
    isDark = false,
    screen = Paint(Color(0xFFFFFDF8), Color(0xFF1A1530)),
    card = Paint(Color(0xFFF4F0E7), Color(0xFF1A1530)),
    quiet = Color(0xFF423B5E),
    line = Color(0xFF1A1530),
    plain = Paint(Color(0xFFFFFFFF), Color(0xFF1A1530)),
    main = Paint(Color(0xFF7A4200), Color(0xFFFFFFFF)),
    talk = Paint(Color(0xFF0B5D2E), Color(0xFFFFFFFF)),
    warn = Paint(Color(0xFFFFAE57), Color(0xFF241000)),
    danger = Paint(Color(0xFF8F1212), Color(0xFFFFFFFF)),
    ready = Paint(Color(0xFFFFD166), Color(0xFF1A1530)),
    host = Paint(Color(0xFF00565C), Color(0xFFFFFFFF)),
)
