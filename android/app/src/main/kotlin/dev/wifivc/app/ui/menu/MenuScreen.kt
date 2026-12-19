package dev.wifivc.app.ui.menu

import androidx.annotation.DrawableRes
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.Cue
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Badge
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

/** [cue] is null when the action has its own sound. */
private class Tile(
    val text: Int,
    @param:DrawableRes val icon: Int,
    val paint: Paint,
    val badge: Int = 0,
    val cue: Cue? = Cue.Press,
    val onClick: () -> Unit,
)

@Composable
fun MenuScreen(go: (Place) -> Unit, onBack: () -> Unit, onLeave: () -> Unit, model: MenuViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    MenuContent(ui, go, onBack, onMute = model::mute, onSilence = model::silence, onLeave = {
        model.leave()
        onLeave()
    })
}

@Composable
internal fun MenuContent(ui: MenuUi, go: (Place) -> Unit, onBack: () -> Unit, onMute: (Boolean) -> Unit, onSilence: (Boolean) -> Unit, onLeave: () -> Unit) {
    val palette = LocalPalette.current
    val plain = palette.plain
    val tiles = buildList {
        if (ui.connected) {
            val micOff = ui.muted && !ui.silent
            add(Tile(if (micOff) R.string.action_unmute else R.string.action_mute, if (micOff) R.drawable.ic_mic else R.drawable.ic_mic_off, if (micOff) palette.warn else plain, cue = null) { onMute(!micOff) })
            add(Tile(if (ui.silent) R.string.silence_off else R.string.silence_on, if (ui.silent) R.drawable.ic_volume else R.drawable.ic_deafened, if (ui.silent) palette.warn else plain, cue = null) { onSilence(!ui.silent) })
            add(Tile(R.string.music_title, R.drawable.ic_music, plain) { go(Place.Music) })
            add(Tile(R.string.chat_title, R.drawable.ic_chat, plain, badge = ui.unread) { go(Place.Chat) })
            add(Tile(R.string.riders_title, R.drawable.ic_users, plain) { go(Place.Riders) })
        }
        add(Tile(R.string.sound_title, R.drawable.ic_headphones, plain) { go(Place.Sound) })
        add(Tile(R.string.host_title, R.drawable.ic_host, if (ui.isHost) palette.main else plain) { go(Place.Host) })
        add(Tile(R.string.settings_title, R.drawable.ic_settings, plain) { go(Place.Settings) })
        if (ui.joined) add(Tile(R.string.action_leave, R.drawable.ic_leave, palette.danger, onClick = onLeave))
    }
    Screen(stringResource(R.string.menu), onBack) {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
                pair.forEach { MenuTile(it, Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MenuTile(tile: Tile, modifier: Modifier) {
    CompositionLocalProvider(LocalContentColor provides tile.paint.text) {
        Column(
            modifier.painted(tile.paint).gloveClick(cue = tile.cue, onClick = tile.onClick).heightIn(min = 112.dp).padding(12.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(tile.icon, size = Sizes.bigIcon)
                if (tile.badge > 0) Badge(tile.badge)
            }
            Text(stringResource(tile.text), style = Type.title, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}
