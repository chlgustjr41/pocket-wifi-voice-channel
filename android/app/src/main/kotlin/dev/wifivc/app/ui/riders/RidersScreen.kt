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
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.MyVolume
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Stepper
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.ride.RiderTile
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import kotlin.math.min
import kotlinx.coroutines.flow.first

internal class RidersActions(
    val join: (UInt) -> Unit,
    val setLevel: (name: String, level: Int) -> Unit,
    val setMusicOn: (Boolean) -> Unit,
    val setMusicLevel: (Int) -> Unit,
    val remove: (memberId: String) -> Unit,
)

@Composable
fun RidersScreen(onBack: () -> Unit, first: String? = null, model: RidersViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val actions = RidersActions(model::join, model::setLevel, model::setMusicOn, model::setMusicLevel, model::remove)
    ui?.let { RidersContent(it, actions, onBack, first) }
}

/** [first] is the rider to begin with. The way back from there skips the list. */
@Composable
internal fun RidersContent(ui: RidersUi, actions: RidersActions, onBack: () -> Unit, first: String? = null) {
    var selected by rememberSaveable { mutableStateOf(first) }
    val person = selected?.let(ui::find)
    val close = { if (selected == first) onBack() else selected = null }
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
            Tiles(group.members, ui.myId, onSelect)
        }
        if (ui.web.isNotEmpty()) {
            Text(stringResource(R.string.riders_web), style = Type.title)
            Tiles(ui.web, ui.myId, onSelect)
        }
    }
}

/** Two in a row, like on the Ride screen. Nobody can open themselves. */
@Composable
private fun Tiles(members: List<Member>, myId: String?, onSelect: (String) -> Unit) {
    members.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
            pair.forEach { member ->
                RiderTile(member, { onSelect(member.id) }.takeIf { member.id != myId }, Modifier.weight(1f).fillMaxHeight())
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
            AppIcon(if (tile.mine) R.drawable.ic_check else R.drawable.ic_hash)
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
    var asking by rememberSaveable { mutableStateOf(false) }
    Screen(person.name, onBack) {
        RiderTile(person, null, Modifier.fillMaxWidth())
        Card {
            Fact(stringResource(R.string.riders_uses), stringResource(person.kind.word()))
            person.battery?.let { Fact(stringResource(R.string.riders_battery), stringResource(R.string.percent, it.toInt())) }
            person.signalDbm?.let { Fact(stringResource(R.string.riders_signal), stringResource(R.string.riders_dbm, it)) }
        }
        if (person.kind == MemberKind.DJ) {
            // The host has the volume in the music app.
            if (!ui.iAmHost) Card { MyVolume(ui.musicOn, ui.musicLevel, actions.setMusicOn, actions.setMusicLevel) }
        } else if (person.kind != MemberKind.WEB) {
            Hearing(person, ui.levels[person.name] ?: AppSettings.NORMAL_LEVEL, actions.setLevel)
        }
        if (ui.iAmHost && person.kind != MemberKind.DJ) {
            if (asking) {
                ConfirmCard(
                    stringResource(R.string.riders_remove_ask, person.name),
                    stringResource(R.string.riders_remove),
                    onYes = {
                        asking = false
                        actions.remove(person.id)
                    },
                    onNo = { asking = false },
                )
            } else {
                GloveButton(stringResource(R.string.riders_remove), R.drawable.ic_leave, { asking = true }, Modifier.fillMaxWidth(), LocalPalette.current.danger)
            }
        }
    }
}

/** Mute and volume for these ears only. */
@Composable
private fun Hearing(person: Member, level: Int, onLevel: (name: String, level: Int) -> Unit) {
    val palette = LocalPalette.current
    Card(title = stringResource(R.string.riders_for_you)) {
        if (level == 0) {
            GloveButton(stringResource(R.string.riders_unmute), R.drawable.ic_volume, { onLevel(person.name, AppSettings.NORMAL_LEVEL) }, Modifier.fillMaxWidth(), palette.warn)
        } else {
            GloveButton(stringResource(R.string.riders_mute), R.drawable.ic_deafened, { onLevel(person.name, 0) }, Modifier.fillMaxWidth())
        }
        Stepper(
            stringResource(R.string.riders_volume),
            stringResource(R.string.level_value, level, AppSettings.MAX_LEVEL),
            onLess = { onLevel(person.name, level - 1) },
            onMore = { onLevel(person.name, level + 1) },
            canLess = level > 0,
            canMore = level < AppSettings.MAX_LEVEL,
        )
    }
}

private fun MemberKind.word(): Int = when (this) {
    MemberKind.APP -> R.string.riders_kind_app
    MemberKind.MUMBLE -> R.string.rider_mumble
    MemberKind.DJ -> R.string.rider_dj
    MemberKind.WEB -> R.string.rider_web
}
