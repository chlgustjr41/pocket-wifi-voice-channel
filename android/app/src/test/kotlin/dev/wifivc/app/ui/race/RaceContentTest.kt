package dev.wifivc.app.ui.race

import androidx.compose.foundation.layout.only
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.wifivc.app.race
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.settings.race
import dev.wifivc.app.settings.saved
import dev.wifivc.app.settings.with
import dev.wifivc.app.showApp
import dev.wifivc.app.slope.FinderState
import dev.wifivc.app.slope.Measuring
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.SlopeEnd
import dev.wifivc.app.slope.SlopeLength
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.SlopeQuestion
import dev.wifivc.app.slope.SlopeState
import dev.wifivc.app.slope.Spot
import dev.wifivc.app.ui.map.ChooserActions
import dev.wifivc.app.ui.map.ChooserContent
import dev.wifivc.app.ui.map.FinderActions
import dev.wifivc.app.ui.map.SlopeNewsContent
import dev.wifivc.app.ui.map.SlopeUi
import dev.wifivc.engine.model.RaceResult
import dev.wifivc.engine.model.RaceTry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class RaceContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var finder by mutableStateOf(FinderState())
    private val powder = Slope("Powder", 820)
    private val actions = RaceActions(
        measure = { calls += it.name },
        cancel = { calls += "cancel" },
        openLocation = { calls += "location" },
        save = { calls += "save:${it.name}:${it.metres}" },
        remove = { calls += "remove:${it.name}" },
        board = BoardActions(
            chooser = { done ->
                val use = { slope: Slope? ->
                    calls += "use:${slope?.name}"
                    done()
                }
                ChooserContent(SlopeUi(slopes = listOf(powder), mayRace = true), ChooserActions({}, use, {}, {}, {}))
            },
            news = { choose -> SlopeNewsContent(finder, FinderActions({ run, metres -> calls += "answer:${run.name}:$metres" }, { calls += "new:${it.name}" }, { calls += "dismiss" }), choose) },
            stop = { calls += "stop" },
            reset = { calls += "reset" },
            delete = { calls += "delete:$it" },
            save = { race, title -> calls += "keep:${race.id}:$title" },
        ),
    )
    private val spot = Spot(0.0, 0.0, 4.0, null, 0.0)

    private fun show(ui: RaceUi) = rule.showApp(language = language) { RaceContent(ui, actions, {}) }

    @Test
    fun `the finish waits for the start`() {
        show(RaceUi(emptyList()))
        rule.press(text(R.string.race_add))
        rule.onNodeWithText(text(R.string.race_at_finish)).assertIsNotEnabled()
        rule.press(text(R.string.race_at_start))
        assertEquals(listOf("Start"), calls)
    }

    @Test
    fun `after the start the host rides down`() {
        show(RaceUi(emptyList(), SlopeState(start = spot)))
        rule.assertShows(text(R.string.race_measure_next))
        rule.press(text(R.string.race_at_finish))
        assertEquals(listOf("Finish"), calls)
    }

    @Test
    fun `while it measures the host sees the seconds and can cancel`() {
        show(RaceUi(emptyList(), SlopeState(measuring = Measuring(SlopeEnd.Start, errorM = 5, secondsLeft = 7))))
        rule.assertShows(text(R.string.race_stand_seconds, 7))
        rule.assertShows(text(R.string.race_error, 5))
        rule.press(text(R.string.cancel))
        assertEquals(listOf("cancel"), calls)
    }

    private fun type(label: Int, typed: String) = rule.onNode(hasSetTextAction() and hasText(text(label))).performScrollTo().performTextReplacement(typed)

    @Test
    fun `a measured length comes with its error and only needs a name`() {
        show(RaceUi(emptyList(), SlopeState(start = spot, length = SlopeLength(820, 9))))
        rule.assertShows(text(R.string.race_error, 9))
        rule.onNodeWithText(text(R.string.race_save)).assertIsNotEnabled()
        type(R.string.race_name, " Powder ")
        rule.press(text(R.string.race_save))
        assertEquals(listOf("save:Powder:820"), calls)
    }

    @Test
    fun `without the location the length can be typed`() {
        show(RaceUi(emptyList(), SlopeState(problem = SlopeProblem.LocationOff)))
        rule.press(text(R.string.race_open_location))
        type(R.string.race_name, "Ridge")
        type(R.string.race_course, "4500")
        rule.press("ft", exact = true)
        rule.assertShows("= " + text(R.string.race_metres, 1372))
        rule.press(text(R.string.race_save))
        type(R.string.race_course, "5")
        rule.assertShows(text(R.string.race_range))
        rule.onNodeWithText(text(R.string.race_save)).assertIsNotEnabled()
        assertEquals(listOf("location", "save:Ridge:1372"), calls)
    }

    @Test
    fun `the host chooses a saved slope for the race`() {
        show(RaceUi(listOf(powder, Slope("Ridge", 1200))))
        rule.press(text(R.string.race_remove, "Ridge"))
        rule.press(text(R.string.race_start))
        rule.press("Powder  " + text(R.string.race_metres, 820))
        rule.press(text(R.string.race_start))
        rule.press(text(R.string.race_no_slope))
        assertEquals(listOf("remove:Ridge", "use:Powder", "use:null"), calls)
    }

    @Test
    fun `a slope with the same name gets the new length`() {
        assertEquals(listOf(Slope("Powder", 900)), listOf(powder).with(Slope("Powder", 900)))
        assertEquals(2, listOf(powder).with(Slope("Ridge", 900)).size)
    }

    @Test
    fun `a race shows its best times until the host ends it`() {
        show(RaceUi(emptyList(), race = race("Powder", 800u, listOf(RaceResult("Joon", 80_150UL, 2u, 36u), RaceResult("Mina", 62_400UL, 1u, null)))))
        rule.assertShows("Powder · " + text(R.string.race_metres, 800))
        rule.assertShows("1. Joon")
        rule.assertShows("1:20.1  " + text(R.string.race_about_kmh, 36))
        rule.assertShows("1:02.4")
        rule.press(text(R.string.race_end))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.race_stop))
        assertEquals(listOf("stop"), calls)
    }

    private val run = race(
        ranking = listOf(RaceResult("Mina", 62_400UL, 2u, 46u)),
        tries = listOf(RaceTry("Mina", 70_000UL, null, 1_000UL), RaceTry("Mina", 62_400UL, 46u, 2_000UL)),
    )
    private val earlier = run.copy(id = 500UL, slope = "Ridge", ranking = listOf(RaceResult("Ari", 59_000UL, 1u, null)))

    @Test
    fun `every run is in the list`() {
        show(RaceUi(emptyList(), race = run, mayStart = false))
        rule.assertMissing("1:10.0")
        rule.press(text(R.string.race_page_runs))
        rule.assertShows("1:10.0")
        rule.assertShows("1:02.4")
        rule.assertMissing(text(R.string.race_reset))
        rule.assertMissing(text(R.string.race_end))
    }

    @Test
    fun `the host resets the ranking after a question`() {
        show(RaceUi(emptyList(), race = run))
        rule.press(text(R.string.race_reset))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.race_reset))
        assertEquals(listOf("reset"), calls)
    }

    @Test
    fun `a leaderboard is saved with a title`() {
        show(RaceUi(emptyList(), race = run, mayStart = false))
        rule.press(text(R.string.race_keep))
        type(R.string.race_board_title, " Finals ")
        rule.press(text(R.string.race_keep))
        assertEquals(listOf("keep:1000:Finals"), calls)
    }

    @Test
    fun `the host deletes an earlier leaderboard after a question`() {
        show(RaceUi(emptyList(), race = run, races = listOf(earlier)))
        rule.press(text(R.string.race_page_earlier))
        rule.press("Ridge")
        rule.assertShows("1. Ari")
        rule.press(text(R.string.race_delete), exact = true)
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.race_delete), exact = true)
        assertEquals(listOf("delete:500"), calls)
    }

    @Test
    fun `riders see the earlier leaderboards also after the race`() {
        show(RaceUi(emptyList(), races = listOf(earlier), mayStart = false))
        rule.press("Ridge")
        rule.assertShows("0:59.0")
        rule.assertMissing(text(R.string.race_delete))
    }

    @Test
    fun `a saved leaderboard opens and can be deleted`() {
        val saved = run.saved("Finals")
        assertEquals(run, saved.race())
        assertEquals(listOf(5L, 1000L), listOf(saved.copy(title = "Old"), saved.copy(id = 5)).with(saved).map { it.id }.reversed())
        rule.showApp(language = language) { SavedBoardsContent(listOf(saved), { calls += "delete:$it" }, {}) }
        rule.press("Finals")
        rule.assertShows("1. Mina")
        rule.press(text(R.string.race_delete), exact = true)
        rule.press(text(R.string.race_delete), exact = true)
        assertEquals(listOf("delete:1000"), calls)
    }

    @Test
    fun `the host changes the slope of the race that is on`() {
        show(RaceUi(emptyList(), race = race("Powder", 800u)))
        rule.press("Powder · " + text(R.string.race_metres, 800))
        rule.press("Powder  " + text(R.string.race_metres, 820))
        rule.assertShows(text(R.string.race_end))
        assertEquals(listOf("use:Powder"), calls)
    }

    @Test
    fun `riders see the slope but cannot change it, and get no questions`() {
        finder = FinderState(on = true, question = SlopeQuestion.Which(emptyList()))
        show(RaceUi(emptyList(), race = race("Powder", 800u), mayStart = false))
        rule.assertShows("Powder · " + text(R.string.race_metres, 800))
        rule.assertMissing(text(R.string.slope_type))
        rule.assertMissing(text(R.string.slope_ask_which))
    }

    @Test
    fun `the host answers the questions of the GPS`() {
        val run = Run("drifter", "Drifter", metres = 900)
        finder = FinderState(on = true)
        show(RaceUi(emptyList(), race = race(null, null)))
        rule.assertShows(text(R.string.slope_finding))
        finder = FinderState(on = true, question = SlopeQuestion.Which(listOf(run)))
        rule.press("Drifter  " + text(R.string.race_metres, 900))
        finder = FinderState(on = true, question = SlopeQuestion.Length(run, 500))
        rule.press(text(R.string.slope_length_rode, 500))
        finder = FinderState(on = true, question = SlopeQuestion.OtherRun(run))
        rule.press(text(R.string.slope_keep))
        rule.press(text(R.string.slope_new_ranking))
        assertEquals(listOf("answer:Drifter:900", "answer:Drifter:500", "dismiss", "new:Drifter"), calls)
    }

    @Test
    fun `only the host starts a race`() {
        show(RaceUi(listOf(powder), mayStart = false))
        rule.assertMissing(text(R.string.race_start))
    }
}
