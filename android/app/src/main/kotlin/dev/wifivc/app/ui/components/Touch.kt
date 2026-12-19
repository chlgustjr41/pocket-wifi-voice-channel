package dev.wifivc.app.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.settings.TouchGuard

/** Plays a sound and a vibration. Every action gives one, because riders do not look. */
val LocalCues = staticCompositionLocalOf<(Cue) -> Unit> { {} }

/** Which touches come from water, a sleeve or a pocket and not from a finger. */
val LocalTouchGuard = staticCompositionLocalOf { TouchGuard() }

/** Waits for a touch that does not start on the edge of the screen. */
internal suspend fun AwaitPointerEventScope.awaitRealDown(edge: Float, width: Float, place: () -> LayoutCoordinates?): PointerInputChange {
    while (true) {
        val down = awaitFirstDown()
        val x = place()?.takeIf { it.isAttached }?.localToWindow(down.position)?.x
        if (x == null || x in edge..width - edge) return down
        waitForUpOrCancellation()
    }
}

/** Waits until the whole hand is gone. */
internal suspend fun AwaitPointerEventScope.awaitAllUp() {
    do {
        val event = awaitPointerEvent()
    } while (event.changes.any { it.pressed })
}

/** Like `clickable`, but made for gloves, wet screens and sleeves. */
@Composable
fun Modifier.gloveClick(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    label: String? = null,
    cue: Cue? = Cue.Press,
    onClick: () -> Unit,
): Modifier {
    val guard = LocalTouchGuard.current
    val play = LocalCues.current
    val width = LocalWindowInfo.current.containerSize.width.toFloat()
    val interactions = remember { MutableInteractionSource() }
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val act by rememberUpdatedState {
        cue?.let(play)
        onClick()
    }
    return this
        .onGloballyPositioned { place = it }
        .indication(interactions, ripple())
        .semantics(mergeDescendants = true) {
            if (role != null) this.role = role
            if (enabled) {
                onClick(label) {
                    act()
                    true
                }
            } else {
                disabled()
            }
        }
        .pointerInput(enabled, guard, width) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitRealDown(guard.edgeDp.dp.toPx(), width) { place }
                val press = PressInteraction.Press(down.position)
                interactions.tryEmit(press)
                val up = waitForUpOrCancellation()
                interactions.tryEmit(if (up == null) PressInteraction.Cancel(press) else PressInteraction.Release(press))
                if (up != null && up.uptimeMillis - down.uptimeMillis >= guard.shortestTouchMs) {
                    up.consume()
                    act()
                }
            }
        }
}
