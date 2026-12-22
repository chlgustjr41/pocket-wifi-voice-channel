package dev.wifivc.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

val Corner = RoundedCornerShape(Sizes.corner)

/** An area with a color, a border and the right text color inside. */
@Composable
fun Modifier.painted(paint: Paint, border: Dp = 2.dp): Modifier =
    clip(Corner).background(paint.area).border(BorderStroke(border, LocalPalette.current.line), Corner)

@Composable
fun AppIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Dp = Sizes.icon) =
    Icon(painterResource(icon), contentDescription = null, modifier = modifier.size(size))

/** The normal button: icon and words, at least 72 dp high. */
@Composable
fun GloveButton(
    text: String,
    @DrawableRes icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    paint: Paint = LocalPalette.current.plain,
    height: Dp = Sizes.touch,
    enabled: Boolean = true,
    cue: Cue? = Cue.Press,
) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier
                .shade(enabled)
                .painted(paint)
                .gloveClick(enabled, cue = cue, onClick = onClick)
                .heightIn(min = height)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) AppIcon(icon)
            Text(text, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** For the most important action of a screen: full width and at least 96 dp high. */
@Composable
fun MainButton(
    text: String,
    @DrawableRes icon: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    paint: Paint = LocalPalette.current.main,
    enabled: Boolean = true,
) = GloveButton(text, icon, onClick, modifier.fillMaxWidth(), paint, Sizes.mainTouch, enabled)

/** A square with a big icon and one word below it. */
@Composable
fun IconButton(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    paint: Paint = LocalPalette.current.plain,
    enabled: Boolean = true,
    badge: Int = 0,
) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            modifier
                .shade(enabled)
                .painted(paint)
                .gloveClick(enabled, onClick = onClick)
                .defaultMinSize(Sizes.touch, Sizes.touch)
                .padding(6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                AppIcon(icon)
                if (badge > 0) Badge(badge, Modifier.align(Alignment.TopEnd))
            }
            Text(text, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** A small number for what is new. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    val danger = LocalPalette.current.danger
    val spoken = stringResource(R.string.unread, count)
    Box(
        modifier
            .semantics { contentDescription = spoken }
            .clip(Corner)
            .background(danger.area)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > MAX_BADGE) "$MAX_BADGE+" else count.toString(), Modifier.clearAndSetSemantics { }, color = danger.text, style = Type.strong)
    }
}

/** Minus, the value, plus. There are no sliders, because gloves cannot use them. */
@Composable
fun Stepper(
    label: String,
    value: String,
    onLess: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    canLess: Boolean = true,
    canMore: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Type.strong)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
            IconButton(stringResource(R.string.less), R.drawable.ic_minus, onLess, Modifier.weight(1f), enabled = canLess)
            Text(
                value,
                Modifier.weight(1f).semantics { stateDescription = label },
                style = Type.title,
                textAlign = TextAlign.Center,
            )
            IconButton(stringResource(R.string.more), R.drawable.ic_plus, onMore, Modifier.weight(1f), enabled = canMore)
        }
    }
}

/** Paler while it cannot be used. */
internal fun Modifier.shade(enabled: Boolean) = alpha(if (enabled) 1f else DISABLED)

private const val DISABLED = 0.45f
private const val MAX_BADGE = 99
