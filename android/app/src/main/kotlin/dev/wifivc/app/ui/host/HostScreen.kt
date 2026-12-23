package dev.wifivc.app.ui.host

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.LinkRow
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.NumberInput
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.model.ChatKeep

internal class HostActions(
    val start: () -> Unit,
    val stop: () -> Unit,
    val newPin: () -> Unit,
    val setPin: (String) -> Unit,
    val change: ((HostChoice) -> HostChoice) -> Unit,
    val openPage: () -> Unit,
    val clearChat: () -> Unit,
)

@Composable
fun HostScreen(go: (Place) -> Unit, model: HostViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val actions = HostActions(
        start = model::start,
        stop = model::stop,
        newPin = model::newPin,
        setPin = model::setPin,
        change = model::change,
        openPage = { model.pageUrl()?.let { if (!context.openInBrowser(it)) model.noBrowser() } },
        clearChat = model::clearChat,
    )
    ui?.let { HostContent(it, actions, go) }
}

private fun Context.openInBrowser(address: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** The channel page for the riders, and what only the host does. The music has its own tab. */
@Composable
internal fun HostContent(ui: HostUi, actions: HostActions, go: (Place) -> Unit) {
    val palette = LocalPalette.current
    val status = ui.status
    Screen(stringResource(R.string.host_title), onBack = null) {
        if (status != null) {
            ChannelPage(ui, status, actions)
        } else if (ui.ready) {
            MainButton(stringResource(R.string.host_become), R.drawable.ic_host, actions.start, paint = palette.host)
            Hint(stringResource(R.string.host_what))
        } else {
            Notice(stringResource(R.string.host_not_ready), palette.warn, R.drawable.ic_signal_off)
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            val one = Modifier.weight(1f).fillMaxHeight()
            IconButton(stringResource(R.string.host_router), R.drawable.ic_router, { go(Place.Router) }, one, palette.host)
            IconButton(stringResource(R.string.race_title), R.drawable.ic_flag, { go(Place.Race) }, one, palette.host)
            IconButton(stringResource(R.string.riders_title), R.drawable.ic_users, { go(Place.Riders) }, one, palette.host)
        }
        Group {
            // While hosting, the PIN is already big on the card above.
            FoldRow(stringResource(R.string.host_pin), R.drawable.ic_lock, if (ui.choice.pinOn) ui.choice.pin.takeIf { status == null } else stringResource(R.string.host_pin_off)) {
                SwitchRow(stringResource(R.string.host_pin_ask), ui.choice.pinOn, { on -> actions.change { it.copy(pinOn = on) } }, hint = stringResource(R.string.host_pin_ask_hint))
                if (ui.choice.pinOn) Pin(ui.choice.pin, actions)
            }
            FoldRow(stringResource(R.string.host_chat), R.drawable.ic_chat, ui.choice.chatKeep.title()) { ChatHistory(ui, actions) }
            LinkRow(stringResource(R.string.resorts_title), R.drawable.ic_map, { go(Place.Resorts) })
            FoldRow(stringResource(R.string.host_advanced), R.drawable.ic_settings) { Advanced(ui, actions) }
        }
        if (status != null) StopHosting(actions.stop)
    }
}

/** Everything that a rider needs to come in: the code, the short address and the PIN. */
@Composable
private fun ChannelPage(ui: HostUi, status: HostStatus, actions: HostActions) {
    Card(title = stringResource(R.string.host_channel_page)) {
        GrowingCode(status.url, ui.choice.pin.takeIf { ui.choice.pinOn })
        Text(if (ui.choice.shortAddress) HostControl.SHORT_URL else status.url, style = Type.strong)
        if (ui.hasRouter && !ui.choice.shortAddress) Hint(stringResource(R.string.host_no_short))
        GloveButton(stringResource(R.string.host_open_page), R.drawable.ic_globe, actions.openPage, Modifier.fillMaxWidth())
    }
}

/** A touch makes the code as wide as the card. The PIN moves from its side to below it. */
@Composable
private fun GrowingCode(url: String, pin: String?) {
    var big by rememberSaveable { mutableStateOf(false) }
    val grown by animateFloatAsState(if (big) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow), label = "code")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth
        val small = (wide - Sizes.gap) / 2
        Column {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.align(Alignment.CenterEnd).width(small).alpha((1 - 2 * grown).coerceIn(0f, 1f))) { if (grown < 0.5f) JoinWords(pin) }
                QrCode(url, stringResource(R.string.host_qr), Modifier.width(lerp(small, wide, grown.coerceIn(0f, 1f))).gloveClick { big = !big })
            }
            AnimatedVisibility(big) { Column(Modifier.padding(top = 12.dp)) { JoinWords(pin) } }
        }
    }
}

@Composable
private fun JoinWords(pin: String?) {
    if (pin != null) {
        Text(stringResource(R.string.host_pin), style = Type.strong)
        Text(pin, style = Type.talk, maxLines = 1)
    }
    Hint(stringResource(R.string.host_qr_hint))
}

@Composable
private fun Pin(saved: String, actions: HostActions) {
    var pin by rememberSaveable(saved) { mutableStateOf(saved) }
    Field(
        stringResource(R.string.host_pin),
        pin,
        { typed ->
            pin = typed.filter(Char::isDigit).take(PIN_LENGTH)
            if (pin.length == PIN_LENGTH) actions.setPin(pin)
        },
        hint = stringResource(R.string.host_pin_hint),
        error = if (pin.isNotEmpty() && pin.length != PIN_LENGTH) stringResource(R.string.host_pin_error) else null,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
    GloveButton(stringResource(R.string.host_new_pin), R.drawable.ic_reload, actions.newPin, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
}

@Composable
private fun ChatKeep.title() = stringResource(
    when (this) {
        ChatKeep.ALWAYS -> R.string.host_chat_always
        ChatKeep.DAY -> R.string.host_chat_day
        ChatKeep.SESSION -> R.string.host_chat_session
    },
)

/** How long the chat stays, and a button to delete it now. */
@Composable
private fun ChatHistory(ui: HostUi, actions: HostActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val hints = mapOf(ChatKeep.DAY to R.string.host_chat_day_hint, ChatKeep.SESSION to R.string.host_chat_session_hint)
    Choices(
        ChatKeep.entries.map { keep -> Triple(keep, keep.title(), hints[keep]?.let { stringResource(it) }) },
        ui.choice.chatKeep,
        { keep -> actions.change { it.copy(chatKeep = keep) } },
    )
    if (ui.status == null) {
        Hint(stringResource(R.string.host_chat_not_hosting))
    } else if (asking) {
        ConfirmCard(
            stringResource(R.string.host_chat_clear_ask),
            stringResource(R.string.host_chat_clear),
            onYes = {
                asking = false
                actions.clearChat()
            },
            onNo = { asking = false },
        )
    } else {
        GloveButton(stringResource(R.string.host_chat_clear), R.drawable.ic_trash, { asking = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

@Composable
private fun Advanced(ui: HostUi, actions: HostActions) {
    val choice = ui.choice
    NumberInput(stringResource(R.string.host_listeners_max), choice.maxListeners, LISTENERS, { value -> actions.change { it.copy(maxListeners = value) } })
    SwitchRow(stringResource(R.string.host_offer_app), choice.offerApp, { on -> actions.change { it.copy(offerApp = on) } })
    val status = ui.status ?: return
    Column {
        Fact(stringResource(R.string.host_channel_page), status.url)
        Fact(stringResource(R.string.host_dj), stringResource(if (status.djOnline) R.string.host_dj_on else R.string.host_dj_off))
        Fact(stringResource(R.string.host_web_listeners), status.listeners.toString())
        Fact(stringResource(R.string.host_songs), status.songs.toString())
        Fact(stringResource(R.string.host_bitrate), stringResource(R.string.host_kbit, (status.musicBitrate / 1000u).toInt()))
        Fact(
            stringResource(R.string.host_limit),
            if (status.serverLimit == 0u) stringResource(R.string.host_limit_none) else stringResource(R.string.host_kbit, (status.serverLimit / 1000u).toInt()),
        )
        Fact(stringResource(R.string.host_missed), status.missedFrames.toString())
        Fact(stringResource(R.string.host_load), stringResource(R.string.percent, status.loadPercent.toInt()))
    }
}

@Composable
private fun StopHosting(onStop: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        ConfirmCard(
            stringResource(R.string.host_stop_ask),
            stringResource(R.string.host_stop),
            onYes = {
                asking = false
                onStop()
            },
            onNo = { asking = false },
        )
    } else {
        GloveButton(stringResource(R.string.host_stop), R.drawable.ic_leave, { asking = true }, Modifier.fillMaxWidth(), LocalPalette.current.danger)
    }
}

private const val PIN_LENGTH = 4
private val LISTENERS = 0..5
