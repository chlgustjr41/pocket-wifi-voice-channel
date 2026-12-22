package dev.wifivc.app.ui.settings

import androidx.compose.foundation.layout.only
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import dev.wifivc.app.ui.hasHostTab
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class MeContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val changes = mutableListOf<(AppSettings) -> AppSettings>()
    private val places = mutableListOf<Place>()
    private var left = 0
    private val start = AppSettings()

    private fun show(settings: AppSettings = start, joined: Boolean = false, hasHostTab: Boolean = false) = rule.showApp(language = language) {
        MeContent(SettingsUi(settings, voiceInstalled = true, joined, joined, hasHostTab), "1.2.3", { changes += it }, { places += it }, { left++ })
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
        rule.press(text(R.string.settings_name))
        rule.onNode(hasSetTextAction()).performTextReplacement("  Mina   Lee ")
        rule.press(text(R.string.settings_name_save))
        assertEquals("Mina Lee", applied().riderName)
    }

    @Test
    fun `a bad name cannot be saved`() {
        show(start.copy(riderName = "Joon!"))
        rule.press(text(R.string.settings_name))
        rule.assertShows(text(R.string.settings_name_chars))
    }

    @Test
    fun `the language and the theme are chosen with one touch`() {
        show()
        rule.press(text(R.string.settings_snow))
        rule.press(text(R.string.settings_language))
        rule.press(text(R.string.settings_korean))
        assertEquals(Language.Korean, applied().language)
        assertEquals(ThemeChoice.Snow, applied().theme)
    }

    @Test
    fun `numbers stay hidden until somebody opens the advanced part`() {
        show()
        rule.assertMissing(text(R.string.settings_weak))
        rule.assertMissing(text(R.string.settings_diagnostics))
        rule.press(text(R.string.settings_advanced))
        rule.assertShows(text(R.string.settings_weak))
        rule.press(text(R.string.settings_diagnostics))
        rule.press(text(R.string.settings_setup))
        assertEquals(listOf(Place.Diagnostics, Place.Setup), places)
    }

    @Test
    fun `a closed part opens and closes again`() {
        show()
        rule.press(text(R.string.settings_screen))
        rule.press(text(R.string.settings_keep_on))
        assertEquals(!start.keepScreenOn, applied().keepScreenOn)
        rule.press(text(R.string.settings_screen))
        rule.waitForIdle()
        rule.assertMissing(text(R.string.settings_keep_on))
    }

    @Test
    fun `the links go to the other screens`() {
        show(joined = true)
        for (word in listOf(R.string.sound_title, R.string.riders_title, R.string.host_become, R.string.settings_server)) rule.press(text(word))
        assertEquals(listOf(Place.Sound, Place.Riders, Place.Host, Place.Server), places)
    }

    @Test
    fun `leaving is only there after joining, and the host page only without its own tab`() {
        show(hasHostTab = true)
        rule.assertMissing(text(R.string.action_leave))
        rule.assertMissing(text(R.string.host_become))
    }

    @Test
    fun `one touch leaves the voice channel`() {
        show(joined = true)
        rule.press(text(R.string.action_leave), exact = true)
        assertEquals(1, left)
    }
}
