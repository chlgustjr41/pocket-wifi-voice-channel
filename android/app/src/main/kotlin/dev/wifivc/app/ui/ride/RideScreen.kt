package dev.wifivc.app.ui.ride

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.network.NameHidden
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.MyVolume
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.music.clockText
import dev.wifivc.app.ui.race.Ranking
import dev.wifivc.app.ui.race.StopRace
import dev.wifivc.app.ui.riders.ChannelTile
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.Race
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
    val setMusicLevel: (Int) -> Unit,
    /** Writes one command into the chat. */
    val say: (String) -> Unit,
    val openRider: (id: String) -> Unit,
    /** What helps with the Wi-Fi: its name, or the list of the phone. */
    val openWifi: () -> Unit,
    val startRace: () -> Unit,
    val stopRace: () -> Unit,
    val changeChannel: (UInt) -> Unit,
)

@Composable
fun RideScreen(locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, openRider: (String) -> Unit, model: RideViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askMicrophone = rememberMicrophoneQuestion(model::microphoneAnswered)
    val askLocation = rememberLocationQuestion(model::refresh)
    val korean = LocalConfiguration.current.locales[0].language == "ko"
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
    val actions = RideActions(model::setMuted, model::setSilent, model::player, model::setMusic, model::setMusicLevel, model::say, openRider, openWifi = {
        when (ui?.wifi?.hidden) {
            NameHidden.NotAllowed -> askLocation()
            NameHidden.LocationOff -> context.openLocationSettings()
            null -> context.openWifiSettings()
        }
    }, startRace = { model.startRace(korean) }, stopRace = model::stopRace, changeChannel = model::changeChannel)
    ui?.let { RideContent(it, locked, onLock, go, zone, actions) }
}

private fun Context.openWifiSettings() = startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

internal fun Context.openLocationSettings() = startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/**
 * The state and the big zone always stay. Between them are two views, side by
 * side: who is here, and everything else that a ride needs.
 */
@Composable
internal fun RideContent(ui: RideUi, locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, zone: ZoneActions, actions: RideActions) {
    BoxWithConstraints(Modifier.fillMaxSize().background(LocalPalette.current.screen.area).safeDrawingPadding()) {
        val zoneHeight = max(maxHeight * Sizes.TALK_ZONE_SHARE, Sizes.talkZone)
        Column(Modifier.fillMaxSize().padding(horizontal = Sizes.edge, vertical = 8.dp), Arrangement.spacedBy(TIGHT)) {
            Banner(ui, actions.openWifi.takeUnless { locked })
            when {
                locked -> {
                    Riders(ui, null, Modifier.weight(1f))
                    UnlockZone(onUnlock = { onLock(false) }, Modifier.fillMaxWidth().height(zoneHeight))
                }
                ui.isConnected -> {
                    Views(ui, onLock = { onLock(true) }, go, actions, Modifier.weight(1f))
                    if (ui.run?.racing == true) GoButton(ui.run, actions.say)
                    TalkZone(ui.zone, zone, Modifier.fillMaxWidth().height(zoneHeight))
                }
                // Nothing else works yet, so there is only one thing to touch.
                else -> TalkZone(ui.zone, zone, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

/** The channel opens the list of channels. The button next to it, or a swipe, opens the controls. */
@Composable
private fun Views(ui: RideUi, onLock: () -> Unit, go: (Place) -> Unit, actions: RideActions, modifier: Modifier) {
    val pager = rememberPagerState { VIEWS }
    val scope = rememberCoroutineScope()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val controls = !choosing && pager.targetPage == CONTROLS
    BackHandler(choosing) { choosing = false }
    Column(modifier, Arrangement.spacedBy(TIGHT)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            ChannelButton(ui.channel, choosing, { choosing = !choosing }, Modifier.weight(1f).fillMaxHeight())
            BareButton(
                stringResource(R.string.ride_controls),
                R.drawable.ic_controls,
                {
                    choosing = false
                    scope.launch { pager.animateScrollToPage(if (controls) RIDERS else CONTROLS) }
                },
                Modifier.fillMaxHeight().semantics { selected = controls },
                if (controls) LocalPalette.current.main else LocalPalette.current.plain,
            )
            BareButton(stringResource(R.string.lock), R.drawable.ic_lock, onLock, Modifier.fillMaxHeight())
        }
        if (choosing) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(TIGHT)) {
                ui.channels.forEach { tile ->
                    ChannelTile(tile) {
                        choosing = false
                        if (!tile.mine) actions.changeChannel(tile.id)
                        scope.launch { pager.scrollToPage(RIDERS) }
                    }
                }
            }
        } else {
            HorizontalPager(pager, Modifier.weight(1f), pageSpacing = Sizes.gap, verticalAlignment = Alignment.Top) { view ->
                if (view == RIDERS) Riders(ui, actions.openRider, Modifier.fillMaxSize()) else Controls(ui, go, actions)
            }
        }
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

@Composable
private fun Controls(ui: RideUi, go: (Place) -> Unit, actions: RideActions) {
    val palette = LocalPalette.current
    val micOff = ui.muted || ui.deafened
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(TIGHT)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
            val one = Modifier.weight(1f).fillMaxHeight()
            IconButton(stringResource(if (micOff) R.string.ride_mic_off else R.string.ride_mic), if (micOff) R.drawable.ic_mic_off else R.drawable.ic_mic, { actions.mute(!micOff) }, one, if (micOff) palette.warn else palette.plain)
            IconButton(stringResource(if (ui.deafened) R.string.ride_sound_off else R.string.ride_sound), if (ui.deafened) R.drawable.ic_deafened else R.drawable.ic_volume, { actions.silence(!ui.deafened) }, one, if (ui.deafened) palette.warn else palette.plain)
            IconButton(ui.audio.earwear ?: stringResource(R.string.sound_phone), ui.audioMode.icon, { go(Place.Sound) }, one)
        }
        Music(ui.music, go, actions)
        Race(ui, go, actions)
    }
}

/** Go at the start and goal at the bottom. It is only here while a race is on. */
@Composable
private fun GoButton(run: RunUi, say: (String) -> Unit) {
    val palette = LocalPalette.current
    val underWay = run.state == RunState.RUNNING
    val clock = run.since?.let { since ->
        val now by produceState(SystemClock.elapsedRealtime(), since) {
            while (true) {
                value = SystemClock.elapsedRealtime()
                delay(SECOND_MS)
            }
        }
        "  " + clockText(now - since)
    }
    GloveButton(
        stringResource(if (underWay) R.string.run_goal else R.string.run_go) + clock.orEmpty(),
        R.drawable.ic_flag,
        { say(if (underWay) GOAL else GO) },
        Modifier.fillMaxWidth(),
        if (underWay) palette.talk else palette.main,
    )
}

/** The best times during a race. Before one, the host starts it here. */
@Composable
private fun Race(ui: RideUi, go: (Place) -> Unit, actions: RideActions) {
    val palette = LocalPalette.current
    val race = ui.race
    if (race != null) {
        Card(title = stringResource(R.string.race_title)) { Ranking(race) }
        if (ui.iAmHost) StopRace(actions.stopRace)
        return
    }
    if (ui.iAmHost) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
            GloveButton(stringResource(R.string.race_start), R.drawable.ic_flag, actions.startRace, Modifier.weight(1f).fillMaxHeight(), palette.host)
            GloveButton(
                if (ui.courseM > 0) stringResource(R.string.race_metres, ui.courseM) else stringResource(R.string.race_measure),
                R.drawable.ic_ruler,
                { go(Place.Race) },
                Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/** One word for the voice channel, and below it the Wi-Fi: its name, and whether it is the right one. */
@Composable
private fun Banner(ui: RideUi, onClick: (() -> Unit)?) {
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
            Modifier
                .fillMaxWidth()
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
private fun Riders(ui: RideUi, onClick: ((String) -> Unit)?, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(TIGHT)) {
        if (ui.riders.isEmpty() && ui.isConnected) {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), Alignment.Center) {
                Text(stringResource(R.string.nobody_here), color = LocalPalette.current.quiet, style = Type.title)
            }
        }
        ui.riders.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
                pair.forEach { rider -> RiderTile(rider, onClick?.let { open -> { open(rider.id) } }, Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The tile of one rider. Talking changes the color, the border and the icon. */
@Composable
fun RiderTile(rider: Member, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val paint = when {
        rider.talking -> palette.talk
        rider.atRisk -> palette.warn
        else -> palette.card
    }
    val state = rider.state()
    val spoken = stringResource(state.word)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            modifier
                .painted(paint)
                .then(if (rider.talking) Modifier.border(6.dp, palette.screen.text, Corner) else Modifier)
                .then(if (onClick != null) Modifier.gloveClick(onClick = onClick) else Modifier.semantics(mergeDescendants = true) { })
                .semantics { stateDescription = spoken }
                .heightIn(min = 76.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            Arrangement.Center,
        ) {
            Text(rider.name, style = Type.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(state.icon, size = 22.dp)
                val facts = listOfNotNull(rider.battery?.let { stringResource(R.string.percent, it.toInt()) }, rider.signalDbm?.toString())
                val text = if (state.isNews || facts.isEmpty()) spoken else facts.joinToString("  ")
                Text(text, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private class RiderState(@param:DrawableRes val icon: Int, val word: Int, val isNews: Boolean = true)

private fun Member.state(): RiderState = when {
    // Music is not somebody who talks.
    kind == MemberKind.DJ -> RiderState(R.drawable.ic_music, R.string.rider_dj, isNews = false)
    talking -> RiderState(R.drawable.ic_wave, R.string.rider_talking)
    atRisk -> RiderState(R.drawable.ic_signal_off, R.string.rider_at_risk)
    run == RunState.DOWN -> RiderState(R.drawable.ic_flag, R.string.rider_down)
    run == RunState.RUNNING -> RiderState(R.drawable.ic_ride, R.string.rider_running)
    deafened -> RiderState(R.drawable.ic_deafened, R.string.status_silent)
    muted -> RiderState(R.drawable.ic_mic_off, R.string.rider_muted)
    kind == MemberKind.WEB -> RiderState(R.drawable.ic_globe, R.string.rider_web, isNews = false)
    kind == MemberKind.APP -> RiderState(R.drawable.ic_battery, R.string.rider_here, isNews = false)
    else -> RiderState(R.drawable.ic_phone, R.string.rider_mumble)
}

/** The song with its buttons for everybody, and one line for these ears. */
@Composable
private fun Music(music: MusicBar, go: (Place) -> Unit, actions: RideActions) {
    if (music !is MusicBar.Music) {
        GloveButton(stringResource(R.string.ride_no_dj), R.drawable.ic_music, { go(Place.Music) }, Modifier.fillMaxWidth())
        return
    }
    val openMusic = stringResource(R.string.host_open_music)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(TIGHT), Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).gloveClick(label = openMusic) { go(Place.Music) }.heightIn(min = Sizes.touch),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            AppIcon(R.drawable.ic_music)
            val nothing = if (music.buttons == MusicButtons.None) R.string.other_app else R.string.music_idle
            Text(music.title ?: stringResource(nothing), style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (music.buttons == MusicButtons.Player) {
            val (word, icon) = if (music.playing) R.string.action_pause to R.drawable.ic_pause else R.string.action_play to R.drawable.ic_play
            BareButton(stringResource(word), icon, { actions.player(if (music.playing) PlayerAction.Pause else PlayerAction.Play) }, paint = LocalPalette.current.main)
            BareButton(stringResource(R.string.action_next), R.drawable.ic_next, { actions.player(PlayerAction.Next) })
        }
    }
    if (music.volume != null) MyVolume(music.volume.on, music.volume.level, actions.setMusicOn, actions.setMusicLevel)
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
private const val VIEWS = 2
private const val RIDERS = 0
private const val CONTROLS = 1
private const val SECOND_MS = 1_000L
private val TIGHT = 10.dp
