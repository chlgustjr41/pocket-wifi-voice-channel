package dev.wifivc.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

/** Rows that belong together, in one box with thin lines between them. */
@Composable
fun Group(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, color = palette.quiet, style = Type.strong)
        Column(
            Modifier.fillMaxWidth().clip(Corner).background(palette.line).border(2.dp, palette.line, Corner).padding(2.dp),
            Arrangement.spacedBy(1.dp),
            content = content,
        )
    }
}

/** A row of a [Group] that opens another page. */
@Composable
fun LinkRow(title: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, value: String? = null, paint: Paint = LocalPalette.current.card) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier.fillMaxWidth().background(paint.area).gloveClick(onClick = onClick).rowSize(),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            RowWords(title, icon, value)
            AppIcon(R.drawable.ic_forward, size = 22.dp)
        }
    }
}

/** A row of a [Group] that opens in place. What is rarely needed stays closed, and [value] says how it is set. */
@Composable
fun FoldRow(title: String, @DrawableRes icon: Int, value: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "turn")
    val state = stringResource(if (open) R.string.fold_open else R.string.fold_closed)
    Column(Modifier.fillMaxWidth().background(palette.card.area)) {
        CompositionLocalProvider(LocalContentColor provides palette.card.text) {
            Row(
                Modifier.fillMaxWidth().gloveClick { open = !open }.semantics { stateDescription = state }.rowSize(),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                RowWords(title, icon, value.takeUnless { open })
                AppIcon(R.drawable.ic_down, Modifier.rotate(turn), size = 22.dp)
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), Arrangement.spacedBy(14.dp), content = content)
            }
        }
    }
}

/** A row of a [Group] with anything in it, for example a switch. */
@Composable
fun PlainRow(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    CompositionLocalProvider(LocalContentColor provides palette.card.text) {
        Column(Modifier.fillMaxWidth().background(palette.card.area).padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), content = content)
    }
}

private fun Modifier.rowSize() = heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp)

@Composable
private fun RowScope.RowWords(title: String, @DrawableRes icon: Int, value: String?) {
    AppIcon(icon)
    Column(Modifier.weight(1f)) {
        Text(title, style = Type.strong)
        if (!value.isNullOrBlank()) Hint(value)
    }
}

/** A few short choices side by side. The chosen one has a check mark and a color. */
@Composable
fun <T> Segments(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier, height: Dp = Sizes.indoorTouch, role: Role = Role.RadioButton) {
    val palette = LocalPalette.current
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) ->
            val isChosen = value == chosen
            val paint = if (isChosen) palette.main else palette.plain
            CompositionLocalProvider(LocalContentColor provides paint.text) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .painted(paint)
                        .gloveClick(role = role) { onChoose(value) }
                        .semantics { selected = isChosen }
                        .heightIn(min = height)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    Arrangement.Center,
                    Alignment.CenterHorizontally,
                ) {
                    if (isChosen) AppIcon(R.drawable.ic_check, size = 20.dp)
                    Text(text, style = Type.strong, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A button with only an icon. The words are for screen readers. */
@Composable
fun BareButton(text: String, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, paint: Paint = LocalPalette.current.plain, height: Dp = Sizes.touch, enabled: Boolean = true) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier
                .shade(enabled)
                .painted(paint)
                .gloveClick(enabled, onClick = onClick)
                .semantics { contentDescription = text }
                .heightIn(min = height)
                .widthIn(min = Sizes.touch),
            Arrangement.Center,
            Alignment.CenterVertically,
        ) { AppIcon(icon, size = 32.dp) }
    }
}

/** The music for these ears only, in one line: on or off, quieter, how loud, louder. */
@Composable
fun MyVolume(on: Boolean, level: Int, onOn: (Boolean) -> Unit, onLevel: (Int) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val label = stringResource(R.string.music_my_volume)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        Text(label, color = palette.quiet, style = Type.strong)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            BareButton(stringResource(if (on) R.string.music_on else R.string.music_off), if (on) R.drawable.ic_volume else R.drawable.ic_volume_off, { onOn(!on) }, Modifier.weight(1f), if (on) palette.plain else palette.warn)
            BareButton(stringResource(R.string.ride_music_less), R.drawable.ic_minus, { onLevel(level - 1) }, Modifier.weight(1f), enabled = on && level > 0)
            Text(
                stringResource(R.string.level_value, if (on) level else 0, AppSettings.MAX_LEVEL),
                Modifier.weight(1f).semantics { stateDescription = label },
                style = Type.title,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            // Louder also means "I want to hear it again".
            BareButton(stringResource(R.string.ride_music_more), R.drawable.ic_plus, { if (on) onLevel(level + 1) else onOn(true) }, Modifier.weight(1f), enabled = !on || level < AppSettings.MAX_LEVEL)
        }
    }
}
