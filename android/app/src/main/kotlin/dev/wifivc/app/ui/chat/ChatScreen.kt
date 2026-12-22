package dev.wifivc.app.ui.chat

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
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
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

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
    val state = rememberLazyListState()
    // Whether the rider is at the end after the last time a finger moved the list.
    var following by remember { mutableStateOf(true) }
    val newest = ui.lines.lastOrNull()?.key
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving) following = state.layoutInfo.let { it.visibleItemsInfo.lastOrNull()?.index == it.totalItemsCount - 1 }
        }
    }
    LaunchedEffect(newest) {
        if (following && ui.lines.isNotEmpty()) state.scrollToItem((if (ui.hasOlder) 1 else 0) + ui.lines.size - 1)
    }
    LazyColumn(modifier.fillMaxWidth(), state, verticalArrangement = Arrangement.spacedBy(Sizes.gap)) {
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
        items(ui.lines, key = { it.key }) { Line(it, ui.myName) }
    }
}

@Composable
private fun Line(line: ChatLine, myName: String) {
    if (line.kind == LineKind.Listening) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_headphones)
            Hint(stringResource(R.string.chat_listening, line.from), Modifier.weight(1f))
        }
        return
    }
    Card(paint = if (line.kind == LineKind.Race) LocalPalette.current.main else LocalPalette.current.card) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val mine = line.kind == LineKind.Voice && line.from == myName
            Text(if (mine) stringResource(R.string.chat_you) else line.from, Modifier.weight(1f, fill = false), style = Type.strong)
            Text(clockTime(line.at), style = Type.hint)
            when (line.kind) {
                LineKind.Web -> Marker(R.drawable.ic_globe, R.string.chat_web)
                LineKind.Private -> Marker(R.drawable.ic_lock, R.string.chat_private)
                LineKind.Race -> AppIcon(R.drawable.ic_flag, size = 20.dp)
                LineKind.Voice, LineKind.Listening -> Unit
            }
        }
        Text(line.text)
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
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.Top) {
        Field(
            stringResource(R.string.chat_input),
            ui.draft,
            onType,
            Modifier.weight(1f),
            hint = if (ui.draft.length > MAX_CHAT_CHARS - COUNTER_FROM) stringResource(R.string.chat_left, MAX_CHAT_CHARS - ui.draft.length) else null,
            keyboard = KeyboardOptions(imeAction = ImeAction.Send),
            actions = KeyboardActions(onSend = { if (canSend) onSend() }),
        )
        GloveButton(stringResource(R.string.chat_send), R.drawable.ic_send, onSend, Modifier.padding(top = 4.dp), height = Sizes.indoorTouch, enabled = canSend)
    }
}

private const val COUNTER_FROM = 100
