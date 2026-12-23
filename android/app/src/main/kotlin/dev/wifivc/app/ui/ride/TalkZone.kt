package dev.wifivc.app.ui.ride

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.LocalTouchGuard
import dev.wifivc.app.ui.components.awaitAllUp
import dev.wifivc.app.ui.components.awaitRealDown
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.TalkMode
import kotlinx.coroutines.withTimeout

class ZoneActions(
    val join: () -> Unit,
    val explain: () -> Unit,
    val openWifi: () -> Unit,
    val allowMic: () -> Unit,
    val unmute: () -> Unit,
    val mute: () -> Unit,
    val talk: (down: Boolean) -> Unit,
    val toggleTalk: () -> Unit,
)

private class Face(val paint: Paint, @param:DrawableRes val icon: Int, val word: String, val hint: String? = null)

/** The lower part of the Ride screen: one very big button. */
@Composable
fun TalkZone(zone: Zone, actions: ZoneActions, modifier: Modifier = Modifier) {
    val face = zone.face()
    val touch = when (zone) {
        is Zone.Join -> Modifier.gloveClick(onClick = actions.join)
        is Zone.Joining -> Modifier
        is Zone.WrongWifi -> Modifier.gloveClick(onClick = actions.openWifi)
        is Zone.Trouble -> Modifier.gloveClick(onClick = if (zone.problem == LinkProblem.NoAnswer) actions.join else actions.explain)
        Zone.AllowMic -> Modifier.gloveClick(onClick = actions.allowMic)
        // Muting has its own sound.
        is Zone.Muted -> Modifier.gloveClick(cue = null, onClick = actions.unmute)
        is Zone.Talk -> when (zone.mode) {
            TalkMode.HOLD, TalkMode.TAP -> Modifier.holdToTalk(actions.talk, actions.toggleTalk)
            TalkMode.VOICE -> Modifier.gloveClick(cue = null, onClick = actions.mute)
        }
    }
    CompositionLocalProvider(LocalContentColor provides face.paint.text) {
        Column(
            modifier
                .painted(face.paint, border = 4.dp)
                .then(touch)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .fillMaxWidth()
                .padding(14.dp),
            Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            AppIcon(face.icon, size = 48.dp)
            Text(face.word, style = Type.zone, textAlign = TextAlign.Center)
            if (face.hint != null) Text(face.hint, style = Type.strong, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Zone.face(): Face {
    val palette = LocalPalette.current
    return when (this) {
        is Zone.Join -> Face(palette.main, R.drawable.ic_headphones, stringResource(R.string.zone_join), server.title())
        Zone.Joining -> Face(palette.card, R.drawable.ic_signal, stringResource(R.string.zone_joining), stringResource(R.string.zone_joining_hint))
        is Zone.WrongWifi -> Face(
            palette.warn,
            R.drawable.ic_signal_off,
            stringResource(if (problem == WifiProblem.NoWifi) R.string.zone_no_wifi else R.string.zone_other_wifi),
            if (group == null) stringResource(R.string.zone_wifi_hint) else stringResource(R.string.zone_wifi_hint_name, group),
        )
        is Zone.Trouble -> Face(palette.danger, R.drawable.ic_alert, problem.title(), stringResource(if (problem == LinkProblem.NoAnswer) R.string.zone_retry_hint else R.string.zone_trouble_hint))
        Zone.AllowMic -> Face(palette.warn, R.drawable.ic_mic, stringResource(R.string.zone_allow_mic), stringResource(R.string.reason_microphone))
        is Zone.Muted -> Face(
            palette.warn,
            if (deafened) R.drawable.ic_deafened else R.drawable.ic_mic_off,
            stringResource(if (deafened) R.string.status_silent else R.string.zone_muted),
            stringResource(R.string.zone_muted_hint),
        )
        is Zone.Talk -> if (onAir) {
            Face(palette.talk, R.drawable.ic_wave, stringResource(R.string.zone_talking), stringResource(R.string.zone_stop_tap).takeIf { mode == TalkMode.TAP })
        } else {
            when (mode) {
                TalkMode.HOLD -> Face(palette.ready, R.drawable.ic_mic, stringResource(R.string.zone_hold))
                TalkMode.TAP -> Face(palette.ready, R.drawable.ic_mic, stringResource(R.string.zone_tap))
                TalkMode.VOICE -> Face(palette.ready, R.drawable.ic_mic, stringResource(R.string.zone_voice), stringResource(R.string.zone_voice_hint))
            }
        }
    }
}

/** Reacts to any part of a hand, and ends only when the whole hand is gone. */
@Composable
private fun Modifier.holdToTalk(onTalk: (Boolean) -> Unit, onToggle: () -> Unit): Modifier {
    val guard = LocalTouchGuard.current
    val width = LocalWindowInfo.current.containerSize.width.toFloat()
    val talk by rememberUpdatedState(onTalk)
    val toggle by rememberUpdatedState(onToggle)
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var down by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        // The zone can disappear under the hand, for example when the connection breaks.
        onDispose { if (down) talk(false) }
    }
    return this
        .onGloballyPositioned { place = it }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick {
                toggle()
                true
            }
        }
        .pointerInput(guard, width) {
            awaitEachGesture {
                awaitRealDown(guard.edgeDp.dp.toPx(), width) { place }
                if (!staysDown(guard.shortestTouchMs.toLong())) return@awaitEachGesture
                down = true
                talk(true)
                try {
                    awaitAllUp()
                } finally {
                    down = false
                    talk(false)
                }
            }
        }
}

/** False when the touch ends before [millis], as a drop of water does. */
private suspend fun AwaitPointerEventScope.staysDown(millis: Long): Boolean = try {
    withTimeout(millis) {
        awaitAllUp()
        false
    }
} catch (_: PointerEventTimeoutCancellationException) {
    true
}
