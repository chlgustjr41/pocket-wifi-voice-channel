package dev.wifivc.app.ui.music

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.MusicAppAccess
import dev.wifivc.app.audio.canCapture
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.MovingRows
import dev.wifivc.app.ui.components.MyVolume
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Rolling
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Sideways
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.host.MusicSettingsGroup
import dev.wifivc.app.ui.ride.rememberMicrophoneQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Repeat
import kotlin.math.min
import kotlinx.coroutines.launch

internal class MusicActions(
    val hostDj: () -> Unit,
    val player: (PlayerAction) -> Unit,
    val skipVote: () -> Unit,
    val addSongs: () -> Unit,
    val askForPin: () -> Unit,
    val move: (id: ULong, to: UInt) -> Unit,
    val remove: (id: ULong) -> Unit,
    val clear: () -> Unit,
    /** With an app that opens as soon as its sound goes to the group, or null for any other. */
    val startCapture: (MusicLook?) -> Unit,
    val stopCapture: () -> Unit,
    val allowApp: () -> Unit,
    val openApp: () -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicVolume: (Int) -> Unit,
)

@Composable
fun MusicScreen(go: (Place) -> Unit, model: MusicViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val apps = remember(context) { context.musicLooks() }
    var wanted by rememberSaveable { mutableStateOf<MusicLook?>(null) }
    var opens by rememberSaveable { mutableStateOf(false) }
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val consent = answer.data?.takeIf { answer.resultCode == Activity.RESULT_OK } ?: return@rememberLauncherForActivityResult
        opens = wanted != null
        model.startCapture(consent, wanted)
    }
    val record = { projection.launch(context.getSystemService(MediaProjectionManager::class.java).question(wanted)) }
    // Not earlier: Android lets the recording begin only while this app is on the screen.
    val onAir = ui?.app != null
    LaunchedEffect(onAir, opens) {
        if (onAir && opens) {
            opens = false
            context.openMusicApp(wanted)
        }
    }
    val askMicrophone = rememberMicrophoneQuestion { if (context.mayRecord()) record() }
    val actions = MusicActions(
        hostDj = model::hostDj,
        player = model::player,
        skipVote = model::skipVote,
        addSongs = { go(Place.Songs) },
        askForPin = model::askForPin,
        move = model::move,
        remove = model::remove,
        clear = model::clear,
        startCapture = {
            wanted = it
            if (context.mayRecord()) record() else askMicrophone()
        },
        stopCapture = model::stopCapture,
        allowApp = context::openMusicAppAccess,
        openApp = { if (!context.openMusicApp(ui?.look)) model.noMusicApp() },
        setMusicOn = model::setMusicOn,
        setMusicVolume = model::setMusicVolume,
    )
    ui?.let { MusicContent(it.copy(apps = apps), actions) { MusicSettingsGroup() } }
}

/**
 * Android asks which app to share. When we know the app already, it only asks for a yes:
 * it calls that the whole screen, but we take only the sound of this one app, and no picture.
 */
private fun MediaProjectionManager.question(look: MusicLook?): Intent =
    if (look != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
    } else {
        createScreenCaptureIntent()
    }

/** The page of the phone where the host lets us see the player of other apps. */
private fun Context.openMusicAppAccess() {
    val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    val own = ComponentName(this, MusicAppAccess::class.java).flattenToString()
    val direct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, own)
    } else {
        list
    }
    try {
        startActivity(direct)
    } catch (_: ActivityNotFoundException) {
        startActivity(list)
    }
}

/** [settings] is only there for the host. */
@Composable
internal fun MusicContent(ui: MusicUi, actions: MusicActions, settings: @Composable () -> Unit) = InMusicColors(ui.look) {
    Screen(stringResource(R.string.music_title), onBack = null) {
        if (ui.now != null || !ui.isHost && ui.available) NowPlaying(ui, actions.player)
        if (ui.isHost || !ui.available) DjButton(ui, actions)
        if (ui.available && !ui.isHost) {
            if (ui.isMember && !ui.mayControl && ui.now != null) SkipButton(ui, actions.skipVote)
            Card { MyVolume(ui.musicOn, ui.musicVolume, actions.setMusicOn, actions.setMusicVolume) }
            if (!ui.isMember && ui.role != null) {
                Hint(stringResource(R.string.music_need_pin))
                GloveButton(stringResource(R.string.pin_enter), R.drawable.ic_unlock, actions.askForPin, Modifier.fillMaxWidth())
            }
        }
        if (ui.available) {
            if (ui.app == null) Queue(ui, actions) else if (ui.isMember) Playlist(ui.app, ui.look, ui.mayControl, actions.player)
        }
        if (ui.isHost) settings()
    }
}

/** One button that always is the next step: become the DJ, play another app, stop it. */
@Composable
private fun DjButton(ui: MusicUi, actions: MusicActions) {
    val palette = LocalPalette.current
    val wide = Modifier.fillMaxWidth()
    when {
        !ui.available -> {
            MainButton(stringResource(R.string.music_host_dj), R.drawable.ic_host, actions.hostDj, paint = palette.host, enabled = ui.connected)
            Hint(stringResource(if (ui.connected) R.string.music_host_dj_hint else R.string.music_not_connected))
        }
        ui.app == null && !ui.canCapture -> Unit
        ui.app == null -> AppChoice(ui.apps, actions.startCapture)
        else -> {
            if (!ui.app.hasButtons) {
                // Nothing plays yet, or Android does not tell what.
                if (ui.appAllowed) {
                    MainButton(stringResource(R.string.music_open_app), R.drawable.ic_music, actions.openApp, paint = if (ui.look != null) palette.main else palette.host)
                    Hint(stringResource(R.string.music_app_start))
                } else {
                    Notice(stringResource(R.string.music_state_capture), palette.card, R.drawable.ic_wave)
                    GloveButton(stringResource(R.string.music_access), R.drawable.ic_unlock, actions.allowApp, wide, palette.main)
                    Hint(stringResource(R.string.music_access_short))
                }
            }
            GloveButton(stringResource(R.string.music_capture_stop), R.drawable.ic_close, actions.stopCapture, wide)
        }
    }
}

/** First one button, then the music apps that are on this phone, and "Other" for the sound of any app. */
@Composable
private fun AppChoice(apps: List<MusicLook>, onStart: (MusicLook?) -> Unit) {
    val palette = LocalPalette.current
    val wide = Modifier.fillMaxWidth()
    var choosing by rememberSaveable { mutableStateOf(false) }
    val start = { look: MusicLook? ->
        choosing = false
        onStart(look)
    }
    BackHandler(choosing) { choosing = false }
    Sideways(choosing, { if (it) 1 else 0 }, wide) { open ->
        if (!open) {
            MainButton(stringResource(R.string.music_capture), R.drawable.ic_capture, { if (apps.isEmpty()) onStart(null) else choosing = true }, paint = palette.host)
            return@Sideways
        }
        Column(wide, Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.music_which), style = Type.title)
            apps.forEach { look -> GloveButton(look.title, R.drawable.ic_play, { start(look) }, wide, look.brand) }
            GloveButton(stringResource(R.string.music_other), R.drawable.ic_capture, { start(null) }, wide)
            GloveButton(stringResource(R.string.cancel), null, { choosing = false }, wide)
        }
    }
}

/** The song, how far it is, and the buttons for everybody. Only icons, because everybody knows them. */
@Composable
private fun NowPlaying(ui: MusicUi, onAction: (PlayerAction) -> Unit) {
    val now = ui.now
    if (now == null) {
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(R.drawable.ic_music)
                Text(stringResource(if (ui.app.hasButtons) R.string.music_idle else R.string.music_state_capture), style = Type.strong)
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        if (ui.look != null) Cover(ui.art, ui.look, COVER, Modifier.align(Alignment.CenterHorizontally))
        val source = ui.app?.name ?: stringResource(R.string.music_added_by, now.addedBy)
        val about = listOfNotNull(now.artist?.takeIf { it.isNotBlank() }, source).joinToString(" · ")
        Rolling(now.title to about, Modifier.fillMaxWidth()) { (title, line) ->
            Column {
                Text(title, style = Type.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint(line)
            }
        }
        Progress(now.durationMs, ui.look) { ui.positionMs }
        if (!ui.mayControl || !ui.app.hasButtons) return@Column
        val seek: @Composable RowScope.(Int, Long) -> Unit = { text, by ->
            val word = stringResource(text)
            if (ui.app == null || ui.app.canSeek) {
                Flat(word, { onAction(PlayerAction.Seek(seekTarget(ui.positionMs, by, now.durationMs).toULong())) }) { Text(word, style = Type.strong, maxLines = 1) }
            }
        }
        Transport(ui.status == PlayerStatus.PLAYING, onAction, { seek(R.string.music_back_15, -SEEK_MS) }, { seek(R.string.music_forward_15, SEEK_MS) })
    }
}

/** The songs that the music app of the host tells about. A touch plays one. */
@Composable
private fun Playlist(app: OtherApp, look: MusicLook?, mayControl: Boolean, onAction: (PlayerAction) -> Unit) {
    val name = app.name ?: return
    if (app.playlist.isEmpty()) return Hint(stringResource(R.string.music_no_playlist, name))
    var all by rememberSaveable { mutableStateOf(false) }
    // The song of now and what comes after it matter most.
    val from = app.playlist.indexOfFirst { it.id == app.current }.coerceAtLeast(0)
    val shown = if (all) app.playlist else app.playlist.drop(from).take(SHORT_LIST)
    Group(title = stringResource(R.string.music_playlist)) {
        MovingRows(shown, { it.id }) { song ->
            val isCurrent = song.id == app.current
            val play = stringResource(R.string.music_play_song, song.title)
            SongRow(
                song.title,
                song.artist,
                if (isCurrent) R.drawable.ic_wave else R.drawable.ic_play.takeIf { mayControl },
                Modifier.semantics { selected = isCurrent },
                play,
                { onAction(PlayerAction.Jump(song.id)) }.takeIf { mayControl && !isCurrent },
                current = isCurrent,
                accentTitle = look?.accentTitle == true,
            )
        }
    }
    if (shown.size < app.playlist.size) GloveButton(stringResource(R.string.music_show_all, app.playlist.size), R.drawable.ic_down, { all = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
}

@Composable
internal fun SongRow(title: String, line: String?, @DrawableRes icon: Int?, modifier: Modifier = Modifier, spoken: String? = null, onClick: (() -> Unit)? = null, current: Boolean = false, accentTitle: Boolean = false) {
    val palette = LocalPalette.current
    val inAccent = current && accentTitle
    val area by animateColorAsState(if (current && !accentTitle) palette.plain.area else palette.card.area, label = "row")
    CompositionLocalProvider(LocalContentColor provides palette.card.text) {
        Row(
            modifier
                .fillMaxWidth()
                .background(area)
                .then(if (onClick != null) Modifier.gloveClick(label = spoken, onClick = onClick) else Modifier)
                .then(if (onClick != null && spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier)
                .heightIn(min = Sizes.touch)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (inAccent) palette.accent else LocalContentColor.current, style = Type.strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!line.isNullOrBlank()) Hint(line)
            }
            if (icon != null) CompositionLocalProvider(LocalContentColor provides if (current) palette.accent else palette.card.text) { AppIcon(icon) }
        }
    }
}

@Composable
private fun SkipButton(ui: MusicUi, onVote: () -> Unit) {
    val text = stringResource(if (ui.voted) R.string.music_skip_voted else R.string.music_skip, ui.votes, ui.votesNeeded)
    GloveButton(text, R.drawable.ic_next, onVote, Modifier.fillMaxWidth(), enabled = !ui.voted)
}

/** Song files of the host. A row opens its buttons only when somebody touches it. */
@Composable
private fun Queue(ui: MusicUi, actions: MusicActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    if (ui.isMember) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            GloveButton(stringResource(R.string.music_add_songs), R.drawable.ic_plus, actions.addSongs, Modifier.weight(1f).fillMaxHeight())
            if (ui.mayControl && ui.queue.isNotEmpty()) OrderButtons(ui.shuffle, ui.repeat, actions.player)
        }
    }
    if (ui.queue.isEmpty()) return
    Group(title = stringResource(R.string.music_queue)) {
        MovingRows(ui.queue, { it.id.toLong() }) { row ->
            val index = ui.queue.indexOf(row)
            // A row that is folding away has no place any more.
            val mayChange = index >= 0 && (ui.isHost || row.mine)
            val id = row.id.toLong()
            Column(Modifier.background(LocalPalette.current.card.area)) {
                SongRow(
                    row.title,
                    listOfNotNull(row.artist?.takeIf { it.isNotBlank() }, stringResource(R.string.music_added_by, row.addedBy)).joinToString(" · "),
                    R.drawable.ic_down.takeIf { mayChange },
                    onClick = { opened = if (opened == id) null else id }.takeIf { mayChange },
                )
                AnimatedVisibility(mayChange && opened == id) { QueueButtons(row, index, ui, actions) }
            }
        }
    }
    if (!ui.isHost) return
    if (asking) {
        ConfirmCard(
            stringResource(R.string.music_clear_ask),
            stringResource(R.string.music_clear),
            onYes = {
                asking = false
                actions.clear()
            },
            onNo = { asking = false },
        )
    } else {
        GloveButton(stringResource(R.string.music_clear), R.drawable.ic_trash, { asking = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

/** In which order the songs come. */
@Composable
internal fun OrderButtons(shuffle: Boolean, repeat: Repeat, onAction: (PlayerAction) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val (repeatText, next) = when (repeat) {
        Repeat.OFF -> R.string.music_repeat_off to Repeat.ALL
        Repeat.ALL -> R.string.music_repeat_all to Repeat.ONE
        Repeat.ONE -> R.string.music_repeat_one to Repeat.OFF
    }
    BareButton(stringResource(if (shuffle) R.string.music_shuffle_on else R.string.music_shuffle_off), R.drawable.ic_shuffle, { onAction(PlayerAction.Shuffle(!shuffle)) }, modifier, if (shuffle) palette.main else palette.plain)
    BareButton(stringResource(repeatText), if (repeat == Repeat.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat, { onAction(PlayerAction.Repeat(next)) }, modifier, if (repeat == Repeat.OFF) palette.plain else palette.main)
}

@Composable
private fun QueueButtons(row: MusicRow, index: Int, ui: MusicUi, actions: MusicActions) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        val one = Modifier.weight(1f)
        if (ui.isHost) {
            val up = moveTarget(index, -1, ui.queue.size)
            val down = moveTarget(index, 1, ui.queue.size)
            BareButton(stringResource(R.string.music_move_up, row.title), R.drawable.ic_up, { up?.let { actions.move(row.id, it) } }, one, enabled = up != null)
            BareButton(stringResource(R.string.music_move_down, row.title), R.drawable.ic_down, { down?.let { actions.move(row.id, it) } }, one, enabled = down != null)
        }
        BareButton(stringResource(R.string.music_remove, row.title), R.drawable.ic_trash, { actions.remove(row.id) }, one, LocalPalette.current.danger)
    }
}

private const val SHORT_LIST = 5

/** Big, but the buttons below it stay on the screen. */
private val COVER = 220.dp
