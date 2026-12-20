package dev.wifivc.app.ui.ride

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind

@Composable
fun RideScreen(locked: Boolean, onLock: (Boolean) -> Unit, go: (Place) -> Unit, model: RideViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val askMicrophone = rememberMicrophoneQuestion(model::microphoneAnswered)
    LifecycleResumeEffect(model) {
        model.microphoneAnswered()
        onPauseOrDispose { }
    }
    val actions = ZoneActions(
        join = {
            askMicrophone()
            model.join()
        },
        explain = { go(Place.Trouble) },
        allowMic = askMicrophone,
        unmute = { model.setMuted(false) },
        mute = { model.setMuted(true) },
        talk = model::talk,
        toggleTalk = model::toggleTalk,
    )
    ui?.let { RideContent(it, locked, onLock, go, actions, model::playPause, model::setMusic) }
}

@Composable
internal fun RideContent(
    ui: RideUi,
    locked: Boolean,
    onLock: (Boolean) -> Unit,
    go: (Place) -> Unit,
    actions: ZoneActions,
    onPlay: (Boolean) -> Unit,
    onMusic: (Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(LocalPalette.current.screen.area).safeDrawingPadding()) {
        val zoneHeight = max(maxHeight * Sizes.TALK_ZONE_SHARE, Sizes.talkZone)
        Column(Modifier.fillMaxSize().padding(horizontal = Sizes.edge, vertical = 8.dp), Arrangement.spacedBy(Sizes.gap)) {
            Banner(ui, onClick = { go(Place.Sound) }.takeUnless { locked })
            Riders(ui, onClick = { go(Place.Riders) }.takeUnless { locked }, Modifier.weight(1f))
            if (locked) {
                UnlockZone(onUnlock = { onLock(false) }, Modifier.fillMaxWidth().height(zoneHeight))
            } else {
                Controls(ui, onLock, go, onPlay, onMusic)
                TalkZone(ui.zone, actions, Modifier.fillMaxWidth().height(zoneHeight))
            }
        }
    }
}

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
    val openSound = stringResource(R.string.sound_title)
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Column(
            Modifier
                .fillMaxWidth()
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
                val hostWidth = if (ui.audio.earwear == null) Modifier.weight(1f, fill = false) else Modifier.widthIn(max = 130.dp)
                Small(R.drawable.ic_host, ui.hostName ?: stringResource(R.string.no_host), hostWidth)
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
private fun Riders(ui: RideUi, onClick: (() -> Unit)?, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(Sizes.gap)) {
        if (ui.riders.isEmpty() && ui.isConnected) {
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), Alignment.Center) {
                Text(stringResource(R.string.nobody_here), color = LocalPalette.current.quiet, style = Type.title)
            }
        }
        ui.riders.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
                pair.forEach { RiderTile(it, onClick, Modifier.weight(1f).fillMaxHeight()) }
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
    deafened -> RiderState(R.drawable.ic_deafened, R.string.status_silent)
    muted -> RiderState(R.drawable.ic_mic_off, R.string.rider_muted)
    kind == MemberKind.WEB -> RiderState(R.drawable.ic_globe, R.string.rider_web, isNews = false)
    kind == MemberKind.APP -> RiderState(R.drawable.ic_battery, R.string.rider_here, isNews = false)
    else -> RiderState(R.drawable.ic_phone, R.string.rider_mumble)
}

@Composable
private fun Controls(ui: RideUi, onLock: (Boolean) -> Unit, go: (Place) -> Unit, onPlay: (Boolean) -> Unit, onMusic: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        IconButton(stringResource(R.string.lock), R.drawable.ic_lock, { onLock(true) }, Modifier.fillMaxHeight(), enabled = ui.isConnected)
        Music(ui.music, { go(Place.Music) }, onPlay, onMusic, Modifier.weight(1f).fillMaxHeight())
        IconButton(stringResource(R.string.menu), R.drawable.ic_menu, { go(Place.Menu) }, Modifier.fillMaxHeight(), badge = ui.unread)
    }
}

@Composable
private fun Music(music: MusicBar, onChoose: () -> Unit, onPlay: (Boolean) -> Unit, onMusic: (Boolean) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    when (music) {
        MusicBar.NoDj -> MusicButton(stringResource(R.string.no_dj), null, R.drawable.ic_music, palette.card, null, modifier)
        MusicBar.OtherSound -> MusicButton(stringResource(R.string.other_app), null, R.drawable.ic_capture, palette.main, onChoose, modifier)
        is MusicBar.Host -> when {
            music.title == null -> MusicButton(stringResource(R.string.choose_songs), null, R.drawable.ic_plus, palette.plain, onChoose, modifier)
            music.playing -> MusicButton(stringResource(R.string.action_pause), music.title, R.drawable.ic_pause, palette.main, { onPlay(false) }, modifier)
            else -> MusicButton(stringResource(R.string.action_play), music.title, R.drawable.ic_play, palette.plain, { onPlay(true) }, modifier)
        }
        is MusicBar.Rider -> if (music.on) {
            MusicButton(stringResource(R.string.music_on), music.title, R.drawable.ic_music, palette.main, { onMusic(false) }, modifier)
        } else {
            MusicButton(stringResource(R.string.music_off), music.title, R.drawable.ic_volume, palette.plain, { onMusic(true) }, modifier)
        }
    }
}

@Composable
private fun MusicButton(word: String, title: String?, @DrawableRes icon: Int, paint: Paint, onClick: (() -> Unit)?, modifier: Modifier) {
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            modifier
                .painted(paint)
                .then(if (onClick != null) Modifier.gloveClick(onClick = onClick) else Modifier)
                .heightIn(min = 80.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            AppIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(word, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (title != null) Text(title, style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
