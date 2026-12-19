package dev.wifivc.app.ui.music

import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Problem
import dev.wifivc.app.track
import dev.wifivc.engine.model.LibraryPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SongSearchTest {
    /** A host with [total] songs called "s0", "s1" and so on. */
    private class FakeLibrary(val total: Int, val pageSize: Int = 3) {
        val asked = mutableListOf<Pair<String, UInt>>()
        var fail = false

        suspend fun page(query: String, page: UInt): AppResult<LibraryPage> {
            asked += query to page
            if (fail) return AppResult.Failed(Problem.NoAnswer)
            val all = (0 until total).map { "s$it" }.filter { it.contains(query) }
            val tracks = all.drop(page.toInt() * pageSize).take(pageSize).map { track(it) }
            return AppResult.Done(LibraryPage(tracks, all.size.toUInt(), page, pageSize.toUInt()))
        }
    }

    private fun TestScope.search(library: FakeLibrary) = SongSearch(this, library::page)

    @Test
    fun `it shows the first page at once`() = runTest {
        val library = FakeLibrary(total = 7)
        val search = search(library)
        runCurrent()
        assertEquals(listOf("" to 0u), library.asked)
        assertEquals(listOf("s0", "s1", "s2"), search.list.value.tracks.map { it.id })
        assertEquals(7, search.list.value.total)
        assertFalse(search.list.value.loading)
        assertTrue(search.list.value.hasMore)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `more pages come one after the other until the list is full`() = runTest {
        val library = FakeLibrary(total = 7)
        val search = search(library)
        runCurrent()
        search.more()
        runCurrent()
        search.more()
        runCurrent()
        assertEquals(7, search.list.value.tracks.size)
        assertFalse(search.list.value.hasMore)
        search.more()
        runCurrent()
        assertEquals(3, library.asked.size)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `asking for more while a page is on its way does nothing`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val library = FakeLibrary(total = 9)
        val search = SongSearch(this, { query, page -> library.page(query, page).also { gate.await() } })
        runCurrent()
        search.more()
        search.more()
        gate.complete(Unit)
        runCurrent()
        assertEquals(1, library.asked.size)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `it waits until the rider stops typing`() = runTest {
        val library = FakeLibrary(total = 30)
        val search = search(library)
        runCurrent()
        library.asked.clear()
        search.type("s")
        advanceTimeBy(200)
        search.type("s1")
        advanceTimeBy(200)
        assertEquals(emptyList<Pair<String, UInt>>(), library.asked)
        // The words stay in the field while the search waits.
        assertEquals("s1", search.list.value.text)
        advanceTimeBy(150)
        runCurrent()
        assertEquals(listOf("s1" to 0u), library.asked)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `an empty search comes back without waiting`() = runTest {
        val library = FakeLibrary(total = 30)
        val search = search(library)
        runCurrent()
        search.type("s2")
        advanceTimeBy(400)
        runCurrent()
        library.asked.clear()
        search.type("")
        runCurrent()
        assertEquals(listOf("" to 0u), library.asked)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `a new search starts with an empty list`() = runTest {
        val library = FakeLibrary(total = 30)
        val search = search(library)
        runCurrent()
        search.more()
        runCurrent()
        search.type("s2")
        advanceTimeBy(350)
        runCurrent()
        assertEquals(listOf("s2", "s20", "s21"), search.list.value.tracks.map { it.id })
        coroutineContext.cancelChildren()
    }

    @Test
    fun `the late answer of an old search is thrown away`() = runTest {
        val slow = CompletableDeferred<Unit>()
        val library = FakeLibrary(total = 30)
        val search = SongSearch(this, { query, page ->
            val answer = library.page(query, page)
            if (query == "s1") slow.await()
            answer
        })
        runCurrent()
        search.type("s1")
        advanceTimeBy(350)
        runCurrent()
        search.type("s2")
        advanceTimeBy(350)
        runCurrent()
        slow.complete(Unit)
        advanceUntilIdle()
        assertTrue(search.list.value.tracks.all { it.id.startsWith("s2") })
        coroutineContext.cancelChildren()
    }

    @Test
    fun `songs that come twice are shown once`() = runTest {
        var round = 0
        val search = SongSearch(this, { _, page ->
            round++
            val tracks = if (round == 1) listOf(track("a"), track("b")) else listOf(track("b"), track("c"))
            AppResult.Done(LibraryPage(tracks, 4u, page, 2u))
        })
        runCurrent()
        search.more()
        runCurrent()
        assertEquals(listOf("a", "b", "c"), search.list.value.tracks.map { it.id })
        coroutineContext.cancelChildren()
    }

    @Test
    fun `an empty page ends the list whatever the total says`() = runTest {
        var round = 0
        val search = SongSearch(this, { _, page ->
            round++
            AppResult.Done(LibraryPage(if (round == 1) listOf(track("a")) else emptyList(), 5u, page, 1u))
        })
        runCurrent()
        search.more()
        runCurrent()
        assertFalse(search.list.value.hasMore)
        coroutineContext.cancelChildren()
    }

    @Test
    fun `a failed search is shown as failed and does not page on`() = runTest {
        val library = FakeLibrary(total = 7).apply { fail = true }
        val search = search(library)
        runCurrent()
        assertTrue(search.list.value.failed)
        assertFalse(search.list.value.hasMore)
        assertFalse(search.list.value.loading)
        coroutineContext.cancelChildren()
    }
}
