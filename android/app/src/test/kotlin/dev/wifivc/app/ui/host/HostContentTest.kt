package dev.wifivc.app.ui.host

import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.host.ScanState
import dev.wifivc.app.press
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.app.ui.Place
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.RaceResult
import dev.wifivc.engine.ScanResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class HostContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var went: Place? = null
    private var changed = HostChoice()

    private val actions = HostActions(
        start = { calls += "start" },
        stop = { calls += "stop" },
        newPin = { calls += "newPin" },
        setPin = { calls += "pin:$it" },
        change = { changed = it(changed) },
        addFolder = { calls += "addFolder" },
        removeFolder = { calls += "removeFolder:$it" },
        scanAgain = { calls += "scan" },
        clearUploads = { calls += "clearUploads" },
        openPage = { calls += "open" },
        startRace = { calls += "race" },
        stopRace = { calls += "endRace" },
        setVolume = { calls += "volume:$it" },
    )

    private val status = HostStatus("http://192.168.8.2:8080", 120u, 2u, true, 96_000u, 0u, 3u, 12u)

    private fun ui(
        ready: Boolean = true,
        status: HostStatus? = null,
        folders: List<Folder> = emptyList(),
        scan: ScanState = ScanState.Idle,
        pin: String = "1234",
    ) = HostUi(ready, status, HostChoice(pin = pin), folders, scan, canCapture = true)

    private fun show(ui: HostUi) = rule.showApp(language = language) { HostContent(ui, actions, { went = it }) }

    @Test
    fun `a phone that is ready can become the host`() {
        show(ui())
        rule.assertShows(text(R.string.host_what_1))
        rule.press(text(R.string.host_become))
        assertEquals(listOf("start"), calls)
    }

    @Test
    fun `a phone that is not ready says what is missing`() {
        show(ui(ready = false))
        rule.assertShows(text(R.string.host_not_ready))
        rule.assertMissing(text(R.string.host_become))
    }

    @Test
    fun `a new PIN can be asked for`() {
        show(ui())
        rule.press(text(R.string.host_new_pin))
        assertEquals(listOf("newPin"), calls)
    }

    @Test
    fun `the host sees the numbers, the address and the PIN`() {
        show(ui(status = status))
        rule.assertShows(text(R.string.host_on))
        rule.assertShows("http://192.168.8.2:8080")
        rule.assertShows("1234")
        rule.assertShows(text(R.string.host_limit_none))
        rule.assertShows(text(R.string.host_kbit, 96))
    }

    @Test
    fun `the host starts a race with a course length and sees the ranking`() {
        show(ui(status = status))
        rule.assertShows(text(R.string.race_course_none))
        rule.press(text(R.string.more))
        assertEquals(100, changed.courseM)
        rule.press(text(R.string.race_start))
        assertEquals(listOf("race"), calls)
    }

    @Test
    fun `a race shows its best times until the host ends it`() {
        val race = Race(800u, listOf(RaceResult("Joon", 80_150UL, 2u, 36u), RaceResult("Mina", 62_400UL, 1u, null)))
        show(ui(status = status).copy(race = race, volume = 60))
        rule.assertShows("1. Joon")
        rule.assertShows("1:20.1  " + text(R.string.race_kmh, 36))
        rule.assertShows("1:02.4")
        rule.press(text(R.string.less))
        rule.press(text(R.string.race_stop))
        assertEquals(listOf("volume:50", "endRace"), calls)
    }

    @Test
    fun `the channel page opens from the button`() {
        show(ui(status = status))
        rule.press(text(R.string.host_open_page))
        assertEquals(listOf("open"), calls)
    }

    @Test
    fun `stopping asks first`() {
        show(ui(status = status))
        rule.press(text(R.string.host_stop))
        rule.assertShows(text(R.string.host_stop_ask))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.host_stop))
        assertEquals(listOf("stop"), calls)
    }

    @Test
    fun `folders are listed and can be added`() {
        show(ui(folders = listOf(Folder("content://music", "Music"))))
        rule.assertShows("Music")
        rule.press(text(R.string.host_add_folder))
        assertEquals(listOf("addFolder"), calls)
    }

    @Test
    fun `a phone that is not the host has no search button`() {
        show(ui(folders = listOf(Folder("content://music", "Music"))))
        rule.assertMissing(text(R.string.host_rescan))
    }

    @Test
    fun `no folders say so`() {
        show(ui())
        rule.assertShows(text(R.string.host_folders_none))
    }

    @Test
    fun `the host sees the result of a scan and can search again`() {
        show(ui(status = status, folders = listOf(Folder("content://music", "Music")), scan = ScanState.Done(ScanResult(42u, 2u))))
        rule.assertShows(text(R.string.host_scan_found, 42))
        rule.assertShows(text(R.string.host_scan_unreadable, 2))
        rule.press(text(R.string.host_rescan))
        assertEquals(listOf("scan"), calls)
    }

    @Test
    fun `a playlist of another app needs no folder`() {
        show(ui(status = status))
        rule.press(text(R.string.host_open_music))
        assertEquals(Place.Music, went)
    }

    @Test
    fun `the host can keep the music for themself`() {
        show(ui(status = status))
        rule.press(text(R.string.host_riders_control))
        assertEquals(false, changed.ridersControl)
    }

    @Test
    fun `the router screen is one touch away`() {
        show(ui())
        rule.press(text(R.string.host_router))
        assertEquals(Place.Router, went)
    }
}
