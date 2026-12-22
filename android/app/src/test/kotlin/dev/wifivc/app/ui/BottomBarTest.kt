package dev.wifivc.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class BottomBarTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val navigator = Navigator(mutableStateOf(listOf(Place.Ride)))

    @Test
    fun `every main place is one touch away`() {
        rule.showApp(language = language) { BottomBar(navigator.tab, isHost = true, unread = 3, navigator::switchTo) }
        val tabs = mapOf(R.string.chat_title to Place.Chat, R.string.music_title to Place.Music, R.string.tab_me to Place.Menu, R.string.tab_host to Place.Host, R.string.tab_ride to Place.Ride)
        for ((word, place) in tabs) {
            rule.press(text(word), exact = true)
            assertEquals(place, navigator.place)
        }
        rule.onNode(hasContentDescription(text(R.string.unread, 3), substring = true)).assertExists()
    }

    @Test
    fun `riders have no host tab`() {
        rule.showApp(language = language) { BottomBar(Place.Ride, isHost = false, unread = 0, {}) }
        rule.assertMissing(text(R.string.tab_host))
    }

    @Test
    fun `the tab stays while a page is open and back leads home`() {
        navigator.switchTo(Place.Host)
        navigator.go(Place.Router)
        assertEquals(Place.Host, navigator.tab)
        navigator.switchTo(Place.Host)
        assertEquals(Place.Host, navigator.place)
        navigator.back()
        assertEquals(Place.Ride, navigator.place)
        assertFalse(navigator.canGoBack)
    }

    @Test
    fun `a rider from the home screen opens first, the list does not remember them`() {
        navigator.openRider("m:7")
        assertEquals("m:7", navigator.rider)
        navigator.back()
        navigator.go(Place.Riders)
        assertNull(navigator.rider)
    }
}
