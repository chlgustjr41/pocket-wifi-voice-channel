package dev.wifivc.app.slope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResortStoreTest {
    private val files = listOf(RunMatcherTest.resort("northstar-ca"), RunMatcherTest.resort("appalachian-nc"))

    @Test
    fun `both examples are there from the start`() {
        val all = ResortChanges().over(files)
        assertEquals(listOf("Appalachian Ski Mtn", "Northstar"), all.all.map { it.name })
        assertNull(all.chosen)
        assertTrue(all.changed.isEmpty() && !all.hasRemoved)
        for (resort in all.all) assertEquals(resort.runs.size, resort.runs.map { it.id }.toSet().size)
    }

    @Test
    fun `a changed example hides the one from the app`() {
        val mine = files[0].with(Run("new", "My Run", metres = 500))
        val all = ResortChanges(chosen = mine.id, saved = listOf(mine)).over(files)
        assertEquals(2, all.all.size)
        assertEquals(files[0].runs.size + 1, all.chosen?.runs?.size)
        assertEquals(setOf(mine.id), all.changed)
        assertEquals(setOf("new"), all.ownRuns[mine.id])
    }

    @Test
    fun `a copy from before the pictures gets the picture of the app`() {
        val old = files[0].copy(picture = null)
        val all = ResortChanges(chosen = old.id, saved = listOf(old)).over(files)
        assertEquals(4, all.chosen?.picture?.size)
        val (south, west, north, east) = checkNotNull(all.chosen?.picture)
        for (point in all.chosen.runs.flatMap { it.points }) assertTrue(point.latitude in south..north && point.longitude in west..east)
    }

    @Test
    fun `a deleted example is gone until it comes back`() {
        val gone = ResortChanges(chosen = files[0].id, removed = setOf(files[0].id)).over(files)
        assertEquals(listOf(files[1].id), gone.all.map { it.id })
        assertNull(gone.chosen)
        assertTrue(gone.hasRemoved)
    }

    @Test
    fun `an own resort stands next to the examples`() {
        val own = Resort("home", "Home Hill", latitude = 1.0, longitude = 2.0)
        val all = ResortChanges(saved = listOf(own)).over(files)
        assertEquals(3, all.all.size)
        assertFalse("home" in all.changed)
    }

    @Test
    fun `ids are made from names and never twice`() {
        assertEquals("thin-slice", newId("Thin Slice", emptyList()))
        assertEquals("thin-slice-2", newId("Thin Slice", listOf("thin-slice")))
        assertEquals("초급-1", newId("초급 1", emptyList()))
        assertEquals("new", newId("!!", emptyList()))
    }
}
