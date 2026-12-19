package dev.wifivc.app.ui.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Track

/** Pick songs from the library of the host. */
@Composable
fun SongsScreen(onBack: () -> Unit, model: SongsViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    SongsContent(ui, model::type, model::more, model::add, onBack)
}

@Composable
internal fun SongsContent(ui: SongsUi, onType: (String) -> Unit, onMore: () -> Unit, onAdd: (Track) -> Unit, onBack: () -> Unit) {
    val list = ui.list
    val state = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val info = state.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - PRELOAD
        }
    }
    LaunchedEffect(nearEnd, list.tracks.size, list.loading) {
        if (nearEnd && list.hasMore && !list.loading) onMore()
    }
    Screen(stringResource(R.string.music_add_songs), onBack, scrolls = false) {
        Field(
            stringResource(R.string.songs_search),
            list.text,
            onType,
            keyboard = KeyboardOptions(imeAction = ImeAction.Done),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, verticalArrangement = Arrangement.spacedBy(Sizes.gap)) {
            items(list.tracks, key = { it.id }) { track -> SongRow(track, track.id in ui.added, onAdd) }
            if (list.loading) {
                item { Text(stringResource(R.string.songs_loading), color = LocalPalette.current.quiet) }
            } else if (list.tracks.isEmpty()) {
                item {
                    val none = if (list.text.isBlank()) R.string.songs_none_at_all else R.string.songs_none
                    Text(stringResource(none))
                }
            }
        }
    }
}

@Composable
private fun SongRow(track: Track, added: Boolean, onAdd: (Track) -> Unit) {
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = Type.strong)
                track.artist?.takeIf { it.isNotBlank() }?.let { Hint(it) }
            }
            GloveButton(
                stringResource(if (added) R.string.songs_added else R.string.songs_add),
                if (added) R.drawable.ic_check else R.drawable.ic_plus,
                { onAdd(track) },
                paint = if (added) LocalPalette.current.main else LocalPalette.current.plain,
                height = Sizes.indoorTouch,
            )
        }
    }
}

private const val PRELOAD = 3
