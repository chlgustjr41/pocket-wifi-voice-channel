package dev.wifivc.app.ui.music

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.MusicAppAccess
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Stepper
import dev.wifivc.app.ui.components.ToggleButton
import dev.wifivc.app.ui.ride.rememberMicrophoneQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Repeat

internal class MusicActions(
    val player: (PlayerAction) -> Unit,
    val skipVote: () -> Unit,
    val addSongs: () -> Unit,
    val askForPin: () -> Unit,
    val move: (id: ULong, to: UInt) -> Unit,
    val remove: (id: ULong) -> Unit,
    val clear: () -> Unit,
    val startCapture: () -> Unit,
    val stopCapture: () -> Unit,
    val allowApp: () -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicLevel: (Int) -> Unit,
)

@Composable
fun MusicScreen(go: (Place) -> Unit, onBack: () -> Unit, model: MusicViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val projection = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        answer.data?.takeIf { answer.resultCode == Activity.RESULT_OK }?.let(model::startCapture)
    }
    val record = { projection.launch(context.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent()) }
    val askMicrophone = rememberMicrophoneQuestion { if (context.mayRecord()) record() }
    val actions = MusicActions(
        player = model::player,
        skipVote = model::skipVote,
        addSongs = { go(Place.Songs) },
        askForPin = model::askForPin,
        move = model::move,
        remove = model::remove,
        clear = model::clear,
        startCapture = { if (context.mayRecord()) record() else askMicrophone() },
        stopCapture = model::stopCapture,
        allowApp = context::openMusicAppAccess,
        setMusicOn = model::setMusicOn,
        setMusicLevel = model::setMusicLevel,
    )
    ui?.let { MusicContent(it, actions, onBack) }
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

@Composable
internal fun MusicContent(ui: MusicUi, actions: MusicActions, onBack: () -> Unit) {
    Screen(stringResource(R.string.music_title), onBack) {
        if (!ui.available) {
            Notice(stringResource(R.string.no_dj), LocalPalette.current.card, R.drawable.ic_music)
            Text(stringResource(R.string.music_no_dj_why))
            return@Screen
        }
        NowPlayingCard(ui)
        if (ui.mayControl && (ui.app.hasButtons || ui.isHost)) Controls(ui, actions)
        if (ui.isHost && ui.canCapture) OtherAppCard(ui, actions)
        MyEars(ui.musicOn, ui.musicLevel, actions.setMusicOn, actions.setMusicLevel)
        if (ui.isMember) {
            if (!ui.mayControl && ui.now != null) SkipButton(ui, actions.skipVote)
            if (ui.app == null) GloveButton(stringResource(R.string.music_add_songs), R.drawable.ic_plus, actions.addSongs, Modifier.fillMaxWidth())
        } else if (ui.role != null) {
            Text(stringResource(R.string.music_need_pin))
            GloveButton(stringResource(R.string.pin_enter), R.drawable.ic_unlock, actions.askForPin, Modifier.fillMaxWidth())
        }
        if (ui.app == null) Queue(ui, actions) else if (ui.isMember) Playlist(ui.app, ui.mayControl, actions.player)
    }
}

@Composable
private fun NowPlayingCard(ui: MusicUi) {
    val (icon, word) = when {
        !ui.app.hasButtons -> R.drawable.ic_capture to R.string.music_state_capture
        ui.status == PlayerStatus.PLAYING -> R.drawable.ic_play to R.string.music_state_playing
        ui.status == PlayerStatus.PAUSED -> R.drawable.ic_pause to R.string.music_state_paused
        else -> R.drawable.ic_music to R.string.music_idle
    }
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon)
            Text(stringResource(word), style = Type.strong)
        }
        val now = ui.now
        if (now == null) {
            if (ui.status == PlayerStatus.IDLE && ui.queue.isEmpty()) Hint(stringResource(R.string.music_idle_hint))
        } else {
            Text(now.title, style = Type.name)
            if (!now.artist.isNullOrBlank()) Text(now.artist)
            Hint(ui.app?.name ?: stringResource(R.string.music_added_by, now.addedBy))
            Progress(ui.positionMs, now.durationMs)
        }
    }
}

/** A thin bar and the time. */
@Composable
private fun Progress(positionMs: Long, lengthMs: Long) {
    val palette = LocalPalette.current
    val time = stringResource(R.string.music_time, clockText(positionMs), clockText(lengthMs))
    val share = if (lengthMs > 0) (positionMs.toFloat() / lengthMs).coerceIn(0f, 1f) else 0f
    val description = stringResource(R.string.music_progress)
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(Corner)
            .background(palette.quiet.copy(alpha = 0.35f))
            .semantics {
                contentDescription = description
                stateDescription = time
            },
    ) {
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(palette.screen.text))
    }
    Text(time, style = Type.strong)
}

/** What the host, and riders with the right to it, do for everybody. */
@Composable
private fun Controls(ui: MusicUi, actions: MusicActions) {
    Card(title = stringResource(R.string.music_for_everybody)) {
        if (ui.app.hasButtons) Transport(ui, actions.player)
        if (ui.isHost) {
            Stepper(
                stringResource(R.string.music_group_volume),
                stringResource(R.string.percent, ui.volume),
                onLess = { actions.player(PlayerAction.Volume((ui.volume - VOLUME_STEP).coerceAtLeast(0).toUByte())) },
                onMore = { actions.player(PlayerAction.Volume((ui.volume + VOLUME_STEP).coerceAtMost(100).toUByte())) },
                canLess = ui.volume > 0,
                canMore = ui.volume < 100,
            )
        }
        if (ui.app == null) QueueOrder(ui, actions.player)
    }
}

@Composable
private fun Transport(ui: MusicUi, onAction: (PlayerAction) -> Unit) {
    val palette = LocalPalette.current
    val length = ui.now?.durationMs ?: 0L
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        IconButton(stringResource(R.string.music_previous), R.drawable.ic_prev, { onAction(PlayerAction.Previous) }, Modifier.weight(3f).fillMaxHeight())
        if (ui.status == PlayerStatus.PLAYING) {
            IconButton(stringResource(R.string.action_pause), R.drawable.ic_pause, { onAction(PlayerAction.Pause) }, Modifier.weight(4f).fillMaxHeight(), palette.main)
        } else {
            IconButton(stringResource(R.string.action_play), R.drawable.ic_play, { onAction(PlayerAction.Play) }, Modifier.weight(4f).fillMaxHeight(), palette.main)
        }
        IconButton(stringResource(R.string.action_next), R.drawable.ic_next, { onAction(PlayerAction.Next) }, Modifier.weight(3f).fillMaxHeight())
    }
    if (ui.app != null && !ui.app.canSeek) return
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        val back = seekTarget(ui.positionMs, -SEEK_MS, length)
        val forward = seekTarget(ui.positionMs, SEEK_MS, length)
        GloveButton(stringResource(R.string.music_back_15), R.drawable.ic_minus, { onAction(PlayerAction.Seek(back.toULong())) }, Modifier.weight(1f).fillMaxHeight(), enabled = ui.now != null)
        GloveButton(stringResource(R.string.music_forward_15), R.drawable.ic_plus, { onAction(PlayerAction.Seek(forward.toULong())) }, Modifier.weight(1f).fillMaxHeight(), enabled = ui.now != null)
    }
}

@Composable
private fun QueueOrder(ui: MusicUi, onAction: (PlayerAction) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        ToggleButton(
            stringResource(if (ui.shuffle) R.string.music_shuffle_on else R.string.music_shuffle_off),
            R.drawable.ic_shuffle,
            ui.shuffle,
            { onAction(PlayerAction.Shuffle(!ui.shuffle)) },
            Modifier.weight(1f).fillMaxHeight(),
        )
        val repeatText = when (ui.repeat) {
            Repeat.OFF -> R.string.music_repeat_off
            Repeat.ALL -> R.string.music_repeat_all
            Repeat.ONE -> R.string.music_repeat_one
        }
        val nextRepeat = when (ui.repeat) {
            Repeat.OFF -> Repeat.ALL
            Repeat.ALL -> Repeat.ONE
            Repeat.ONE -> Repeat.OFF
        }
        ToggleButton(stringResource(repeatText), R.drawable.ic_repeat, ui.repeat != Repeat.OFF, { onAction(PlayerAction.Repeat(nextRepeat)) }, Modifier.weight(1f).fillMaxHeight())
    }
}

/** Where the host sends the sound of a music app to the group, and stops it. */
@Composable
private fun OtherAppCard(ui: MusicUi, actions: MusicActions) {
    Card(title = stringResource(R.string.music_app)) {
        if (ui.app == null) {
            Text(stringResource(R.string.music_app_why))
            GloveButton(stringResource(R.string.music_capture), R.drawable.ic_capture, actions.startCapture, Modifier.fillMaxWidth())
            Hint(stringResource(R.string.music_capture_hint))
        } else {
            if (!ui.app.hasButtons) Text(stringResource(R.string.music_app_start))
            if (!ui.appAllowed) {
                Text(stringResource(R.string.music_access_why))
                GloveButton(stringResource(R.string.music_access), R.drawable.ic_unlock, actions.allowApp, Modifier.fillMaxWidth())
            }
            GloveButton(stringResource(R.string.music_capture_stop), R.drawable.ic_close, actions.stopCapture, Modifier.fillMaxWidth(), LocalPalette.current.danger)
        }
    }
}

/** The songs that the music app of the host tells about. */
@Composable
private fun Playlist(app: OtherApp, mayControl: Boolean, onAction: (PlayerAction) -> Unit) {
    val name = app.name ?: return
    Text(stringResource(R.string.music_playlist), style = Type.title)
    if (app.playlist.isEmpty()) Text(stringResource(R.string.music_no_playlist, name))
    app.playlist.forEach { song ->
        val isCurrent = song.id == app.current
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) AppIcon(R.drawable.ic_wave)
                Column(Modifier.weight(1f).semantics { selected = isCurrent }) {
                    Text(song.title, style = Type.title)
                    song.artist?.let { Text(it) }
                }
                if (mayControl && !isCurrent) {
                    val play = stringResource(R.string.music_play_song, song.title)
                    IconButton(stringResource(R.string.action_play), R.drawable.ic_play, { onAction(PlayerAction.Jump(song.id)) }, Modifier.semantics { contentDescription = play })
                }
            }
        }
    }
}

/** Music on or off, and how loud, for these ears only. */
@Composable
internal fun MyEars(on: Boolean, level: Int, onOn: (Boolean) -> Unit, onLevel: (Int) -> Unit) {
    Card(title = stringResource(R.string.music_for_you)) {
        ToggleButton(
            stringResource(if (on) R.string.music_on else R.string.music_off),
            if (on) R.drawable.ic_music else R.drawable.ic_volume,
            on,
            { onOn(!on) },
            Modifier.fillMaxWidth(),
        )
        Stepper(
            stringResource(R.string.music_my_volume),
            stringResource(R.string.level_value, level, AppSettings.MAX_LEVEL),
            onLess = { onLevel(level - 1) },
            onMore = { onLevel(level + 1) },
            canLess = level > 0,
            canMore = level < AppSettings.MAX_LEVEL,
        )
        Hint(stringResource(R.string.music_ears_hint))
    }
}

@Composable
private fun SkipButton(ui: MusicUi, onVote: () -> Unit) {
    val text = stringResource(if (ui.voted) R.string.music_skip_voted else R.string.music_skip, ui.votes, ui.votesNeeded)
    GloveButton(text, R.drawable.ic_next, onVote, Modifier.fillMaxWidth(), enabled = !ui.voted)
}

@Composable
private fun Queue(ui: MusicUi, actions: MusicActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.music_queue), style = Type.title)
    if (ui.queue.isEmpty()) {
        Text(stringResource(R.string.music_queue_empty))
        return
    }
    ui.queue.forEachIndexed { index, row ->
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${index + 1}", Modifier.width(36.dp), style = Type.title)
                Column(Modifier.weight(1f)) {
                    Text(row.title, style = Type.title)
                    if (!row.artist.isNullOrBlank()) Text(row.artist)
                    Hint(stringResource(R.string.music_added_by, row.addedBy))
                }
            }
            if (ui.isHost) {
                QueueButtons(row, index, ui.queue.size, actions)
            } else if (row.mine) {
                RemoveButton(row, actions, Modifier.fillMaxWidth())
            }
        }
    }
    if (ui.isHost) {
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
            GloveButton(stringResource(R.string.music_clear), R.drawable.ic_trash, { asking = true }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun QueueButtons(row: MusicRow, index: Int, size: Int, actions: MusicActions) {
    val up = moveTarget(index, -1, size)
    val down = moveTarget(index, 1, size)
    val moveUp = stringResource(R.string.music_move_up, row.title)
    val moveDown = stringResource(R.string.music_move_down, row.title)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        IconButton(
            stringResource(R.string.music_up),
            R.drawable.ic_up,
            { up?.let { actions.move(row.id, it) } },
            Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = moveUp },
            enabled = up != null,
        )
        IconButton(
            stringResource(R.string.music_down),
            R.drawable.ic_down,
            { down?.let { actions.move(row.id, it) } },
            Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = moveDown },
            enabled = down != null,
        )
        RemoveButton(row, actions, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun RemoveButton(row: MusicRow, actions: MusicActions, modifier: Modifier) {
    val remove = stringResource(R.string.music_remove, row.title)
    IconButton(
        stringResource(R.string.music_remove_short),
        R.drawable.ic_trash,
        { actions.remove(row.id) },
        modifier.semantics { contentDescription = remove },
    )
}
