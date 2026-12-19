package dev.wifivc.app.ui.prompts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.core.Message
import dev.wifivc.app.ui.AppViewModel
import dev.wifivc.app.ui.Prompt
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.text
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlinx.coroutines.delay

private const val PIN_LENGTH = 4
private const val MESSAGE_MS = 10_000L

/** Covers the screen until the rider has answered. */
@Composable
fun PromptScreen(prompt: Prompt, app: AppViewModel) {
    BackHandler { app.close(prompt) }
    when (prompt) {
        is Prompt.Pin -> PinPrompt(prompt, onPin = { app.answerPin(prompt, it) }, onLater = { app.close(prompt) })
        is Prompt.OtherHost -> OtherHostPrompt(prompt, onSwitch = { app.switchHost(prompt) }, onStay = { app.close(prompt) })
    }
}

/** Big number keys, because the keyboard of the phone is too small for gloves. */
@Composable
internal fun PinPrompt(prompt: Prompt.Pin, onPin: (String) -> Unit, onLater: () -> Unit) {
    val palette = LocalPalette.current
    var pin by remember(prompt) { mutableStateOf("") }
    val press = { digit: Char ->
        if (pin.length < PIN_LENGTH) pin += digit
        if (pin.length == PIN_LENGTH) onPin(pin)
    }
    Screen(stringResource(R.string.pin_title), onBack = null) {
        Text(stringResource(R.string.pin_ask, prompt.hostName))
        if (prompt.wasWrong) Notice(stringResource(R.string.refused_wrong_pin), palette.danger, R.drawable.ic_alert)
        val typed = stringResource(R.string.pin_typed, pin.length, PIN_LENGTH)
        Text(
            pin.padEnd(PIN_LENGTH, '–').toCharArray().joinToString("  "),
            Modifier.fillMaxWidth().semantics {
                contentDescription = typed
                liveRegion = LiveRegionMode.Polite
            },
            style = Type.talk,
            textAlign = TextAlign.Center,
        )
        listOf("123", "456", "789").forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap)) {
                row.forEach { digit -> GloveButton(digit.toString(), null, { press(digit) }, Modifier.weight(1f)) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap)) {
            GloveButton(stringResource(R.string.later), null, onLater, Modifier.weight(1f))
            GloveButton("0", null, { press('0') }, Modifier.weight(1f))
            GloveButton(stringResource(R.string.delete), null, { pin = pin.dropLast(1) }, Modifier.weight(1f), enabled = pin.isNotEmpty())
        }
        Text(stringResource(R.string.pin_without), color = palette.quiet)
    }
}

@Composable
internal fun OtherHostPrompt(prompt: Prompt.OtherHost, onSwitch: () -> Unit, onStay: () -> Unit) {
    Screen(stringResource(R.string.other_host_title), onBack = null) {
        Text(stringResource(if (prompt.iAmHost) R.string.other_host_text_for_host else R.string.other_host_text, prompt.hostName))
        MainButton(stringResource(if (prompt.iAmHost) R.string.other_host_hand_over else R.string.other_host_switch, prompt.hostName), R.drawable.ic_host, onSwitch)
        MainButton(stringResource(if (prompt.iAmHost) R.string.other_host_keep else R.string.other_host_stay), null, onStay, paint = LocalPalette.current.plain)
    }
}

/** A message over any screen. It goes away after a while, or when somebody touches it. */
@Composable
fun MessageBar(message: Message, onClose: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(message) {
        delay(MESSAGE_MS)
        onClose()
    }
    val palette = LocalPalette.current
    val paint = if (message is Message.Trouble) palette.danger else palette.main
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier
                .safeDrawingPadding()
                .padding(Sizes.edge)
                .fillMaxWidth()
                .painted(paint)
                .gloveClick(label = stringResource(R.string.close), onClick = onClose)
                .semantics { liveRegion = LiveRegionMode.Assertive }
                .heightIn(min = Sizes.touch)
                .padding(16.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            AppIcon(if (message is Message.Trouble) R.drawable.ic_alert else R.drawable.ic_info)
            val text = when (message) {
                is Message.Trouble -> message.problem.text()
                is Message.News -> stringResource(message.text, message.detail)
            }
            Text(text, Modifier.weight(1f), style = Type.strong)
            AppIcon(R.drawable.ic_close)
        }
    }
}
