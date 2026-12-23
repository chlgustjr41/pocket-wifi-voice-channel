package dev.wifivc.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Badge
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Paint
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

/** The main places of the app, always in the same order. The host has one more, in the color of the host. */
@Composable
fun BottomBar(tab: Place, isHost: Boolean, unread: Int, onTab: (Place) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .background(palette.card.area)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(4.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Tab(R.string.tab_ride, R.drawable.ic_ride, tab == Place.Ride, palette.main, { onTab(Place.Ride) }, Modifier.weight(1f))
        Tab(R.string.chat_title, R.drawable.ic_chat, tab == Place.Chat, palette.main, { onTab(Place.Chat) }, Modifier.weight(1f), badge = unread)
        Tab(R.string.music_title, R.drawable.ic_music, tab == Place.Music, palette.main, { onTab(Place.Music) }, Modifier.weight(1f))
        Tab(R.string.tab_map, R.drawable.ic_map, tab == Place.Map, palette.main, { onTab(Place.Map) }, Modifier.weight(1f))
        Tab(R.string.tab_me, R.drawable.ic_me, tab == Place.Me, palette.main, { onTab(Place.Me) }, Modifier.weight(1f))
        if (isHost) Tab(R.string.tab_host, R.drawable.ic_host, tab == Place.Host, palette.host, { onTab(Place.Host) }, Modifier.weight(1f), accent = true)
    }
}

/** With [accent] the tab has its color also while another one is open. */
@Composable
private fun Tab(text: Int, @DrawableRes icon: Int, chosen: Boolean, paint: Paint, onClick: () -> Unit, modifier: Modifier, badge: Int = 0, accent: Boolean = false) {
    val palette = LocalPalette.current
    val color by animateColorAsState(if (chosen) paint.text else if (accent) paint.area else palette.quiet, label = "tab")
    val area by animateColorAsState(if (chosen) paint.area else paint.area.copy(alpha = 0f), label = "tab area")
    CompositionLocalProvider(LocalContentColor provides color) {
        Column(
            modifier
                .clip(Corner)
                .background(area)
                .gloveClick(role = Role.Tab, onClick = onClick)
                .semantics { selected = chosen }
                .heightIn(min = Sizes.touch),
            Arrangement.Center,
            Alignment.CenterHorizontally,
        ) {
            Box {
                AppIcon(icon)
                if (badge > 0) Badge(badge, Modifier.align(Alignment.TopEnd).padding(start = 18.dp))
            }
            Text(stringResource(text), style = Type.tab, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
