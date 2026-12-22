package dev.wifivc.app.ui.race

import androidx.compose.foundation.layout.only
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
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
    private val actions = RaceActions({ calls += it.name }, { calls += "cancel" }, { calls += "location" }, { calls += "length:$it" }, { calls += "start" }, { calls += "stop" })
    private val spot = Spot(0.0, 0.0, 4.0, null, 0.0)

    private fun show(ui: RaceUi) = rule.showApp(language = language) { RaceContent(ui, actions, {}) }

    @Test
    fun `the finish waits for the start`() {
        show(RaceUi(0))
        rule.assertShows(text(R.string.race_course_none))
        rule.onNodeWithText(text(R.string.race_at_finish)).assertIsNotEnabled()
        rule.press(text(R.string.race_at_start))
        assertEquals(listOf("Start"), calls)
    }

    @Test
    fun `after the start the host rides down`() {
        show(RaceUi(0, SlopeState(start = spot)))
        rule.assertShows(text(R.string.race_measure_next))
        rule.press(text(R.string.race_at_finish))
        assertEquals(listOf("Finish"), calls)
    }

    @Test
    fun `while it measures the host sees the seconds and can cancel`() {
        show(RaceUi(0, SlopeState(measuring = Measuring(SlopeEnd.Start, errorM = 5, secondsLeft = 7))))
        rule.assertShows(text(R.string.race_stand_seconds, 7))
        rule.assertShows(text(R.string.race_error, 5))
        rule.press(text(R.string.cancel))
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun `the length comes with its error, and a length by hand does not`() {
        val state = mutableStateOf(RaceUi(820, SlopeState(start = spot, length = SlopeLength(820, 9))))
        rule.showApp(language = language) { RaceContent(state.value, actions, {}) }
        rule.assertShows(text(R.string.race_metres, 820))
        rule.assertShows(text(R.string.race_error, 9))
        state.value = state.value.copy(courseM = 850)
        rule.waitForIdle()
        rule.assertMissing(text(R.string.race_error, 9))
    }

    @Test
    fun `without the location the length can be typed`() {
        show(RaceUi(820, SlopeState(problem = SlopeProblem.LocationOff)))
        rule.press(text(R.string.race_open_location))
        type("1,250")
        rule.assertShows("= " + text(R.string.race_metres, 1250))
        rule.press(text(R.string.race_use))
        rule.press(text(R.string.race_start))
        assertEquals(listOf("location", "length:1250", "start"), calls)
    }

    private fun type(length: String) = rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(length)

    @Test
    fun `a length can come in other units, and a wrong one cannot be saved`() {
        show(RaceUi(820))
        type("4500")
        rule.press("ft", exact = true)
        rule.assertShows("= " + text(R.string.race_metres, 1372))
        type("5")
        rule.assertShows(text(R.string.race_range))
        rule.onNodeWithContentDescription(text(R.string.race_use)).assertIsNotEnabled()
        rule.press(text(R.string.race_clear))
        assertEquals(listOf("length:0"), calls)
    }

    @Test
    fun `a race shows its best times until the host ends it`() {
        show(RaceUi(800, race = Race(800u, listOf(RaceResult("Joon", 80_150UL, 2u, 36u), RaceResult("Mina", 62_400UL, 1u, null)))))
        rule.assertShows("1. Joon")
        rule.assertShows("1:20.1  " + text(R.string.race_kmh, 36))
        rule.assertShows("1:02.4")
        rule.press(text(R.string.race_stop))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.race_stop))
        assertEquals(listOf("stop"), calls)
    }

    @Test
    fun `only the host starts a race`() {
        show(RaceUi(800, mayStart = false))
        rule.assertMissing(text(R.string.race_start))
    }
}
