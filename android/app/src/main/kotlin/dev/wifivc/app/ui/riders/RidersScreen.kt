package dev.wifivc.app.ui.riders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.MyVolume
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.VolumeInput
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.ride.RiderTile
import dev.wifivc.app.ui.ride.runTime
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.RunMark
import dev.wifivc.engine.model.RunState
import kotlin.math.min

internal class RidersActions(
    val join: (UInt) -> Unit,
    val setVolume: (name: String, volume: Int) -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicVolume: (Int) -> Unit,
    val remove: (memberId: String) -> Unit,
    val mark: (memberId: String, RunMark) -> Unit,
)

@Composable
fun RidersScreen(onBack: () -> Unit, model: RidersViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val actions = RidersActions(model::join, model::setVolume, model::setMusicOn, model::setMusicVolume, model::remove, model::mark)
    ui?.let { RidersContent(it, actions, onBack) }
}

@Composable
internal fun RidersContent(ui: RidersUi, actions: RidersActions, onBack: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val person = selected?.let(ui::find)
    val close = { selected = null }
    BackHandler(enabled = person != null, onBack = close)
    if (person == null) {
        RiderList(ui, actions, onSelect = { selected = it }, onBack)
    } else {
        RiderDetail(person, ui, actions, onBack = close)
    }
}

@Composable
private fun RiderList(ui: RidersUi, actions: RidersActions, onSelect: (String) -> Unit, onBack: () -> Unit) {
    Screen(stringResource(R.string.riders_title), onBack) {
        ui.tiles.forEach { ChannelTile(it) { actions.join(it.id) } }
        ui.groups.forEach { group ->
            Text(group.name ?: stringResource(R.string.riders_no_channel), style = Type.title)
            Tiles(group.members, ui, onSelect)
        }
        if (ui.web.isNotEmpty()) {
            Text(stringResource(R.string.riders_web), style = Type.title)
            Tiles(ui.web, ui, onSelect)
        }
    }
}

/** Two in a row, like on the Ride screen. Nobody can open themselves. */
@Composable
private fun Tiles(members: List<Member>, ui: RidersUi, onSelect: (String) -> Unit) {
    members.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
            pair.forEach { member ->
                RiderTile(member, { onSelect(member.id) }.takeIf { member.id != ui.myId }, Modifier.weight(1f).fillMaxHeight(), silenced = ui.volumes[member.name] == 0)
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ChannelTile(tile: ChannelTile, onJoin: () -> Unit) {
    val palette = LocalPalette.current
    val paint = if (tile.mine) palette.main else palette.plain
    CompositionLocalProvider(LocalContentColor provides paint.text) {
        Row(
            Modifier.fillMaxWidth().painted(paint).gloveClick(onClick = onJoin).heightIn(min = Sizes.touch).padding(horizontal = 16.dp, vertical = 10.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            AppIcon(R.drawable.ic_hash)
            Column(Modifier.weight(1f)) {
                Text(tile.name, style = Type.name)
                Text(stringResource(R.string.riders_people, tile.people), style = Type.strong)
            }
            if (tile.mine) Text(stringResource(R.string.riders_here), style = Type.strong)
        }
    }
}

@Composable
private fun RiderDetail(person: Member, ui: RidersUi, actions: RidersActions, onBack: () -> Unit) {
    Screen(person.name, onBack) {
        RiderTile(person, null, Modifier.fillMaxWidth(), silenced = ui.volumes[person.name] == 0)
        if (person.kind == MemberKind.DJ) {
            // The host has the volume in the music app.
            if (!ui.iAmHost) Card { MyVolume(ui.musicOn, ui.musicVolume, actions.setMusicOn, actions.setMusicVolume) }
        } else {
            RiderSettings(person, ui.volumes[person.name] ?: AppSettings.NORMAL_VOLUME, ui.iAmHost, actions.setVolume, actions.remove, { mark: RunMark -> actions.mark(person.id, mark) }.takeIf { ui.iAmHost && ui.racing })
        }
    }
}

/** What I can do about one rider. Mute and volume are for these ears only. [mark] is there for the host while a race is on. */
@Composable
internal fun RiderSettings(
    person: Member,
    volume: Int,
    iAmHost: Boolean,
    setVolume: (name: String, volume: Int) -> Unit,
    remove: (id: String) -> Unit,
    mark: ((RunMark) -> Unit)?,
) {
    val palette = LocalPalette.current
    var asking by rememberSaveable(person.id) { mutableStateOf(false) }
    // First, because at the finish there is no time to look for it.
    if (mark != null) RunButtons(person, mark)
    Hint(
        listOfNotNull(
            stringResource(person.kind.word()),
            person.battery?.let { stringResource(R.string.riders_battery) + " " + stringResource(R.string.percent, it.toInt()) },
            person.signalDbm?.let { stringResource(R.string.riders_signal) + " " + stringResource(R.string.riders_dbm, it) },
        ).joinToString(" · "),
    )
    val isHeard = person.kind != MemberKind.WEB
    if (isHeard) VolumeInput(stringResource(R.string.riders_volume), volume, { setVolume(person.name, it) }, hint = stringResource(R.string.volume_hint))
    if (asking) {
        ConfirmCard(
            stringResource(R.string.riders_remove_ask, person.name),
            stringResource(R.string.riders_remove),
            onYes = {
                asking = false
                remove(person.id)
            },
            onNo = { asking = false },
        )
        return
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        val one = Modifier.weight(1f).fillMaxHeight()
        if (isHeard) {
            val muted = volume == 0
            IconButton(
                stringResource(if (muted) R.string.riders_unmute else R.string.riders_mute),
                if (muted) R.drawable.ic_volume else R.drawable.ic_deafened,
                { setVolume(person.name, if (muted) AppSettings.NORMAL_VOLUME else 0) },
                one,
                if (muted) palette.warn else palette.plain,
            )
        }
        if (iAmHost) IconButton(stringResource(R.string.riders_remove), R.drawable.ic_leave, { asking = true }, one, palette.danger)
    }
}

/** The host records the run of somebody else: go at the start, goal at the bottom. */
@Composable
private fun RunButtons(person: Member, mark: (RunMark) -> Unit) {
    val palette = LocalPalette.current
    val underWay = person.run == RunState.RUNNING
    Text(stringResource(R.string.run_record), style = Type.strong)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        if (underWay) {
            val time = person.runSince?.let { "  " + runTime(it.toLong()) }.orEmpty()
            GloveButton(stringResource(R.string.run_goal) + time, R.drawable.ic_flag, { mark(RunMark.GOAL) }, Modifier.weight(1f).fillMaxHeight(), palette.talk)
            GloveButton(stringResource(R.string.cancel), null, { mark(RunMark.CANCEL) }, Modifier.fillMaxHeight())
        } else {
            GloveButton(stringResource(R.string.run_go), R.drawable.ic_flag, { mark(RunMark.GO) }, Modifier.weight(1f), palette.host)
        }
    }
}

private fun MemberKind.word(): Int = when (this) {
    MemberKind.APP -> R.string.riders_kind_app
    MemberKind.MUMBLE -> R.string.rider_mumble
    MemberKind.DJ -> R.string.rider_dj
    MemberKind.WEB -> R.string.rider_web
}
