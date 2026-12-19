package dev.wifivc.app.ui.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.orTell
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.engine.model.Track
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SongsUi(val list: SongList, /** Songs that were just added to the queue. */ val added: Set<String>)

@HiltViewModel
class SongsViewModel @Inject constructor(private val room: VoiceRoom, private val messages: Messages) : ViewModel() {
    private val search = SongSearch(viewModelScope, { query, page -> room.ask { searchSongs(query, page) }.orTell(messages) })
    private val added = MutableStateFlow<Set<String>>(emptySet())

    val ui: StateFlow<SongsUi> = combine(search.list, added, ::SongsUi)
        .stateIn(viewModelScope, SharingStarted.Eagerly, SongsUi(search.list.value, emptySet()))

    fun type(text: String) = search.type(text)

    fun more() = search.more()

    fun add(track: Track) {
        if (track.id in added.value) return
        viewModelScope.launch {
            if (room.ask { addToQueue(track.id) }.orTell(messages) is AppResult.Done) {
                added.update { it + track.id }
                delay(ADDED_MS)
                added.update { it - track.id }
            }
        }
    }

    private companion object {
        const val ADDED_MS = 2_500L
    }
}
