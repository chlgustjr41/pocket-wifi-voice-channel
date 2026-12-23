package dev.wifivc.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlin.math.roundToInt

/**
 * A number in three ways: minus and plus for one [step], a wide bar to slide on, and
 * a touch on the bar to type it. Sliding goes on from the value and never jumps to
 * the finger, so a sleeve on the bar changes nothing.
 */
@Composable
fun NumberInput(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    step: Int = 1,
    hint: String? = null,
    format: @Composable (Int) -> String = { it.toString() },
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        if (typing) {
            TypeNumber(label, value, range) { typed ->
                typing = false
                if (typed != null && typed != value) onChange(typed)
            }
        } else {
            Text(label, style = Type.strong)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                BareButton(stringResource(R.string.less), R.drawable.ic_minus, { onChange((value - step).coerceIn(range)) }, enabled = value > range.first)
                SlideBar(label, value, range, step, onChange, format, { typing = true }, Modifier.weight(1f))
                BareButton(stringResource(R.string.more), R.drawable.ic_plus, { onChange((value + step).coerceIn(range)) }, enabled = value < range.last)
            }
        }
        if (hint != null) Hint(hint)
    }
}

/** The number gets big while a finger slides, because the finger covers a part of it. */
@Composable
private fun SlideBar(
    label: String,
    value: Int,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit,
    format: @Composable (Int) -> String,
    onType: () -> Unit,
    modifier: Modifier,
) {
    val palette = LocalPalette.current
    val change by rememberUpdatedState(onChange)
    var width by remember { mutableIntStateOf(1) }
    var sliding by remember { mutableStateOf(false) }
    var at by remember { mutableFloatStateOf(0f) }
    val shown = if (sliding) at.toStep(range, step) else value
    val text = format(shown)
    val track by animateDpAsState(if (sliding) 22.dp else 12.dp, label = "track")
    val drag = rememberDraggableState { pixels ->
        val before = at.toStep(range, step)
        at = (at + pixels / width * (range.last - range.first)).coerceIn(range.first.toFloat(), range.last.toFloat())
        val now = at.toStep(range, step)
        if (now != before) change(now)
    }
    CompositionLocalProvider(LocalContentColor provides palette.plain.text) {
        Column(
            modifier
                .painted(palette.plain)
                .onSizeChanged { width = it.width.coerceAtLeast(1) }
                .draggable(
                    drag,
                    Orientation.Horizontal,
                    onDragStarted = {
                        at = value.toFloat()
                        sliding = true
                    },
                    onDragStopped = { sliding = false },
                )
                .gloveClick(label = stringResource(R.string.number_type), onClick = onType)
                .semantics {
                    contentDescription = label
                    stateDescription = text
                    progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat())
                    setProgress { wanted ->
                        change(wanted.toStep(range, step))
                        true
                    }
                }
                .height(Sizes.touch),
            Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text(text, style = if (sliding) Type.zone else Type.title, maxLines = 1)
            }
            Box(Modifier.fillMaxWidth().height(track).background(palette.quiet.copy(alpha = 0.35f))) {
                val share = (shown - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)
                Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(palette.main.area))
            }
        }
    }
}

/** Gives null when there is no number to use. A number outside of [range] becomes the nearest one inside. */
@Composable
private fun TypeNumber(label: String, value: Int, range: IntRange, onDone: (Int?) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val done = { onDone(typedNumber(text, range)) }
    Row(Modifier.fillMaxWidth().heightIn(min = Sizes.touch), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Field(
            "$label (${range.first} – ${range.last})",
            text,
            { typed -> text = typed.filter { it.isDigit() || it == '-' }.take(LONGEST) },
            Modifier.weight(1f).focusRequester(focus),
            placeholder = value.toString(),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            actions = KeyboardActions(onDone = { done() }),
        )
        BareButton(stringResource(R.string.number_use), R.drawable.ic_check, done, paint = LocalPalette.current.main)
    }
}

/** Many keyboards for numbers have no minus. Where every value is below zero, it is not needed. */
internal fun typedNumber(text: String, range: IntRange): Int? {
    val number = text.toIntOrNull() ?: return null
    return (if (range.last <= 0 && number > 0) -number else number).coerceIn(range)
}

/** The nearest value that [step] can reach. */
internal fun Float.toStep(range: IntRange, step: Int): Int =
    (((this - range.first) / step).roundToInt() * step + range.first).coerceIn(range)

private const val LONGEST = 6
