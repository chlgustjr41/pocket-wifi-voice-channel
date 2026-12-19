package dev.wifivc.app.ui.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.ThemeChoice
import dev.wifivc.app.showApp
import dev.wifivc.app.ui.Place
import dev.wifivc.engine.TalkMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class SettingsContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val changes = mutableListOf<(AppSettings) -> AppSettings>()
    private val places = mutableListOf<Place>()
    private var allowed = 0
    private val start = AppSettings()

    private fun show(settings: AppSettings = start, level: Float? = null, micAllowed: Boolean = true) = rule.showApp(language = language) {
        SettingsContent(SettingsUi(settings, voiceInstalled = true), level, micAllowed, "1.2.3", { changes += it }, { allowed++ }, { places += it }, {})
    }

    private fun applied() = changes.fold(start) { settings, change -> change(settings) }

    @Test
    fun `the version is shown`() {
        show()
        rule.assertShows("1.2.3")
    }

    @Test
    fun `the name is saved without extra spaces`() {
        show(start.copy(riderName = "Joon"))
        rule.onNodeWithText(text(R.string.settings_name)).performTextReplacement("  Mina   Lee ")
        rule.press(text(R.string.settings_name_save))
        assertEquals("Mina Lee", applied().riderName)
    }

    @Test
    fun `a bad name cannot be saved`() {
        show(start.copy(riderName = "Joon!"))
        rule.assertShows(text(R.string.settings_name_chars))
    }

    @Test
    fun `the language and the theme are chosen with one touch`() {
        show()
        rule.press(text(R.string.settings_korean))
        rule.press(text(R.string.settings_snow))
        assertEquals(Language.Korean, applied().language)
        assertEquals(ThemeChoice.Snow, applied().theme)
    }

    @Test
    fun `the three ways to talk can be chosen`() {
        show()
        rule.press(text(R.string.zone_tap))
        assertEquals(TalkMode.TAP, applied().talk.mode)
    }

    @Test
    fun `the level meter shows only for voice mode with the microphone`() {
        show(start.copy(talk = start.talk.copy(mode = TalkMode.VOICE)), level = -30f)
        rule.assertShows(text(R.string.settings_threshold))
        rule.assertShows(text(R.string.settings_level_open, -30))
    }

    @Test
    fun `voice mode without the microphone asks for it`() {
        show(start.copy(talk = start.talk.copy(mode = TalkMode.VOICE)), micAllowed = false)
        rule.assertShows(text(R.string.settings_meter_needs_mic))
        rule.press(text(R.string.zone_allow_mic))
        assertEquals(1, allowed)
    }

    @Test
    fun `the wind preset sets the threshold`() {
        show(start.copy(talk = start.talk.copy(mode = TalkMode.VOICE)), level = -50f)
        rule.press(text(R.string.settings_preset_wind), exact = true)
        assertTrue(applied().talk.isWindPreset)
    }

    @Test
    fun `switches change the screen choices`() {
        show()
        rule.press(text(R.string.settings_keep_on))
        assertEquals(!start.keepScreenOn, applied().keepScreenOn)
    }

    @Test
    fun `the links go to the other screens`() {
        show()
        rule.press(text(R.string.settings_server))
        rule.press(text(R.string.settings_diagnostics))
        rule.press(text(R.string.settings_setup))
        assertEquals(listOf(Place.Server, Place.Diagnostics, Place.Setup), places)
    }

    @Test
    fun `no level meter without voice mode`() {
        show()
        rule.assertMissing(text(R.string.settings_threshold))
    }
}
