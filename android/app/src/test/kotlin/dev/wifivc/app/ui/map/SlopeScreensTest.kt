package dev.wifivc.app.ui.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.race
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.showApp
import dev.wifivc.app.slope.Fix
import dev.wifivc.app.slope.Level
import dev.wifivc.app.slope.Point
import dev.wifivc.app.slope.Resorts
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.RunMatcherTest
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.tap
import dev.wifivc.app.ui.components.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class SlopeScreensTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private val northstar = RunMatcherTest.resort("northstar-ca")
    private val appalachian = RunMatcherTest.resort("appalachian-nc")
    private val both = Resorts(listOf(appalachian, northstar), northstar)
    private val first = northstar.runs.first { it.points.size > 2 }

    /** At the top of [run]. */
    private fun at(run: Run) = Here(on = true, Fix(run.points[0].latitude, run.points[0].longitude, 6.0))

    private val map = MapActions(
        choose = { calls += "choose:$it" },
        locate = { calls += "locate" },
        stopLocating = { calls += "stop" },
        openLocation = { calls += "location" },
        race = { calls += "race:${it.name}:${it.metres}" },
        edit = { resort, run -> calls += "edit:$resort:$run" },
        showPicture = { calls += "picture:$it" },
    )
    private val chooser = ChooserActions({ calls += "recognize" }, { calls += "use:${it?.name}:${it?.metres}" }, { calls += "locate" }, { calls += "location" }, { calls += "map" })
    private var page by mutableStateOf(EditorPage())
    private val editor = EditorActions(
        go = { page = it },
        back = { page = if (page.run != null) page.copy(run = null) else EditorPage() },
        saveResort = { id, name, region, place -> calls += "resort:$id:$name:$region:${place.text()}" },
        removeResort = { calls += "remove:$it" },
        restore = { calls += "restore:$it" },
        restoreRemoved = { calls += "bring back" },
        saveRun = { resort, run -> calls += "run:$resort:${run.id}:${run.name}:${run.metres}:${run.dropM}:${run.checked}:${run.line.size}" },
        removeRun = { resort, run -> calls += "removeRun:$resort:$run" },
        removeSlope = { calls += "removeSlope:${it.name}" },
        locate = { calls += "locate" },
        openLocation = { calls += "location" },
    )

    private fun type(label: Int, typed: String) = rule.onNode(hasSetTextAction() and hasText(text(label))).performScrollTo().performTextReplacement(typed)

    private fun showChooser(ui: SlopeUi) = rule.showApp(language = language) { Screen("", onBack = null) { ChooserContent(ui, chooser) } }

    /** In the list, and not in the field for the search. */
    private fun pressRun(run: Run) = rule.onNode(hasText(run.name) and hasClickAction() and !hasSetTextAction()).tap().let { rule.waitForIdle() }

    @Test
    fun `first the rider chooses the resort`() {
        rule.showApp(language = language) { MapContent(SlopeUi(both.copy(chosen = null)), map) }
        rule.press("Northstar")
        rule.press(text(R.string.map_edit_resorts))
        assertEquals(listOf("choose:northstar-ca", "edit:null:null"), calls)
    }

    @Test
    fun `the host finds a run and races on it`() {
        rule.showApp(language = language) { MapContent(SlopeUi(both, mayRace = true), map) }
        rule.onNode(hasSetTextAction()).performTextReplacement(first.name)
        pressRun(first)
        rule.assertShows(text(R.string.race_metres, first.metres))
        rule.press(text(R.string.map_race_here))
        rule.press(text(R.string.map_edit), exact = true)
        assertEquals(listOf("race:${first.name}:${first.metres}", "edit:northstar-ca:${first.id}"), calls)
    }

    @Test
    fun `riders look at the runs but start no race`() {
        rule.showApp(language = language) { MapContent(SlopeUi(both), map) }
        rule.onNode(hasSetTextAction()).performTextReplacement(first.name)
        pressRun(first)
        rule.assertMissing(text(R.string.map_race_here))
    }

    @Test
    fun `the nearest run is the first of the list`() {
        val ui = SlopeUi(both, at(first))
        assertEquals(0, ui.runs("").first().near?.away)
        assertEquals(northstar.runs.size, ui.runs("").size)
        assertNull(ui.otherResort)
        rule.showApp(language = language) { MapContent(ui, map) }
        rule.assertShows(text(R.string.map_here))
    }

    @Test
    fun `at another resort the map offers it`() {
        rule.showApp(language = language) { MapContent(SlopeUi(both, at(appalachian.runs.first { it.points.isNotEmpty() })), map) }
        rule.press(text(R.string.map_you_are_at, appalachian.name))
        assertEquals(listOf("choose:appalachian-nc"), calls)
    }

    @Test
    fun `without a permission the map still works`() {
        rule.showApp(language = language) { MapContent(SlopeUi(both, Here(problem = SlopeProblem.NoPermission)), map) }
        rule.assertShows(text(R.string.map_no_permission))
        rule.assertShows(northstar.runs.minBy { it.name.lowercase() }.name)
    }

    @Test
    fun `the host lets the GPS find the run, or takes one nearby`() {
        showChooser(SlopeUi(both, at(first), mayRace = true))
        rule.press(text(R.string.slope_recognize))
        rule.press(first.name + "  " + text(R.string.race_metres, first.metres))
        rule.press(text(R.string.slope_from_map))
        assertEquals(listOf("recognize", "use:${first.name}:${first.metres}", "map"), calls)
    }

    @Test
    fun `the host types a slope that is on no map`() {
        showChooser(SlopeUi(both, slopes = listOf(Slope("Powder", 800)), race = race(), mayRace = true))
        rule.assertMissing(text(R.string.race_no_slope))
        rule.press(text(R.string.slope_type))
        rule.onNodeWithText(text(R.string.slope_use)).assertIsNotEnabled()
        type(R.string.race_name, " Secret ")
        type(R.string.race_course, "640")
        rule.press(text(R.string.slope_use))
        assertEquals(listOf("use:Secret:640"), calls)
    }

    @Test
    fun `without a resort the chooser leads to the map`() {
        showChooser(SlopeUi(both.copy(chosen = null)))
        rule.assertMissing(text(R.string.slope_recognize))
        rule.press(text(R.string.slope_choose_resort))
        assertEquals(listOf("map"), calls)
    }

    @Test
    fun `a resort is added by hand`() {
        rule.showApp(language = language) { EditorContent(SlopeUi(both), page, editor) }
        rule.press(text(R.string.resorts_add))
        type(R.string.resorts_name, "Home Hill")
        type(R.string.resorts_place, "91, 5")
        rule.assertShows(text(R.string.resorts_place_wrong))
        type(R.string.resorts_place, "35.17, -81.65")
        rule.press(text(R.string.resorts_save))
        assertEquals(listOf("resort:null:Home Hill::35.17000, -81.65000"), calls)
    }

    @Test
    fun `an example can be changed, undone and deleted`() {
        rule.showApp(language = language) { EditorContent(SlopeUi(both.copy(changed = setOf(appalachian.id))), page, editor) }
        rule.press(appalachian.name)
        type(R.string.resorts_region, "NC")
        rule.press(text(R.string.resorts_save))
        repeat(2) { rule.press(text(R.string.resorts_restore), exact = true) }
        repeat(2) { rule.press(text(R.string.resorts_delete), exact = true) }
        val place = appalachian.center.text()
        assertEquals(listOf("resort:appalachian-nc:${appalachian.name}:NC:$place", "restore:appalachian-nc", "remove:appalachian-nc"), calls)
    }

    @Test
    fun `a typed length counts as checked and the line stays`() {
        page = EditorPage(northstar.id, first.id)
        rule.showApp(language = language) { EditorContent(SlopeUi(both), page, editor) }
        rule.assertShows(text(R.string.resorts_has_line))
        type(R.string.race_course, "777")
        rule.press(text(R.string.race_save))
        assertEquals(listOf("run:northstar-ca:${first.id}:${first.name}:777:${first.dropM}:true:${first.line.size}"), calls)
    }

    @Test
    fun `a new run gets its two ends from the GPS`() {
        page = EditorPage(northstar.id, "")
        var here by mutableStateOf(at(first))
        rule.showApp(language = language) { EditorContent(SlopeUi(both, here), page, editor) }
        type(R.string.race_name, "Trees")
        rule.press(text(R.string.resorts_top))
        val end = first.points.last()
        here = Here(on = true, Fix(end.latitude, end.longitude, 6.0))
        rule.press(text(R.string.resorts_bottom))
        rule.press(text(R.string.race_save))
        val saved = calls.single().split(":")
        assertEquals(listOf("run", "northstar-ca", "", "Trees"), saved.take(4))
        assertEquals("2", saved.last())
    }

    @Test
    fun `own runs and saved slopes are deleted from the list, after a question`() {
        val mine = northstar.with(Run("trees", "Trees", metres = 640))
        val resorts = Resorts(listOf(appalachian, mine), mine, ownRuns = mapOf(mine.id to setOf("trees")))
        rule.showApp(language = language) { EditorContent(SlopeUi(resorts, slopes = listOf(Slope("Powder", 800))), page, editor) }
        val can = { name: String -> rule.onNodeWithContentDescription(text(R.string.race_remove, name)).performScrollTo().tap().let { rule.waitForIdle() } }
        can("Powder")
        rule.press(text(R.string.cancel))
        assertEquals(emptyList<String>(), calls)
        can("Powder")
        rule.press(text(R.string.race_delete), exact = true)
        rule.press("Northstar")
        can("Trees")
        rule.press(text(R.string.race_delete), exact = true)
        assertEquals(listOf("removeSlope:Powder", "removeRun:northstar-ca:trees"), calls)
        rule.onNodeWithContentDescription(text(R.string.race_remove, first.name)).assertDoesNotExist()
    }

    @Test
    fun `the picture behind the runs can be hidden`() {
        var ui by mutableStateOf(SlopeUi(both))
        rule.showApp(language = language) { MapContent(ui, map) }
        rule.onNodeWithContentDescription(text(R.string.map_hide_picture)).tap()
        rule.waitForIdle()
        ui = ui.copy(showPicture = false)
        rule.onNodeWithContentDescription(text(R.string.map_show_picture)).tap()
        rule.waitForIdle()
        assertEquals(listOf("picture:false", "picture:true"), calls)
        // An own resort has no picture.
        val own = northstar.copy(id = "home", picture = null)
        ui = SlopeUi(Resorts(listOf(own), own))
        rule.waitForIdle()
        rule.onNodeWithContentDescription(text(R.string.map_hide_picture)).assertDoesNotExist()
    }

    @Test
    fun `places are read the way map apps copy them`() {
        assertEquals(Point(39.26, -120.125), placeOf(" (39.26, -120.125) "))
        assertNull(placeOf("39.26"))
        assertNull(placeOf("39.26, x"))
        assertNull(placeOf("39.26, 190"))
    }

    @Test
    fun `the map stays under the finger`() {
        val view = MapView()
        view.resize(Size(1000f, 500f))
        view.show(Rect(-1000f, -500f, 1000f, 500f))
        assertEquals(Offset(500f, 250f), view.toScreen(0f, 0f))
        // North is up.
        assertEquals(25f, view.toScreen(0f, 500f).y, 0.1f)
        val before = view.toScreen(400f, 200f)
        view.move(before, Offset.Zero, 3f)
        val after = view.toScreen(400f, 200f)
        assertEquals(before.x, after.x, 0.1f)
        assertEquals(before.y, after.y, 0.1f)
        view.move(before, Offset(10f, -5f), 1f)
        assertEquals(before.x + 10, view.toScreen(400f, 200f).x, 0.1f)
        assertEquals(before.y - 5, view.toScreen(400f, 200f).y, 0.1f)
    }

    @Test
    fun `every difficulty has a name`() {
        assertEquals(Level.entries.size, listOf(R.string.level_easy, R.string.level_intermediate, R.string.level_advanced, R.string.level_expert, R.string.level_unknown).map { text(it) }.toSet().size)
    }
}
