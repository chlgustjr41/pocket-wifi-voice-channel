package dev.wifivc.app.ui.ride

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.LocalCues
import dev.wifivc.app.ui.components.awaitAllUp
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Type

internal const val UNLOCK_MS = 2_000

/** Takes the place of the talk zone while the phone is in a pocket. */
@Composable
fun UnlockZone(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val play = LocalCues.current
    var holding by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(holding) {
        if (holding) {
            progress.animateTo(1f, tween(UNLOCK_MS, easing = LinearEasing))
            play(Cue.Unmuted)
            onUnlock()
        } else {
            progress.snapTo(0f)
        }
    }
    CompositionLocalProvider(LocalContentColor provides palette.card.text) {
        Column(
            modifier
                .painted(palette.card, border = 4.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick {
                        onUnlock()
                        true
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        holding = true
                        try {
                            awaitAllUp()
                        } finally {
                            holding = false
                        }
                    }
                }
                .fillMaxSize()
                .padding(16.dp),
            Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(RING)) {
                    val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                    val inset = stroke.width / 2
                    val area = size.copy(size.width - stroke.width, size.height - stroke.width)
                    drawArc(palette.line, 0f, FULL_TURN, false, Offset(inset, inset), area, style = stroke)
                    drawArc(palette.main.area, START_ANGLE, FULL_TURN * progress.value, false, Offset(inset, inset), area, style = stroke)
                }
                AppIcon(R.drawable.ic_lock, size = 56.dp)
            }
            Text(stringResource(R.string.unlock), style = Type.name, textAlign = TextAlign.Center)
        }
    }
}

private val RING = 148.dp
private const val FULL_TURN = 360f
private const val START_ANGLE = -90f
