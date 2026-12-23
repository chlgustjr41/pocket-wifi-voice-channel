package dev.wifivc.app.ui.chat

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.wifivc.app.R
import dev.wifivc.app.room.ChatLine
import dev.wifivc.app.room.LineKind
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlinx.coroutines.flow.drop

@Composable
fun ChatScreen(model: ChatViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    // What arrives while the app is in the pocket is not read yet.
    val shown by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val unread = ui?.unread ?: 0
    LaunchedEffect(shown, unread) {
        if (unread > 0 && shown.isAtLeast(Lifecycle.State.RESUMED)) model.markRead()
    }
    ui?.let { ChatContent(it, model::type, model::send, model::loadOlder, model::askForPin) }
}

@Composable
internal fun ChatContent(ui: ChatUi, onType: (String) -> Unit, onSend: () -> Unit, onOlder: () -> Unit, onPin: () -> Unit) {
    Screen(stringResource(R.string.chat_title), onBack = null, scrolls = false) {
        Lines(ui, onOlder, Modifier.weight(1f))
        when (ui.access) {
            ChatAccess.Open -> Input(ui, onType, onSend)
            ChatAccess.NeedsPin -> {
                Notice(stringResource(R.string.chat_need_pin), LocalPalette.current.warn, R.drawable.ic_lock)
                GloveButton(stringResource(R.string.pin_enter), R.drawable.ic_unlock, onPin, Modifier.fillMaxWidth())
            }
            ChatAccess.Offline -> Notice(stringResource(R.string.chat_offline), LocalPalette.current.card, R.drawable.ic_signal_off)
        }
    }
}

@Composable
private fun Lines(ui: ChatUi, onOlder: () -> Unit, modifier: Modifier) {
    // Opens at the newest message.
    val end = (if (ui.hasOlder) 1 else 0) + ui.lines.size - 1
    val state = rememberLazyListState(end.coerceAtLeast(0))
    // Whether the rider is at the end after the last time a finger moved the list.
    var following by remember { mutableStateOf(true) }
    val newest = ui.lines.lastOrNull()?.key
    LaunchedEffect(state) {
        // The first value comes before anybody has moved the list.
        snapshotFlow { state.isScrollInProgress }.drop(1).collect { moving ->
            if (!moving) following = state.layoutInfo.let { it.visibleItemsInfo.lastOrNull()?.index == it.totalItemsCount - 1 }
        }
    }
    LaunchedEffect(newest) {
        if (following && ui.lines.isNotEmpty()) state.scrollToItem(end)
    }
    LazyColumn(modifier.fillMaxWidth(), state, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ui.hasOlder) {
            item(key = "older") {
                GloveButton(
                    stringResource(if (ui.loadingOlder) R.string.chat_loading else R.string.chat_older),
                    R.drawable.ic_up,
                    onOlder,
                    Modifier.fillMaxWidth(),
                    height = Sizes.indoorTouch,
                    enabled = !ui.loadingOlder,
                )
            }
        }
        if (ui.lines.isEmpty()) item(key = "empty") { Text(stringResource(R.string.chat_empty), color = LocalPalette.current.quiet) }
        itemsIndexed(ui.lines, key = { _, line -> line.key }) { index, line -> Line(line, ui.lines.getOrNull(index - 1), ui.myName) }
    }
}

/** My messages are on the right in the main color. Everybody else is on the left, with a name. */
@Composable
private fun Line(line: ChatLine, before: ChatLine?, myName: String) {
    val palette = LocalPalette.current
    when (line.kind) {
        LineKind.Listening -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_headphones, size = 20.dp)
            Hint(stringResource(R.string.chat_listening, line.from))
        }
        // From the app itself, so it is on nobody's side.
        LineKind.Race -> HubCard(line, R.drawable.ic_flag)
        LineKind.Info -> HubCard(line, R.drawable.ic_info)
        LineKind.Voice, LineKind.Web, LineKind.Private -> {
            val mine = line.isMine(myName)
            val you = stringResource(R.string.chat_you)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = if (mine) SIDE else 0.dp, end = if (mine) 0.dp else SIDE)
                    .semantics(mergeDescendants = true) { if (mine) stateDescription = you },
                Arrangement.spacedBy(4.dp),
                if (mine) Alignment.End else Alignment.Start,
            ) {
                if (!mine && !line.goesOnAfter(before)) {
                    Row(Modifier.padding(start = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Text(line.from, Modifier.weight(1f, fill = false), color = palette.quiet, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (line.kind == LineKind.Web) Marker(R.drawable.ic_globe, R.string.chat_web)
                        if (line.kind == LineKind.Private) Marker(R.drawable.ic_lock, R.string.chat_private)
                    }
                }
                Bubble(line, mine)
            }
        }
    }
}

/** What the hub writes: a title, then one fact in each line, and some room between the parts. */
@Composable
private fun HubCard(line: ChatLine, @DrawableRes icon: Int) {
    val card = hubCard(line.text)
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon)
            Text(card.title, Modifier.weight(1f), style = Type.title)
            Hint(clockTime(line.at))
        }
        card.parts.forEach { part -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { part.forEach { CardRow(it) } } }
    }
}

@Composable
private fun CardRow(line: CardLine) = when (line) {
    is CardLine.Plain -> Text(line.text)
    is CardLine.Place -> Fact(line.name, line.time)
    is CardLine.Command -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(line.word, Modifier.widthIn(min = COMMAND), style = Type.strong)
        Text(line.about, Modifier.weight(1f))
    }
}

@Composable
private fun Bubble(line: ChatLine, mine: Boolean) {
    val palette = LocalPalette.current
    val paint = if (mine) palette.main else palette.card
    val shape = if (mine) RoundedCornerShape(ROUND, ROUND, TAIL, ROUND) else RoundedCornerShape(ROUND, ROUND, ROUND, TAIL)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            Modifier.clip(shape).background(paint.area).border(1.dp, if (mine) paint.area else palette.line, shape).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(line.text, Modifier.align(Alignment.Start))
            Text(clockTime(line.at), style = Type.hint)
        }
    }
}

@Composable
private fun Marker(@DrawableRes icon: Int, @StringRes word: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, size = 20.dp)
        Text(stringResource(word), style = Type.hint)
    }
}

@Composable
private fun Input(ui: ChatUi, onType: (String) -> Unit, onSend: () -> Unit) {
    val canSend = ui.draft.isNotBlank() && !ui.sending
    Column(Modifier.fillMaxWidth().padding(bottom = Sizes.gap), Arrangement.spacedBy(6.dp)) {
        if (ui.draft.length > MAX_CHAT_CHARS - COUNTER_FROM) Hint(stringResource(R.string.chat_left, MAX_CHAT_CHARS - ui.draft.length))
        // With big letters the field grows, and the button with it.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(Sizes.gap)) {
            Field(
                stringResource(R.string.chat_input),
                ui.draft,
                onType,
                Modifier.weight(1f),
                keyboard = KeyboardOptions(imeAction = ImeAction.Send),
                actions = KeyboardActions(onSend = { if (canSend) onSend() }),
                labelAbove = false,
            )
            GloveButton(stringResource(R.string.chat_send), R.drawable.ic_send, onSend, Modifier.fillMaxHeight(), height = Sizes.indoorTouch, enabled = canSend)
        }
    }
}

private const val COUNTER_FROM = 100

/** Free on the other side, so that the sides are easy to see. */
private val SIDE = 56.dp
private val ROUND = 18.dp
private val TAIL = 4.dp

/** The longest command fits, so that the explanations begin at the same place. */
private val COMMAND = 132.dp
