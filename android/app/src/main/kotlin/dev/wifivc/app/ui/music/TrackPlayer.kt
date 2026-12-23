package dev.wifivc.app.ui.music

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.PlayerAction

/** The cover of the song. Only the phone that plays has it, so the others see a note in the accent. */
@Composable
internal fun Cover(art: ImageBitmap?, look: MusicLook, size: Dp, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Crossfade(art, modifier.size(size).clip(RoundedCornerShape(look.coverCorner)), label = "cover") { picture ->
        if (picture != null) {
            Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            val shade = Brush.linearGradient(listOf(lerp(palette.card.area, palette.accent, 0.55f), palette.card.area))
            Box(Modifier.fillMaxSize().background(shade), Alignment.Center) { AppIcon(R.drawable.ic_music, size = size * 0.4f) }
        }
    }
}

/** How far the song is. Only this part is drawn again while the song plays. */
@Composable
internal fun Progress(lengthMs: Long, look: MusicLook?, position: () -> Long) {
    val palette = LocalPalette.current
    val positionMs = position()
    val time = stringResource(R.string.music_time, clockText(positionMs), clockText(lengthMs))
    val share = if (lengthMs > 0) (positionMs.toFloat() / lengthMs).coerceIn(0f, 1f) else 0f
    val description = stringResource(R.string.music_progress)
    val thick = look?.barHeight ?: 8.dp
    val hasKnob = look?.barKnob == true
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(KNOB)
                .semantics {
                    contentDescription = description
                    stateDescription = time
                }
                .drawBehind {
                    val high = thick.toPx()
                    val top = Offset(0f, (size.height - high) / 2)
                    val round = CornerRadius(high / 2)
                    drawRoundRect(palette.quiet.copy(alpha = 0.35f), top, Size(size.width, high), round)
                    drawRoundRect(palette.accent, top, Size(size.width * share, high), round)
                    val half = size.height / 2
                    if (hasKnob) drawCircle(palette.screen.text, half, Offset((size.width * share).coerceIn(half, size.width - half), half))
                },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(clockText(positionMs), color = palette.quiet, style = Type.hint)
            Text(clockText(lengthMs), color = palette.quiet, style = Type.hint)
        }
    }
}

/** Flat icons around a round play button. [left] and [right] are for one more on each side. */
@Composable
internal fun Transport(playing: Boolean, onAction: (PlayerAction) -> Unit, left: @Composable RowScope.() -> Unit = {}, right: @Composable RowScope.() -> Unit = {}) {
    val main = LocalPalette.current.main
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        left()
        FlatIcon(R.string.music_previous, R.drawable.ic_prev) { onAction(PlayerAction.Previous) }
        Flat(stringResource(if (playing) R.string.action_pause else R.string.action_play), { onAction(if (playing) PlayerAction.Pause else PlayerAction.Play) }) {
            CompositionLocalProvider(LocalContentColor provides main.text) {
                Box(Modifier.size(Sizes.touch).clip(CircleShape).background(main.area), Alignment.Center) {
                    AppIcon(if (playing) R.drawable.ic_pause else R.drawable.ic_play, size = Sizes.bigIcon)
                }
            }
        }
        FlatIcon(R.string.action_next, R.drawable.ic_next) { onAction(PlayerAction.Next) }
        right()
    }
}

@Composable
private fun RowScope.FlatIcon(text: Int, @DrawableRes icon: Int, onClick: () -> Unit) = Flat(stringResource(text), onClick) { AppIcon(icon, size = 36.dp) }

/** A button without a box. Its area is still as big as every other one. */
@Composable
internal fun RowScope.Flat(spoken: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.weight(1f).height(PLAY).clip(Corner).gloveClick(onClick = onClick).semantics { contentDescription = spoken },
        Alignment.Center,
    ) { content() }
}

private val KNOB = 16.dp
private val PLAY = 80.dp
