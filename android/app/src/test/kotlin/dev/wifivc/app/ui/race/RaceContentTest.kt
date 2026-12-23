package dev.wifivc.app.ui.race

import androidx.compose.foundation.layout.only
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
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
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.showApp
import dev.wifivc.app.slope.Measuring
import dev.wifivc.app.slope.SlopeEnd
import dev.wifivc.app.slope.SlopeLength
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.SlopeState
import dev.wifivc.app.slope.Spot
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.RaceResult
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
    private val actions = RaceActions(
        measure = { calls += it.name },
        cancel = { calls += "cancel" },
        openLocation = { calls += "location" },
        save = { calls += "save:${it.name}:${it.metres}" },
        remove = { calls += "remove:${it.name}" },
        start = { calls += "start:${it?.name}" },
        stop = { calls += "stop" },
    )
    private val powder = Slope("Powder", 820)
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
        assertEquals(listOf("remove:Ridge", "start:Powder", "start:null"), calls)
    }

    @Test
    fun `a slope with the same name gets the new length`() {
        assertEquals(listOf(Slope("Powder", 900)), listOf(powder).with(Slope("Powder", 900)))
        assertEquals(2, listOf(powder).with(Slope("Ridge", 900)).size)
    }

    @Test
    fun `a race shows its best times until the host ends it`() {
        show(RaceUi(emptyList(), race = Race("Powder", 800u, listOf(RaceResult("Joon", 80_150UL, 2u, 36u), RaceResult("Mina", 62_400UL, 1u, null)))))
        rule.assertShows("Powder · " + text(R.string.race_metres, 800))
        rule.assertShows("1. Joon")
        rule.assertShows("1:20.1  " + text(R.string.race_about_kmh, 36))
        rule.assertShows("1:02.4")
        rule.press(text(R.string.race_stop))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.race_stop))
        assertEquals(listOf("stop"), calls)
    }

    @Test
    fun `only the host starts a race`() {
        show(RaceUi(listOf(powder), mayStart = false))
        rule.assertMissing(text(R.string.race_start))
    }
}
