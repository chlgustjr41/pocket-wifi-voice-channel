package dev.wifivc.app.ui.music

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.app.track
import dev.wifivc.engine.model.Track
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class MusicSongsContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val typed = mutableListOf<String>()
    private val added = mutableListOf<Track>()
    private var more = 0

    private fun show(list: SongList, addedIds: Set<String> = emptySet()) =
        rule.showApp(language = language) { SongsContent(SongsUi(list, addedIds), { typed += it }, { more++ }, { added += it }, {}) }

    private val songs = listOf(track("a", "Wind"), track("b", "Snow"))

    @Test
    fun `the songs are shown with an add button each`() {
        show(SongList(tracks = songs, total = 2, loading = false))
        rule.assertShows("Wind")
        rule.assertShows("Snow")
        rule.press(text(R.string.songs_add))
        assertEquals(listOf("a"), added.map { it.id })
    }

    @Test
    fun `a song that was added says so`() {
        show(SongList(tracks = songs, total = 2, loading = false), addedIds = setOf("a"))
        rule.assertShows(text(R.string.songs_added))
    }

    @Test
    fun `an empty search says that nothing was found`() {
        show(SongList(text = "xyz", loading = false))
        rule.assertShows(text(R.string.songs_none))
    }

    @Test
    fun `a host without any songs says so`() {
        show(SongList(loading = false))
        rule.assertShows(text(R.string.songs_none_at_all))
    }

    @Test
    fun `while loading the list says so`() {
        show(SongList(loading = true))
        rule.assertShows(text(R.string.songs_loading))
        rule.assertMissing(text(R.string.songs_none))
    }

    @Test
    fun `typing goes to the search`() {
        show(SongList(loading = false, tracks = songs, total = 2))
        rule.onNodeWithText(text(R.string.songs_search)).performTextInput("wi")
        assertEquals("wi", typed.last())
    }
}
