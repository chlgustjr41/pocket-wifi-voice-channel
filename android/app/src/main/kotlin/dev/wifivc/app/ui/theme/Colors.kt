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
)

/** For night, fog and indoors. */
val Night = Palette(
    isDark = true,
    screen = Paint(Color(0xFF0A1420), Color(0xFFF2F7FB)),
    card = Paint(Color(0xFF12202F), Color(0xFFF2F7FB)),
    quiet = Color(0xFFB4C6D6),
    line = Color(0xFF45617D),
    plain = Paint(Color(0xFF1A2C3F), Color(0xFFF2F7FB)),
    main = Paint(Color(0xFF7CC4FF), Color(0xFF06121F)),
    talk = Paint(Color(0xFF4ADE80), Color(0xFF06121F)),
    warn = Paint(Color(0xFFFFC400), Color(0xFF06121F)),
    danger = Paint(Color(0xFFFF9C9C), Color(0xFF06121F)),
    ready = Paint(Color(0xFF16324D), Color(0xFFF2F7FB)),
)

/** For sun on snow. */
val Snow = Palette(
    isDark = false,
    screen = Paint(Color(0xFFFFFFFF), Color(0xFF0A1420)),
    card = Paint(Color(0xFFF1F5F9), Color(0xFF0A1420)),
    quiet = Color(0xFF33475B),
    line = Color(0xFF0A1420),
    plain = Paint(Color(0xFFFFFFFF), Color(0xFF0A1420)),
    main = Paint(Color(0xFF0A47B8), Color(0xFFFFFFFF)),
    talk = Paint(Color(0xFF085C2B), Color(0xFFFFFFFF)),
    warn = Paint(Color(0xFFFFD21F), Color(0xFF0A1420)),
    danger = Paint(Color(0xFF8F1212), Color(0xFFFFFFFF)),
    ready = Paint(Color(0xFFFFD21F), Color(0xFF0A1420)),
)
