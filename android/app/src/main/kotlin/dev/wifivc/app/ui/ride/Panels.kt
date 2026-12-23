package dev.wifivc.app.ui.ride

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.MovingRows
import dev.wifivc.app.ui.components.MyVolume
import dev.wifivc.app.ui.components.Rolling
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.components.Sideways
import dev.wifivc.app.ui.components.VolumeInput
import dev.wifivc.app.ui.components.icon
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.LocalWaiting
import dev.wifivc.app.ui.host.DjSettings
import dev.wifivc.app.ui.music.OrderButtons
import dev.wifivc.app.ui.music.Progress
import dev.wifivc.app.ui.music.SongRow
import dev.wifivc.app.ui.race.RaceBox
import dev.wifivc.app.ui.riders.ChannelTile
import dev.wifivc.app.ui.riders.RiderSettings
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.RunMark
import kotlinx.coroutines.delay

/** What can take the place of the talk zone for a moment. */
internal enum class Panel { None, Channels, Media, Me, Rider, Dj, Leave }

/** After this time without a touch the talk zone comes back, because a rider may forget the panel. */
internal const val PANEL_CLOSES_MS = 15_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PanelBox(panel: Panel, ui: RideUi, rider: Member?, go: (Place) -> Unit, actions: RideActions, position: () -> Long, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    var touched by remember { mutableStateOf(false) }
    val waiting = LocalWaiting.current ?: remember { mutableStateOf(false) }
    val hasRace = ui.race != null || ui.iAmHost || ui.races.isNotEmpty()
    var race by rememberSaveable { mutableStateOf(ui.race != null) }
    val close by rememberUpdatedState(onClose)
    // Screen readers need more time.
    val patience = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(PANEL_CLOSES_MS, containsControls = true) ?: PANEL_CLOSES_MS
    if (!touched && !waiting.value && !WindowInsets.isImeVisible) {
        LaunchedEffect(patience) {
            delay(patience)
            close()
        }
    }
    CompositionLocalProvider(LocalContentColor provides palette.card.text, LocalWaiting provides waiting) {
        Column(
            modifier
                .fillMaxWidth()
                .painted(palette.card)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) touched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    }
                }
                .padding(12.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                if (panel == Panel.Media && hasRace) {
                    // Two short pages, so nobody has to scroll with gloves.
                    val pages = listOf(false to stringResource(R.string.music_title), true to stringResource(R.string.race_title))
                    Segments(pages, race, { race = it }, Modifier.weight(1f), height = Sizes.touch, role = Role.Tab)
                    BareButton(stringResource(R.string.close), R.drawable.ic_close, onClose)
                    return@Row
                }
                val title = when (panel) {
                    Panel.Channels -> stringResource(R.string.ride_change_channel)
                    Panel.Media -> stringResource(R.string.music_title)
                    Panel.Leave -> stringResource(R.string.action_leave)
                    Panel.Dj -> ui.dj?.name.orEmpty()
                    Panel.Me, Panel.Rider, Panel.None -> rider?.name.orEmpty()
                }
                Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BareButton(stringResource(R.string.close), R.drawable.ic_close, onClose)
            }
            if (panel == Panel.Media) {
                Sideways(race && hasRace, { if (it) 1 else 0 }, Modifier.weight(1f, fill = false)) { showsRace ->
                    PanelPage {
                        if (showsRace) RaceBox(ui.race, ui.races, ui.iAmHost, actions.board) else Media(ui, go, actions, position)
                    }
                }
                return@Column
            }
            PanelPage(Modifier.weight(1f, fill = false)) {
                when (panel) {
                    Panel.Channels -> ui.channels.forEach { tile ->
                        ChannelTile(tile) {
                            onClose()
                            if (!tile.mine) actions.changeChannel(tile.id)
                        }
                    }
                    Panel.Me -> Me(ui, go, actions)
                    Panel.Rider -> if (rider != null) RiderSettings(rider, ui.volumes[rider.name] ?: AppSettings.NORMAL_VOLUME, ui.iAmHost, actions.setVolume, actions.remove, { mark: RunMark -> actions.mark(rider.id, mark) }.takeIf { ui.iAmHost && ui.race != null })
                    Panel.Dj -> Dj(ui, go, actions)
                    Panel.Leave -> ConfirmCard(
                        stringResource(R.string.ride_leave_ask),
                        stringResource(R.string.ride_leave),
                        onYes = {
                            onClose()
                            actions.leave()
                        },
                        onNo = onClose,
                    )
                    Panel.Media, Panel.None -> Unit
                }
            }
        }
    }
}

/** What does not fit scrolls. */
@Composable
private fun PanelPage(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), content = content)

/** How everybody else hears me, and what I hear with. */
@Composable
private fun Me(ui: RideUi, go: (Place) -> Unit, actions: RideActions) {
    val palette = LocalPalette.current
    val micOff = ui.muted || ui.deafened
    VolumeInput(stringResource(R.string.ride_mic_volume), ui.micVolume, actions.setMicVolume, hint = stringResource(R.string.volume_hint))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        val one = Modifier.weight(1f).fillMaxHeight()
        IconButton(stringResource(if (micOff) R.string.ride_mic_off else R.string.ride_mic), if (micOff) R.drawable.ic_mic_off else R.drawable.ic_mic, { actions.mute(!micOff) }, one, if (micOff) palette.warn else palette.plain)
        IconButton(stringResource(if (ui.deafened) R.string.ride_sound_off else R.string.ride_sound), if (ui.deafened) R.drawable.ic_deafened else R.drawable.ic_volume, { actions.silence(!ui.deafened) }, one, if (ui.deafened) palette.warn else palette.plain)
        IconButton(ui.audio.earwear ?: stringResource(R.string.sound_phone), ui.audioMode.icon, { go(Place.Sound) }, one)
    }
}

/** The host sets the music for everybody. Everybody else sets it for their own ears. */
@Composable
private fun Dj(ui: RideUi, go: (Place) -> Unit, actions: RideActions) {
    val volume = (ui.music as? MusicBar.Music)?.volume
    if (ui.djChoice != null) {
        DjSettings(ui.djChoice, actions.changeDj)
        GloveButton(stringResource(R.string.ride_dj_more), R.drawable.ic_settings, { go(Place.Music) }, Modifier.fillMaxWidth())
    } else if (volume != null) {
        MyVolume(volume.on, volume.level, actions.setMusicOn, actions.setMusicVolume)
    }
}

/** The song with its buttons for everybody, and the volume for these ears. */
@Composable
private fun Media(ui: RideUi, go: (Place) -> Unit, actions: RideActions, position: () -> Long) {
    val music = ui.music
    var showsNext by rememberSaveable { mutableStateOf(false) }
    if (music is MusicBar.Music) {
        val wide = Modifier.fillMaxWidth()
        if (showsNext && music.next.isNotEmpty()) {
            GloveButton(stringResource(R.string.music_player), R.drawable.ic_down, { showsNext = false }, wide)
            NextSongs(music.next, actions.player)
            return
        }
        val nothing = if (music.buttons == MusicButtons.None) R.string.other_app else R.string.music_idle
        val song = listOfNotNull(music.title, music.artist?.takeIf { it.isNotBlank() }).joinToString(" · ")
        Rolling(song.ifEmpty { stringResource(nothing) }, wide) { Text(it, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (music.title != null) Progress(music.lengthMs, look = null, position)
        val openNext = { showsNext = true }.takeIf { music.next.isNotEmpty() }
        if (music.buttons == MusicButtons.Player) {
            Player(music, actions.player, openNext)
        } else if (openNext != null) {
            GloveButton(stringResource(R.string.music_next), R.drawable.ic_list, openNext, wide)
        }
        if (music.volume != null) MyVolume(music.volume.on, music.volume.level, actions.setMusicOn, actions.setMusicVolume)
    } else {
        GloveButton(stringResource(R.string.ride_no_dj), R.drawable.ic_music, { go(Place.Music) }, Modifier.fillMaxWidth())
    }
}

/** What comes after this song. Where it is possible, a touch plays it now. */
@Composable
private fun NextSongs(songs: List<MusicBar.NextSong>, onAction: (PlayerAction) -> Unit) {
    Group {
        // A song can be in the list twice.
        val rows = songs.mapIndexed { index, song -> song to songs.take(index).count { it == song } }
        MovingRows(rows, { it }) { (song, _) ->
            SongRow(
                song.title,
                song.artist,
                R.drawable.ic_play.takeIf { song.jump != null },
                spoken = stringResource(R.string.music_play_song, song.title),
                onClick = song.jump?.let { { onAction(PlayerAction.Jump(it)) } },
            )
        }
    }
}

@Composable
private fun Player(music: MusicBar.Music, onAction: (PlayerAction) -> Unit, onNext: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        val one = Modifier.weight(1f)
        val (word, icon) = if (music.playing) R.string.action_pause to R.drawable.ic_pause else R.string.action_play to R.drawable.ic_play
        BareButton(stringResource(R.string.music_previous), R.drawable.ic_prev, { onAction(PlayerAction.Previous) }, one)
        BareButton(stringResource(word), icon, { onAction(if (music.playing) PlayerAction.Pause else PlayerAction.Play) }, one, LocalPalette.current.main)
        BareButton(stringResource(R.string.action_next), R.drawable.ic_next, { onAction(PlayerAction.Next) }, one)
        if (onNext != null) BareButton(stringResource(R.string.music_next), R.drawable.ic_list, onNext, one)
    }
    if (music.order != null) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { OrderButtons(music.order.shuffle, music.order.repeat, onAction, Modifier.weight(1f)) }
    }
}
