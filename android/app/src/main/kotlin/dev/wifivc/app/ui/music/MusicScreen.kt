package dev.wifivc.app.ui.music

import android.app.Activity
import android.media.projection.MediaProjectionManager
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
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
import dev.wifivc.engine.PlayerAction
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
        setMusicOn = model::setMusicOn,
        setMusicLevel = model::setMusicLevel,
    )
    ui?.let { MusicContent(it, actions, onBack) }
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
        if (ui.isHost) HostControls(ui, actions)
        MyEars(ui.musicOn, ui.musicLevel, actions.setMusicOn, actions.setMusicLevel)
        if (ui.isMember) {
            if (!ui.isHost && ui.now != null) SkipButton(ui, actions.skipVote)
            GloveButton(stringResource(R.string.music_add_songs), R.drawable.ic_plus, actions.addSongs, Modifier.fillMaxWidth())
        } else if (ui.role != null) {
            Text(stringResource(R.string.music_need_pin))
            GloveButton(stringResource(R.string.pin_enter), R.drawable.ic_unlock, actions.askForPin, Modifier.fillMaxWidth())
        }
        Queue(ui, actions)
    }
}

@Composable
private fun NowPlayingCard(ui: MusicUi) {
    val (icon, word) = when (ui.status) {
        PlayerStatus.PLAYING -> R.drawable.ic_play to R.string.music_state_playing
        PlayerStatus.PAUSED -> R.drawable.ic_pause to R.string.music_state_paused
        PlayerStatus.CAPTURING -> R.drawable.ic_capture to R.string.music_state_capture
        PlayerStatus.IDLE -> R.drawable.ic_music to R.string.music_idle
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
            Hint(stringResource(R.string.music_added_by, now.addedBy))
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

@Composable
private fun HostControls(ui: MusicUi, actions: MusicActions) {
    val palette = LocalPalette.current
    val playing = ui.status == PlayerStatus.PLAYING
    val length = ui.now?.durationMs ?: 0L
    Card(title = stringResource(R.string.music_for_everybody)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
            IconButton(stringResource(R.string.music_previous), R.drawable.ic_prev, { actions.player(PlayerAction.Previous) }, Modifier.weight(1f).fillMaxHeight())
            if (playing) {
                GloveButton(stringResource(R.string.action_pause), R.drawable.ic_pause, { actions.player(PlayerAction.Pause) }, Modifier.weight(2f).fillMaxHeight(), palette.main, Sizes.mainTouch)
            } else {
                GloveButton(stringResource(R.string.action_play), R.drawable.ic_play, { actions.player(PlayerAction.Play) }, Modifier.weight(2f).fillMaxHeight(), palette.main, Sizes.mainTouch)
            }
            IconButton(stringResource(R.string.action_next), R.drawable.ic_next, { actions.player(PlayerAction.Next) }, Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
            val back = seekTarget(ui.positionMs, -SEEK_MS, length)
            val forward = seekTarget(ui.positionMs, SEEK_MS, length)
            GloveButton(stringResource(R.string.music_back_15), R.drawable.ic_minus, { actions.player(PlayerAction.Seek(back.toULong())) }, Modifier.weight(1f).fillMaxHeight(), enabled = ui.now != null)
            GloveButton(stringResource(R.string.music_forward_15), R.drawable.ic_plus, { actions.player(PlayerAction.Seek(forward.toULong())) }, Modifier.weight(1f).fillMaxHeight(), enabled = ui.now != null)
        }
        Stepper(
            stringResource(R.string.music_group_volume),
            stringResource(R.string.percent, ui.volume),
            onLess = { actions.player(PlayerAction.Volume((ui.volume - VOLUME_STEP).coerceAtLeast(0).toUByte())) },
            onMore = { actions.player(PlayerAction.Volume((ui.volume + VOLUME_STEP).coerceAtMost(100).toUByte())) },
            canLess = ui.volume > 0,
            canMore = ui.volume < 100,
        )
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
            ToggleButton(
                stringResource(if (ui.shuffle) R.string.music_shuffle_on else R.string.music_shuffle_off),
                R.drawable.ic_shuffle,
                ui.shuffle,
                { actions.player(PlayerAction.Shuffle(!ui.shuffle)) },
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
            ToggleButton(stringResource(repeatText), R.drawable.ic_repeat, ui.repeat != Repeat.OFF, { actions.player(PlayerAction.Repeat(nextRepeat)) }, Modifier.weight(1f).fillMaxHeight())
        }
        if (ui.canCapture) {
            if (ui.status == PlayerStatus.CAPTURING) {
                GloveButton(stringResource(R.string.music_capture_stop), R.drawable.ic_close, actions.stopCapture, Modifier.fillMaxWidth(), palette.danger)
            } else {
                GloveButton(stringResource(R.string.music_capture), R.drawable.ic_capture, actions.startCapture, Modifier.fillMaxWidth())
            }
            Hint(stringResource(R.string.music_capture_hint))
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
