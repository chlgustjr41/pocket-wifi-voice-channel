package dev.wifivc.app.ui.music

import dev.wifivc.app.core.AppResult
import dev.wifivc.engine.model.LibraryPage
import dev.wifivc.engine.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the song list shows. */
data class SongList(
    /** What the rider has typed, also while the search waits. */
    val text: String = "",
    val tracks: List<Track> = emptyList(),
    val total: Int = 0,
    val nextPage: Int = 0,
    val loading: Boolean = true,
    val failed: Boolean = false,
) {
    val hasMore: Boolean get() = !failed && tracks.size < total
}

/** Searches the host's songs page by page. It waits until the rider stops typing. */
internal class SongSearch(
    private val scope: CoroutineScope,
    private val fetch: suspend (query: String, page: UInt) -> AppResult<LibraryPage>,
    private val waitMs: Long = DEBOUNCE_MS,
) {
    private val typed = MutableStateFlow("")
    private val _list = MutableStateFlow(SongList())
    private var query = ""

    /** Counts the searches, so that the late answer of an old one is thrown away. */
    private var generation = 0

    val list: StateFlow<SongList> = _list

    init {
        scope.launch {
            // The empty search, which shows everything, needs no waiting.
            @OptIn(FlowPreview::class)
            typed.debounce { if (it.isEmpty()) 0L else waitMs }.map(String::trim).distinctUntilChanged().collectLatest(::search)
        }
    }

    fun type(text: String) {
        typed.value = text
        _list.update { it.copy(text = text) }
    }

    /** The next page. Does nothing while one is on its way. */
    fun more() {
        val now = _list.value
        if (now.loading || !now.hasMore) return
        _list.update { it.copy(loading = true) }
        val mine = generation
        scope.launch { load(query, now.nextPage, mine) }
    }

    private suspend fun search(text: String) {
        query = text
        val mine = ++generation
        _list.update { it.copy(tracks = emptyList(), total = 0, nextPage = 0, loading = true, failed = false) }
        load(text, 0, mine)
    }

    private suspend fun load(text: String, page: Int, mine: Int) {
        val answer = fetch(text, page.toUInt())
        if (mine != generation) return
        _list.update { list ->
            when (answer) {
                is AppResult.Failed -> list.copy(loading = false, failed = true)
                is AppResult.Done -> {
                    val tracks = (list.tracks + answer.value.tracks).distinctBy { it.id }
                    // An empty page ends the list, whatever the total says.
                    val total = if (answer.value.tracks.isEmpty()) tracks.size else answer.value.total.toInt()
                    list.copy(tracks = tracks, total = total, nextPage = answer.value.page.toInt() + 1, loading = false)
                }
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}
