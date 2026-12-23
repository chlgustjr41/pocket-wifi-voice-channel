package dev.wifivc.app.ui.music

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Palette

/**
 * The music apps that we know by name. While one of them plays, our player looks like
 * the player of that app: its surfaces, its shapes, and its color only as an accent.
 */
enum class MusicLook(
    val title: String,
    val app: String,
    /** The color of the brand, for the button that opens the app. */
    internal val brand: Paint,
    internal val coverCorner: Dp,
    internal val barHeight: Dp,
    /** A round knob at the end of the bar. */
    internal val barKnob: Boolean,
    /** The title of the song that plays has the accent in the list. Otherwise its row is lighter. */
    internal val accentTitle: Boolean,
) {
    YouTubeMusic("YouTube Music", "com.google.android.apps.youtube.music", Paint(Color(0xFFB0001C), Color.White), 12.dp, 8.dp, barKnob = false, accentTitle = false),
    Spotify("Spotify", "com.spotify.music", Paint(Color(0xFF1ED760), Color.Black), 8.dp, 5.dp, barKnob = true, accentTitle = true),
}

/** Every phone in the group gets only the name of the app, not what is installed on the phone of the host. */
internal fun musicLook(name: String?): MusicLook? = MusicLook.entries.firstOrNull { it.title.equals(name?.trim(), ignoreCase = true) }

/** The surfaces of [look]. What warns, and what is only for the host, stays as it is. */
internal fun Palette.with(look: MusicLook?): Palette = when (look) {
    null -> this
    MusicLook.YouTubeMusic -> if (isDark) {
        copy(
            screen = Paint(Color(0xFF0A0A0A), Color.White),
            card = Paint(Color(0xFF1D1D1D), Color.White),
            quiet = Color(0xFFC6C6C6),
            line = Color(0xFF4A4A4A),
            plain = Paint(Color(0xFF2E2E2E), Color.White),
            main = Paint(Color.White, Color(0xFF0A0A0A)),
            accent = Color(0xFFFF0033),
        )
    } else {
        copy(
            screen = Paint(Color.White, Color(0xFF0F0F0F)),
            card = Paint(Color(0xFFF2F2F2), Color(0xFF0F0F0F)),
            quiet = Color(0xFF404040),
            line = Color(0xFF1A1A1A),
            plain = Paint(Color.White, Color(0xFF0F0F0F)),
            main = Paint(Color(0xFF0F0F0F), Color.White),
            accent = Color(0xFFD90026),
        )
    }
    MusicLook.Spotify -> if (isDark) {
        copy(
            screen = Paint(Color(0xFF121212), Color.White),
            card = Paint(Color(0xFF1F1F1F), Color.White),
            quiet = Color(0xFFBDBDBD),
            line = Color(0xFF4D4D4D),
            plain = Paint(Color(0xFF2A2A2A), Color.White),
            main = Paint(Color(0xFF1ED760), Color.Black),
            accent = Color(0xFF1ED760),
        )
    } else {
        copy(
            screen = Paint(Color.White, Color(0xFF121212)),
            card = Paint(Color(0xFFF0F0F0), Color(0xFF121212)),
            quiet = Color(0xFF3D3D3D),
            line = Color(0xFF121212),
            plain = Paint(Color.White, Color(0xFF121212)),
            main = Paint(Color(0xFF0A5A2A), Color.White),
            accent = Color(0xFF0A5A2A),
        )
    }
}

/** Shows [content] in the style of the music app. */
@Composable
internal fun InMusicColors(look: MusicLook?, content: @Composable () -> Unit) {
    val palette = LocalPalette.current.with(look)
    CompositionLocalProvider(LocalPalette provides palette, LocalContentColor provides palette.screen.text, content = content)
}

/** The apps that are on this phone. */
internal fun Context.musicLooks(): List<MusicLook> = MusicLook.entries.filter { packageManager.getLaunchIntentForPackage(it.app) != null }

/** [look], or the music app that the phone has chosen, or a question which one. */
internal fun Context.openMusicApp(look: MusicLook?): Boolean {
    val known = look?.let { packageManager.getLaunchIntentForPackage(it.app) }
    val intent = known ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
    return try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
