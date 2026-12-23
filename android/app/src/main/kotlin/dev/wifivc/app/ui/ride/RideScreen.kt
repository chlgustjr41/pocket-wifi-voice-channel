package dev.wifivc.app.ui.ride

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.network.NameHidden
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.ui.map.SlopeChooser
import dev.wifivc.app.ui.map.SlopeNews
import dev.wifivc.app.ui.race.BoardActions
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.music.clockText
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.RunMark
import dev.wifivc.engine.model.RunState
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the home screen does besides talking. */
internal class RideActions(
    val mute: (Boolean) -> Unit,
    val silence: (Boolean) -> Unit,
    val player: (PlayerAction) -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicVolume: (Int) -> Unit,
    val setMicVolume: (Int) -> Unit,
    val changeDj: ((HostChoice) -> HostChoice) -> Unit,
    val setVolume: (name: String, volume: Int) -> Unit,
    val remove: (id: String) -> Unit,
    /** The host records a run for somebody else. */
    val mark: (id: String, RunMark) -> Unit,
    /** Writes one command into the chat. */
    val say: (String) -> Unit,
    /** What helps with the Wi-Fi: its name, or the list of the phone. */
    val openWifi: () -> Unit,
    val board: BoardActions,
    val changeChannel: (UInt) -> Unit,
    val leave: () -> Unit,
)

@Composable
fun RideScreen(locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, model: RideViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val voices = model.voices.collectAsStateWithLifecycle(Voices())
    val position = model.songPosition.collectAsStateWithLifecycle(0L)
    val context = LocalContext.current
    val askMicrophone = rememberMicrophoneQuestion(model::microphoneAnswered)
    val askLocation = rememberLocationQuestion(model::refresh)
    LifecycleResumeEffect(model) {
        model.refresh()
        model.microphoneAnswered()
        onPauseOrDispose { }
    }
    val zone = ZoneActions(
        join = {
            askMicrophone()
            model.join()
        },
        explain = { go(Place.Trouble) },
        openWifi = context::openWifiSettings,
        allowMic = askMicrophone,
        unmute = { model.setMuted(false) },
        mute = { model.setMuted(true) },
        talk = model::talk,
        toggleTalk = model::toggleTalk,
    )
    val actions = RideActions(
        mute = model::setMuted,
        silence = model::setSilent,
        player = model::player,
        setMusicOn = model::setMusic,
        setMusicVolume = model::setMusicVolume,
        setMicVolume = model::setMicVolume,
        changeDj = model::changeDj,
        setVolume = model::setVolume,
        remove = model::remove,
        mark = model::mark,
        say = model::say,
        openWifi = {
            when (ui?.wifi?.hidden) {
                NameHidden.NotAllowed -> askLocation()
                NameHidden.LocationOff -> context.openLocationSettings()
                null -> context.openWifiSettings()
            }
        },
        board = BoardActions({ SlopeChooser(go, it) }, { SlopeNews(it) }, model::stopRace, model::resetRace, model::deleteRace, model::keepRace),
        changeChannel = model::changeChannel,
        leave = model::leave,
    )
    ui?.let { RideContent(it, locked, onLock, go, zone, actions, { position.value }) { voices.value } }
}

private fun Context.openWifiSettings() = startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

internal fun Context.openLocationSettings() = startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/**
 * Who is here always stays in the middle. Below it is the talk zone, and a panel can
 * take its place for a moment: the channels, the music, one rider or me.
 */
@Composable
internal fun RideContent(
    ui: RideUi,
    locked: Boolean,
    onLock: (Boolean) -> Unit,
    go: (Place) -> Unit,
    zone: ZoneActions,
    actions: RideActions,
    position: () -> Long = { 0L },
    voices: () -> Voices = { Voices() },
) {
    var panel by rememberSaveable { mutableStateOf(Panel.None) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val rider = ui.riders.firstOrNull { it.id == opened }
    // A rider can leave while their settings are open.
    val shown = panel.takeIf { !locked && ui.isConnected && (it != Panel.Rider || rider != null) && (it != Panel.Dj || ui.dj != null) } ?: Panel.None
    val open = { next: Panel -> panel = if (shown == next) Panel.None else next }
    BackHandler(shown != Panel.None) { panel = Panel.None }
    LaunchedEffect(locked) { if (locked) panel = Panel.None }
    BoxWithConstraints(Modifier.fillMaxSize().background(LocalPalette.current.screen.area).safeDrawingPadding()) {
        val zoneHeight = max(maxHeight * Sizes.TALK_ZONE_SHARE, Sizes.talkZone)
        val space = maxHeight
        Column(Modifier.fillMaxSize().padding(horizontal = Sizes.edge, vertical = 8.dp), Arrangement.spacedBy(TIGHT)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
                Banner(ui, actions.openWifi.takeUnless { locked }, Modifier.weight(1f).fillMaxHeight())
                if (!locked && ui.status != RideStatus.Offline) {
                    // The host takes the music and the page along, so that needs a question.
                    val leave = { if (ui.iAmHost && ui.isConnected) open(Panel.Leave) else actions.leave() }
                    IconButton(stringResource(R.string.ride_leave), R.drawable.ic_leave, leave, Modifier.fillMaxHeight(), LocalPalette.current.danger)
                }
            }
            if (locked) {
                Riders(ui, voices, null, Modifier.weight(1f))
                UnlockZone(onUnlock = { onLock(false) }, Modifier.fillMaxWidth().height(zoneHeight))
            } else if (!ui.isConnected) {
                // Nothing else works yet, so there is only one thing to touch.
                TalkZone(ui.zone, zone, Modifier.fillMaxWidth().weight(1f))
            } else {
                TopButtons(ui, shown, open, onLock = { onLock(true) })
                Riders(ui, voices, { id ->
                    val next = when (id) {
                        ui.myId -> Panel.Me
                        ui.dj?.id -> Panel.Dj
                        else -> Panel.Rider
                    }
                    panel = if (shown == next && (next != Panel.Rider || opened == id)) Panel.None else next
                    opened = id
                }, Modifier.weight(1f), chosen = if (shown == Panel.Dj) ui.dj?.id else rider?.id.takeIf { shown == Panel.Rider || shown == Panel.Me })
                // Two buttons with the same word, and the host would hit the wrong one.
                val recordsRider = shown == Panel.Rider && ui.iAmHost
                if (ui.run?.racing == true && !recordsRider) GoButton(ui.run, actions.say)
                AnimatedContent(shown, transitionSpec = { slideInVertically { it } + fadeIn() togetherWith slideOutVertically { it } + fadeOut() }, label = "panel") { now ->
                    if (now == Panel.None) {
                        TalkZone(ui.zone, zone, Modifier.fillMaxWidth().heightIn(min = zoneHeight))
                    } else {
                        PanelBox(now, ui, rider, go, actions, position, onClose = { panel = Panel.None }, Modifier.sizeOf(now, space))
                    }
                }
            }
        }
    }
}

/** The music and the race share one box that never changes its size. The others are as high as they need. */
private fun Modifier.sizeOf(panel: Panel, space: Dp): Modifier =
    if (panel == Panel.Media) height(space * Sizes.MEDIA_SHARE) else heightIn(max = space * Sizes.PANEL_SHARE)

/** The channel opens the list of channels, the note opens the music and the race. */
@Composable
private fun TopButtons(ui: RideUi, shown: Panel, open: (Panel) -> Unit, onLock: () -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        ChannelButton(ui.channel, shown == Panel.Channels, { open(Panel.Channels) }, Modifier.weight(1f).fillMaxHeight())
        BareButton(
            stringResource(R.string.ride_media),
            R.drawable.ic_music,
            { open(Panel.Media) },
            Modifier.fillMaxHeight().semantics { selected = shown == Panel.Media },
            if (shown == Panel.Media) palette.main else palette.plain,
        )
        BareButton(stringResource(R.string.lock), R.drawable.ic_lock, onLock, Modifier.fillMaxHeight())
    }
}

/** Where I am. The arrow says that there is a list behind it. */
@Composable
private fun ChannelButton(name: String?, open: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val paint = if (open) palette.main else palette.plain
    val change = stringResource(R.string.ride_change_channel)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier.painted(paint).gloveClick(label = change, onClick = onClick).heightIn(min = Sizes.touch).padding(horizontal = 14.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            AppIcon(R.drawable.ic_hash)
            Text(name ?: change, Modifier.weight(1f), style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AppIcon(if (open) R.drawable.ic_up else R.drawable.ic_down)
        }
    }
}

/** Go at the start and goal at the bottom, or no time at all. It is only here while a race is on. */
@Composable
private fun GoButton(run: RunUi, say: (String) -> Unit) {
    val palette = LocalPalette.current
    val underWay = run.state == RunState.RUNNING
    val clock = run.since?.let { "  " + runTime(it) }
    var asks by remember(run.since, underWay) { mutableStateOf(false) }
    if (asks) {
        // A wrong touch must not cost a run, so the question goes away by itself.
        LaunchedEffect(Unit) {
            delay(ASKS_MS)
            asks = false
        }
        Card(paint = palette.warn) {
            Text(stringResource(R.string.run_cancel_ask), style = Type.strong)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
                GloveButton(
                    stringResource(R.string.run_drop),
                    R.drawable.ic_trash,
                    {
                        asks = false
                        say(CANCEL)
                    },
                    Modifier.weight(1f).fillMaxHeight(),
                    palette.danger,
                )
                // On the side of the touch before, so that a double touch keeps the run.
                GloveButton(stringResource(R.string.run_keep), R.drawable.ic_flag, { asks = false }, Modifier.weight(1f).fillMaxHeight())
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        GloveButton(
            stringResource(if (underWay) R.string.run_goal else R.string.run_go) + clock.orEmpty(),
            R.drawable.ic_flag,
            { say(if (underWay) GOAL else GO) },
            Modifier.weight(1f).fillMaxHeight(),
            if (underWay) palette.talk else palette.main,
        )
        if (underWay) BareButton(stringResource(R.string.run_cancel), R.drawable.ic_close, { asks = true }, Modifier.fillMaxHeight())
    }
}

/** How long a run takes until now. It counts while somebody looks. */
@Composable
internal fun runTime(since: Long): String {
    val ms by produceState(System.currentTimeMillis() - since, since) {
        while (true) {
            value = System.currentTimeMillis() - since
            // All timers change in the same moment as their second.
            delay(SECOND_MS - value.mod(SECOND_MS))
        }
    }
    return clockText(ms.coerceAtLeast(0))
}

/** One word for the voice channel, and below it the Wi-Fi: its name, and whether it is the right one. */
@Composable
private fun Banner(ui: RideUi, onClick: (() -> Unit)?, modifier: Modifier) {
    val palette = LocalPalette.current
    val (paint, icon, word) = when (ui.status) {
        RideStatus.Offline -> Triple(palette.card, R.drawable.ic_signal_off, R.string.status_offline)
        RideStatus.Connecting -> Triple(palette.card, R.drawable.ic_signal, R.string.status_connecting)
        RideStatus.Lost -> Triple(palette.danger, R.drawable.ic_signal_off, R.string.status_lost)
        RideStatus.Failed -> Triple(palette.danger, R.drawable.ic_alert, R.string.status_failed)
        RideStatus.SignalEdge -> Triple(palette.danger, R.drawable.ic_signal, R.string.status_edge)
        RideStatus.SignalWeak -> Triple(palette.warn, R.drawable.ic_signal, R.string.status_weak)
        RideStatus.Silent -> Triple(palette.warn, R.drawable.ic_deafened, R.string.status_silent)
        RideStatus.Muted -> Triple(palette.warn, R.drawable.ic_mic_off, R.string.zone_muted)
        RideStatus.Connected -> Triple(palette.card, R.drawable.ic_check, R.string.status_connected)
    }
    val openWifi = stringResource(R.string.wifi_open)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            modifier
                .painted(paint)
                .then(if (onClick != null) Modifier.gloveClick(label = openWifi, onClick = onClick) else Modifier)
                .heightIn(min = Sizes.touch)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.Center,
        ) {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                AppIcon(icon, size = 32.dp)
                Text(stringResource(word), style = Type.banner, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Wifi(ui, Modifier.weight(1f))
                ui.signalDbm?.let { Small(R.drawable.ic_signal, it.toString(), description = stringResource(R.string.signal_spoken, it)) }
            }
        }
    }
}

@Composable
private fun Wifi(ui: RideUi, modifier: Modifier) {
    val wifi = ui.wifi
    val text = when {
        wifi.problem == WifiProblem.NoWifi -> stringResource(R.string.zone_no_wifi)
        wifi.problem == WifiProblem.OtherWifi && wifi.name != null -> stringResource(R.string.wifi_wrong_name, wifi.name)
        wifi.problem == WifiProblem.OtherWifi -> stringResource(R.string.wifi_wrong)
        wifi.name != null -> wifi.name
        else -> stringResource(R.string.wifi_unnamed)
    }
    val icon = when {
        wifi.problem != null -> R.drawable.ic_alert
        ui.rightWifi -> R.drawable.ic_check
        else -> null
    }
    val spoken = if (ui.rightWifi && wifi.name != null) stringResource(R.string.wifi_right_spoken, wifi.name) else text
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        AppIcon(R.drawable.ic_wifi, size = 22.dp)
        Text(text, Modifier.weight(1f, fill = false), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (icon != null) AppIcon(icon, size = 22.dp)
    }
}

@Composable
private fun Small(@DrawableRes icon: Int, text: String, description: String) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = description }, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        AppIcon(icon, size = 22.dp)
        Text(text, style = Type.strong, maxLines = 1)
    }
}

@Composable
private fun Riders(ui: RideUi, voices: () -> Voices, onClick: ((String) -> Unit)?, modifier: Modifier, chosen: String? = null) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(TIGHT)) {
        ui.tiles.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
                pair.forEach { rider ->
                    if (rider.id == ui.dj?.id) {
                        DjTile(rider, ui.music, onClick?.let { open -> { open(rider.id) } }, isOpen = rider.id == chosen, Modifier.weight(1f).fillMaxHeight())
                        return@forEach
                    }
                    RiderTile(
                        rider,
                        onClick?.let { open -> { open(rider.id) } },
                        Modifier.weight(1f).fillMaxHeight(),
                        isMe = rider.id == ui.myId,
                        isOpen = rider.id == chosen,
                        silenced = ui.volumes[rider.name] == 0,
                        levels = { voices().of(rider.id) },
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (ui.riders.size <= 1 && ui.isConnected) {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), Alignment.Center) {
                Text(stringResource(R.string.nobody_here), color = LocalPalette.current.quiet, style = Type.title)
            }
        }
    }
}

/** Music is not somebody who talks, so this tile stays calm and says what plays. */
@Composable
private fun DjTile(dj: Member, music: MusicBar, onClick: (() -> Unit)?, isOpen: Boolean, modifier: Modifier) =
    RiderTile(dj.copy(talking = false), onClick, modifier, isOpen = isOpen, note = (music as? MusicBar.Music)?.title)

/**
 * The tile of one rider. Talking changes the color, the border and the icon.
 * Somebody who cannot be heard does not look like talking, and on a run the time takes the place of the voice.
 */
@Composable
fun RiderTile(
    rider: Member,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    isMe: Boolean = false,
    /** The settings of this rider are open. */
    isOpen: Boolean = false,
    /** I have switched this rider off for my ears. */
    silenced: Boolean = false,
    /** Takes the place of the battery and the signal. */
    note: String? = null,
    levels: (() -> List<Float>)? = null,
) {
    val palette = LocalPalette.current
    val talking = rider.talking && !rider.muted && !rider.deafened && !silenced
    val paint = when {
        talking -> palette.talk
        rider.atRisk -> palette.warn
        else -> palette.card
    }
    val state = rider.state(talking, silenced)
    val word = stringResource(state.word)
    val run = rider.runSince?.toLong().takeIf { rider.run == RunState.RUNNING }
    val spoken = if (run != null) stringResource(R.string.rider_running) + ", " + word else word
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            modifier
                .painted(paint)
                .then(if (talking) Modifier.border(6.dp, palette.screen.text, Corner) else if (isOpen) Modifier.border(4.dp, palette.main.area, Corner) else Modifier)
                .then(if (onClick != null) Modifier.gloveClick(onClick = onClick) else Modifier.semantics(mergeDescendants = true) { })
                .semantics { stateDescription = spoken }
                .heightIn(min = 76.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.Center,
        ) {
            Text(if (isMe) stringResource(R.string.ride_me, rider.name) else rider.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(if (run != null && !state.isNews) R.drawable.ic_flag else state.icon, size = 22.dp)
                if (run != null) {
                    Text(runTime(run), Modifier.weight(1f), style = Type.banner, maxLines = 1)
                    return@Row
                }
                // On the Ride screen the signal is one touch away, so the voice has room.
                val facts = listOfNotNull(rider.battery?.let { stringResource(R.string.percent, it.toInt()) }, rider.signalDbm?.toString().takeIf { levels == null })
                val text = note ?: if (state.isNews || facts.isEmpty()) word else facts.joinToString("  ")
                // The bars say that somebody talks. Then the words can make room.
                if (levels == null || !talking) Text(text, Modifier.weight(1f), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (levels != null && (talking || !state.isNews)) VoiceBars(levels, if (talking) Modifier.weight(1f).height(28.dp) else Modifier.width(44.dp).height(28.dp))
            }
        }
    }
}

private class RiderState(@param:DrawableRes val icon: Int, val word: Int, val isNews: Boolean = true)

private fun Member.state(talking: Boolean, silenced: Boolean): RiderState = when {
    // Music is not somebody who talks.
    kind == MemberKind.DJ -> RiderState(R.drawable.ic_music, R.string.rider_dj, isNews = false)
    talking -> RiderState(R.drawable.ic_wave, R.string.rider_talking)
    atRisk -> RiderState(R.drawable.ic_signal_off, R.string.rider_at_risk)
    deafened -> RiderState(R.drawable.ic_deafened, R.string.status_silent)
    muted -> RiderState(R.drawable.ic_mic_off, R.string.rider_muted)
    silenced -> RiderState(R.drawable.ic_deafened, R.string.rider_silenced)
    run == RunState.DOWN -> RiderState(R.drawable.ic_flag, R.string.rider_down)
    // Only when nobody knows since when. Otherwise the time is there.
    run == RunState.RUNNING && runSince == null -> RiderState(R.drawable.ic_ride, R.string.rider_running)
    kind == MemberKind.WEB -> RiderState(R.drawable.ic_globe, R.string.rider_web, isNews = false)
    kind == MemberKind.APP -> RiderState(R.drawable.ic_battery, R.string.rider_here, isNews = false)
    else -> RiderState(R.drawable.ic_phone, R.string.rider_mumble)
}

@Composable
fun rememberMicrophoneQuestion(onAnswer: () -> Unit): () -> Unit = rememberQuestion(Manifest.permission.RECORD_AUDIO, onAnswer = onAnswer)

/** Android wants to hear about the rough place too, or it does not ask at all. */
@Composable
fun rememberLocationQuestion(onAnswer: () -> Unit): () -> Unit = rememberQuestion(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, onAnswer = onAnswer)

/** Asks for the first permission. Opens the settings of the phone when Android does not ask any more. */
@Composable
private fun rememberQuestion(vararg permissions: String, onAnswer: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    // True after one "no". A second one is an answer too, and no reason to open the settings.
    val refusedOnce = { activity?.shouldShowRequestPermissionRationale(permissions[0]) == true }
    var hadRefused by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        onAnswer()
        if (granted[permissions[0]] != true && !hadRefused && !refusedOnce()) activity?.openAppSettings()
    }
    return {
        hadRefused = refusedOnce()
        launcher.launch(arrayOf(*permissions))
    }
}

private fun Activity.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

private const val GO = "/go"
private const val GOAL = "/goal"
private const val CANCEL = "/cancel"
private const val ASKS_MS = 5_000L
private const val SECOND_MS = 1_000L
private val TIGHT = 10.dp
