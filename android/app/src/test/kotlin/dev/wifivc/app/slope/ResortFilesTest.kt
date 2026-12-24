package dev.wifivc.app.slope

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every resort that comes with the app, also the ones that are added later. */
class ResortFilesTest {
    private val folder = File("src/main/assets/resorts")
    private val resorts = folder.list().orEmpty().filter { it.endsWith(".json") }.map { RunMatcherTest.resort(it.removeSuffix(".json")) to it }

    @Test
    fun `the app can use every file`() {
        assertTrue(resorts.size >= 2)
        for ((resort, file) in resorts) {
            assertEquals(file, "${resort.id}.json")
            assertTrue(file, resort.name.isNotBlank() && resort.region.isNotBlank())
            assertTrue(file, resort.runs.isNotEmpty())
            assertEquals(file, resort.runs.size, resort.runs.map { it.id }.toSet().size)
        }
    }

    @Test
    fun `every run goes down and has a way, a length and a height`() {
        for ((resort, file) in resorts) for (run in resort.runs) {
            val name = "$file: ${run.name}"
            assertTrue(name, run.id.isNotBlank() && run.name.isNotBlank())
            assertTrue(name, run.metres > 0)
            assertTrue(name, run.points.size >= 2 && run.points.all { it.up != null })
            assertTrue(name, (run.dropM ?: -1) >= 0)
        }
    }

    @Test
    fun `the picture is there and lies under every run`() {
        for ((resort, file) in resorts) {
            assertTrue(file, File(folder, "${resort.id}.jpg").length() > 0)
            val (south, west, north, east) = resort.picture!!
            for (point in resort.runs.flatMap { it.points }) {
                assertTrue(file, point.latitude in south..north && point.longitude in west..east)
            }
        }
    }
}
