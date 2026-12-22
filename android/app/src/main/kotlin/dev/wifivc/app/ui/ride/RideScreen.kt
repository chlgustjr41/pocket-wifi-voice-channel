package dev.wifivc.app.ui.ride

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.music.clockText
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.RunState
import kotlinx.coroutines.delay

/** What the home screen does besides talking. */
internal class RideActions(
    val mute: (Boolean) -> Unit,
    val silence: (Boolean) -> Unit,
    val player: (PlayerAction) -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicLevel: (Int) -> Unit,
    /** Writes one word into the chat. */
    val say: (String) -> Unit,
    val openRider: (id: String) -> Unit,
)

@Composable
fun RideScreen(locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, openRider: (String) -> Unit, model: RideViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askMicrophone = rememberMicrophoneQuestion(model::microphoneAnswered)
    LifecycleResumeEffect(model) {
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
    val actions = RideActions(model::setMuted, model::setSilent, model::player, model::setMusic, model::setMusicLevel, model::say, openRider)
    ui?.let { RideContent(it, locked, onLock, go, zone, actions) }
}

private fun Context.openWifiSettings() = startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

@Composable
internal fun RideContent(ui: RideUi, locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, zone: ZoneActions, actions: RideActions) {
    BoxWithConstraints(Modifier.fillMaxSize().background(LocalPalette.current.screen.area).safeDrawingPadding()) {
        val zoneHeight = max(maxHeight * Sizes.TALK_ZONE_SHARE, Sizes.talkZone)
        Column(Modifier.fillMaxSize().padding(horizontal = Sizes.edge, vertical = 8.dp), Arrangement.spacedBy(TIGHT)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
                Banner(ui, onClick = { go(Place.Sound) }.takeUnless { locked }, Modifier.weight(1f).fillMaxHeight())
                if (!locked && ui.isConnected) IconButton(stringResource(R.string.lock), R.drawable.ic_lock, { onLock(true) }, Modifier.fillMaxHeight())
            }
            Riders(ui, actions.openRider.takeUnless { locked }, Modifier.weight(1f))
            if (locked) {
                UnlockZone(onUnlock = { onLock(false) }, Modifier.fillMaxWidth().height(zoneHeight))
            } else {
                if (ui.isConnected) Music(ui.music, go, actions)
                Row(Modifier.fillMaxWidth().height(zoneHeight), Arrangement.spacedBy(TIGHT)) {
                    if (ui.isConnected) Switches(ui, actions, Modifier.width(SIDE).fillMaxHeight())
                    TalkZone(ui.zone, zone, Modifier.weight(1f).fillMaxHeight())
                }
                ui.run?.let { RunButton(it, actions.say) }
            }
        }
    }
}

/** Microphone and sound. The zone next to them stays free for talking. */
@Composable
private fun Switches(ui: RideUi, actions: RideActions, modifier: Modifier) {
    val palette = LocalPalette.current
    val micOff = ui.muted || ui.deafened
    Column(modifier, Arrangement.spacedBy(TIGHT)) {
        val half = Modifier.weight(1f).fillMaxWidth()
        IconButton(stringResource(if (micOff) R.string.ride_mic_off else R.string.ride_mic), if (micOff) R.drawable.ic_mic_off else R.drawable.ic_mic, { actions.mute(!micOff) }, half, if (micOff) palette.warn else palette.plain)
        IconButton(stringResource(if (ui.deafened) R.string.ride_sound_off else R.string.ride_sound), if (ui.deafened) R.drawable.ic_deafened else R.drawable.ic_headphones, { actions.silence(!ui.deafened) }, half, if (ui.deafened) palette.warn else palette.plain)
    }
}

/** Go and goal in a race. Without a race it tells the others that this rider is down. */
@Composable
private fun RunButton(run: RunUi, say: (String) -> Unit) {
    val palette = LocalPalette.current
    val (text, paint, word) = when {
        run.racing && run.state == RunState.RUNNING -> Triple(R.string.run_goal, palette.talk, GOAL)
        run.racing -> Triple(R.string.run_go, palette.main, GO)
        run.state == RunState.DOWN -> Triple(R.string.run_is_down, palette.talk, null)
        else -> Triple(R.string.run_down, palette.plain, GOAL)
    }
    val clock = run.since?.takeIf { run.racing }?.let { since ->
        val now by produceState(SystemClock.elapsedRealtime(), since) {
            while (true) {
                value = SystemClock.elapsedRealtime()
                delay(SECOND_MS)
            }
        }
        "  " + clockText(now - since)
    }
    GloveButton(stringResource(text) + clock.orEmpty(), R.drawable.ic_flag, { word?.let(say) }, Modifier.fillMaxWidth(), paint, enabled = word != null)
}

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
    val openSound = stringResource(R.string.sound_title)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            modifier
                .painted(paint)
                .then(if (onClick != null) Modifier.gloveClick(label = openSound, onClick = onClick) else Modifier)
                .heightIn(min = Sizes.touch)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.Center,
        ) {
            Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                AppIcon(icon, size = 32.dp)
                Text(stringResource(word), style = Type.banner, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                // Next to the lock there is room for one name only.
                if (ui.audio.earwear == null) Small(R.drawable.ic_host, ui.hostName ?: stringResource(R.string.no_host), Modifier.weight(1f, fill = false))
                ui.signalDbm?.let { Small(R.drawable.ic_signal, it.toString(), description = stringResource(R.string.signal_spoken, it)) }
                ui.battery?.let { Small(R.drawable.ic_battery, stringResource(R.string.percent, it), description = stringResource(R.string.battery_spoken, it)) }
                Small(ui.audioMode.icon, ui.audio.earwear.orEmpty(), if (ui.audio.earwear == null) Modifier else Modifier.weight(1f), description = ui.audio.earwear ?: stringResource(R.string.sound_phone))
            }
        }
    }
}

@Composable
private fun Small(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier, description: String? = null) {
    val spoken = if (description != null) Modifier.semantics(mergeDescendants = true) { contentDescription = description } else Modifier
    Row(modifier.then(spoken), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        AppIcon(icon, size = 22.dp)
        Text(text, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** One line of words, and one line of buttons: for everybody on the left, for these ears on the right. */
@Composable
private fun Music(music: MusicBar, go: (Place) -> Unit, actions: RideActions) {
    val palette = LocalPalette.current
    if (music !is MusicBar.Music) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_music, size = 22.dp)
            Text(stringResource(R.string.no_dj), color = palette.quiet, style = Type.strong)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_music, size = 22.dp)
            val nothing = if (music.buttons == MusicButtons.Mine) R.string.other_app else R.string.music_idle
            Text(music.title ?: stringResource(nothing), Modifier.weight(1f), style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val level = if (music.on) music.level else 0
            Text(stringResource(R.string.ride_my_volume, stringResource(R.string.level_value, level, AppSettings.MAX_LEVEL)), color = palette.quiet, style = Type.strong, maxLines = 1)
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(TIGHT)) {
            val one = Modifier.weight(1f).fillMaxHeight()
            val two = Modifier.weight(2f).fillMaxHeight()
            when (music.buttons) {
                MusicButtons.Player -> {
                    if (music.playing) {
                        BarButton(R.string.action_pause, R.drawable.ic_pause, { actions.player(PlayerAction.Pause) }, one, palette.main)
                    } else {
                        BarButton(R.string.action_play, R.drawable.ic_play, { actions.player(PlayerAction.Play) }, one, palette.main)
                    }
                    BarButton(R.string.action_next, R.drawable.ic_next, { actions.player(PlayerAction.Next) }, one, palette.plain)
                }
                MusicButtons.Choose -> GloveButton(stringResource(R.string.choose_songs), null, { go(Place.Music) }, two)
                MusicButtons.Mine -> GloveButton(stringResource(if (music.on) R.string.music_on else R.string.music_off), null, { actions.setMusicOn(!music.on) }, two, if (music.on) palette.main else palette.plain)
            }
            BarButton(R.string.ride_music_less, R.drawable.ic_minus, { actions.setMusicLevel(music.level - 1) }, one, palette.plain, enabled = music.on && music.level > 0)
            BarButton(
                R.string.ride_music_more,
                R.drawable.ic_plus,
                // Louder also means "I want to hear it again".
                { if (music.on) actions.setMusicLevel(music.level + 1) else actions.setMusicOn(true) },
                one,
                palette.plain,
                enabled = !music.on || music.level < AppSettings.MAX_LEVEL,
            )
        }
    }
}

/** Only an icon. The words are for screen readers, because four buttons share one line. */
@Composable
private fun BarButton(text: Int, @DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier, paint: Paint, enabled: Boolean = true) {
    val spoken = stringResource(text)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Box(
            modifier
                .alpha(if (enabled) 1f else 0.45f)
                .painted(paint)
                .gloveClick(enabled, onClick = onClick)
                .semantics { contentDescription = spoken }
                .heightIn(min = Sizes.touch),
            Alignment.Center,
        ) { AppIcon(icon, size = 32.dp) }
    }
}

/** Asks for the microphone. Opens the settings of the phone when Android does not ask any more. */
@Composable
fun rememberMicrophoneQuestion(onAnswer: () -> Unit): () -> Unit {
    val activity = LocalActivity.current
    // True after one "no". A second one is an answer too, and no reason to open the settings.
    val refusedOnce = { activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true }
    var hadRefused by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onAnswer()
        if (!granted && !hadRefused && !refusedOnce()) activity?.openAppSettings()
    }
    return {
        hadRefused = refusedOnce()
        launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

private fun Activity.openAppSettings() =
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

private const val GO = "go"
private const val GOAL = "goal"
private const val SECOND_MS = 1_000L
private val TIGHT = 10.dp
private val SIDE = 96.dp
