package dev.wifivc.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import dev.wifivc.app.R
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlin.math.abs

/** Asks once more before something that cannot be undone. */
@Composable
fun ConfirmCard(question: String, yes: String, onYes: () -> Unit, onNo: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Card(modifier, paint = palette.warn) {
        Text(question, style = Type.strong)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap)) {
            GloveButton(stringResource(R.string.cancel), R.drawable.ic_close, onNo, Modifier.weight(1f))
            GloveButton(yes, R.drawable.ic_check, onYes, Modifier.weight(1f), paint = palette.danger)
        }
    }
}

/** A button for something that is on or off. The word says which, the color and the icon show it. */
@Composable
fun ToggleButton(text: String, @DrawableRes icon: Int, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = Sizes.touch) {
    val palette = LocalPalette.current
    GloveButton(text, icon, onClick, modifier, paint = if (on) palette.main else palette.plain, height = height)
}

/** A [Stepper] for a list of allowed values. [text] is the current value in words. */
@Composable
fun ListStepper(label: String, text: String, values: List<Int>, value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Stepper(
        label,
        text,
        onLess = { onChange(values.moved(value, -1)) },
        onMore = { onChange(values.moved(value, 1)) },
        modifier,
        canLess = value > values.first(),
        canMore = value < values.last(),
    )
}

/** The value one step further in a sorted list. A value that is not in the list counts as the nearest one. */
fun List<Int>.moved(from: Int, by: Int): Int {
    val nearest = indices.minBy { abs(this[it] - from) }
    return this[(nearest + by).coerceIn(indices)]
}
