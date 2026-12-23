package dev.wifivc.app.ui.race

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.settings.BoardStore
import dev.wifivc.app.settings.SavedBoard
import dev.wifivc.app.settings.race
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.theme.Sizes
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SavedBoardsViewModel @Inject constructor(private val store: BoardStore) : ViewModel() {
    val boards: StateFlow<List<SavedBoard>?> = store.boards.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    fun delete(id: Long) {
        viewModelScope.launch { store.delete(id) }
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}

@Composable
fun SavedBoardsScreen(onBack: () -> Unit, model: SavedBoardsViewModel = hiltViewModel()) {
    val boards by model.boards.collectAsStateWithLifecycle()
    boards?.let { SavedBoardsContent(it, model::delete, onBack) }
}

/** The leaderboards that the rider has saved, the newest first. */
@Composable
internal fun SavedBoardsContent(boards: List<SavedBoard>, onDelete: (Long) -> Unit, onBack: () -> Unit) {
    Screen(stringResource(R.string.boards_title), onBack) {
        if (boards.isEmpty()) return@Screen Text(stringResource(R.string.boards_none))
        Group {
            boards.forEach { board ->
                val race = board.race()
                key(board.id) {
                    FoldRow(board.title, R.drawable.ic_flag, dayAndTime(board.id, LocalConfiguration.current.locales[0])) {
                        var deleting by rememberSaveable { mutableStateOf(false) }
                        if (race.about().isNotEmpty()) Hint(race.about())
                        Board(race)
                        if (deleting) {
                            DeleteBoard({ onDelete(board.id) }) { deleting = false }
                        } else {
                            GloveButton(stringResource(R.string.race_delete), R.drawable.ic_trash, { deleting = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
                        }
                    }
                }
            }
        }
    }
}
