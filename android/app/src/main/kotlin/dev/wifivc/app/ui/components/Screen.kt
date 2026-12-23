package dev.wifivc.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

/** Every screen except the Ride screen: a big way back, a title, and the content below. */
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scrolls: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxSize().background(palette.screen.area).safeDrawingPadding().padding(horizontal = Sizes.edge)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
            if (onBack != null) IconButton(stringResource(R.string.back), R.drawable.ic_back, onBack)
            Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.name)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier),
            verticalArrangement = Arrangement.spacedBy(Sizes.gap),
        ) {
            content()
            if (scrolls) Spacer(Modifier.height(Sizes.gap))
        }
    }
}

/** Things that belong together. */
@Composable
fun Card(modifier: Modifier = Modifier, title: String? = null, paint: Paint = LocalPalette.current.card, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(modifier.fillMaxWidth().painted(paint).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            if (title != null) Text(title, Modifier.semantics { heading() }, style = Type.title)
            content()
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = LocalPalette.current.quiet, style = Type.hint)

/** A message inside a screen: icon, words and color. */
@Composable
fun Notice(text: String, paint: Paint, @DrawableRes icon: Int, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(modifier.fillMaxWidth().painted(paint).padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            AppIcon(icon)
            Text(text, Modifier.weight(1f), style = Type.strong)
        }
    }
}

/** Name on the left, value on the right, or below when there is no room. */
@Composable
fun Fact(name: String, value: String, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.SpaceBetween) {
        Text(name, Modifier.padding(end = 12.dp), color = LocalPalette.current.quiet)
        Text(value, style = Type.strong)
    }
}

/** A line with a switch. The whole line reacts. */
@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, hint: String? = null, enabled: Boolean = true) {
    val play = LocalCues.current
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(checked, enabled, Role.Switch) {
                play(Cue.Press)
                onChange(it)
            }
            .heightIn(min = Sizes.indoorTouch),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, style = Type.strong)
            if (hint != null) Hint(hint)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

/** One of several, as a list of big lines. The chosen one has its own color. */
@Composable
fun <T> Choices(options: List<Triple<T, String, String?>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        options.forEach { (value, text, hint) ->
            val isChosen = value == chosen
            val paint = if (isChosen) palette.main else palette.plain
            CompositionLocalProvider(LocalContentColor provides paint.text) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .painted(paint)
                        .gloveClick(role = Role.RadioButton) { onChoose(value) }
                        .semantics { selected = isChosen }
                        .heightIn(min = Sizes.touch)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(text, style = Type.strong)
                        if (hint != null) Text(hint, style = Type.hint)
                    }
                }
            }
        }
    }
}

/**
 * A text field with its name above it and, if needed, what is wrong below it.
 * Without [labelAbove] the name is inside until somebody writes, and the field is as high as a button next to it.
 */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    secret: Boolean = false,
    placeholder: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
    labelAbove: Boolean = true,
) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth().then(if (labelAbove) Modifier else Modifier.semantics { contentDescription = label }),
            textStyle = Type.body,
            label = if (labelAbove) ({ Text(label, style = Type.hint) }) else null,
            placeholder = (placeholder ?: label.takeUnless { labelAbove })?.let { { Text(it, color = LocalPalette.current.quiet) } },
            isError = error != null,
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = keyboard,
            keyboardActions = actions,
            shape = Corner,
        )
        if (error != null) {
            Text(error, color = LocalPalette.current.danger.area, style = Type.strong)
        } else if (hint != null) {
            Hint(hint)
        }
    }
}
