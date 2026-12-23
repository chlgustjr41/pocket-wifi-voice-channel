package dev.wifivc.app.ui.host

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import dev.wifivc.engine.ScanResult
import dev.wifivc.engine.model.ChatKeep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        openPage = { calls += "open" },
        clearChat = { calls += "clearChat" },
    )

    private val musicActions = MusicSettingsActions(
        change = { changed = it(changed) },
        addFolder = { calls += "addFolder" },
        removeFolder = { calls += "removeFolder:$it" },
        scanAgain = { calls += "scan" },
        clearUploads = { calls += "clearUploads" },
    )

    private val status = HostStatus("http://192.168.8.2:8080", 120u, 2u, true, 96_000u, 0u, 3u, 12u)

    private fun ui(
        ready: Boolean = true,
        status: HostStatus? = null,
        folders: List<Folder> = emptyList(),
        scan: ScanState = ScanState.Idle,
        pin: String = "1234",
    ) = HostUi(ready, status, HostChoice(pin = pin), folders, scan)

    private fun showMusic(ui: HostUi) = rule.showApp(language = language) { MusicSettingsContent(ui, musicActions) }

    private fun show(ui: HostUi) = rule.showApp(language = language) { HostContent(ui, actions, { went = it }) }

    @Test
    fun `a phone that is ready can become the host`() {
        show(ui())
        rule.assertShows(text(R.string.host_what))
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
        rule.press(text(R.string.host_pin))
        rule.press(text(R.string.host_new_pin))
        assertEquals(listOf("newPin"), calls)
    }

    @Test
    fun `the host sees the numbers, the address and the PIN`() {
        show(ui(status = status))
        rule.assertShows("http://192.168.8.2:8080")
        rule.assertShows("1234")
        // The numbers are for looking for a problem, so they wait behind one touch.
        rule.assertMissing(text(R.string.host_limit_none))
        rule.press(text(R.string.host_advanced))
        rule.assertShows(text(R.string.host_limit_none))
        rule.assertShows(text(R.string.host_kbit, 96))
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
        showMusic(ui(folders = listOf(Folder("content://music", "My songs"))))
        rule.assertMissing("My songs")
        rule.press(text(R.string.host_folders))
        rule.assertShows("My songs")
        rule.press(text(R.string.host_add_folder))
        assertEquals(listOf("addFolder"), calls)
    }

    @Test
    fun `no folders say so`() {
        showMusic(ui())
        rule.press(text(R.string.host_folders))
        rule.assertShows(text(R.string.host_folders_none))
        rule.assertMissing(text(R.string.host_rescan))
    }

    @Test
    fun `the host sees the result of a scan and can search again`() {
        showMusic(ui(status = status, folders = listOf(Folder("content://music", "Music")), scan = ScanState.Done(ScanResult(42u, 2u))))
        rule.assertShows(text(R.string.host_scan_found, 42))
        rule.press(text(R.string.host_folders))
        rule.assertShows(text(R.string.host_scan_unreadable, 2))
        rule.press(text(R.string.host_rescan))
        assertEquals(listOf("scan"), calls)
    }

    @Test
    fun `the host can keep the music for themself`() {
        showMusic(ui(status = status))
        rule.press(text(R.string.host_riders_control))
        assertEquals(false, changed.ridersControl)
    }

    @Test
    fun `router, race and riders are one touch away`() {
        show(ui(status = status))
        for ((word, place) in mapOf(R.string.host_router to Place.Router, R.string.race_title to Place.Race, R.string.riders_title to Place.Riders)) {
            rule.press(text(word), exact = true)
            assertEquals(place, went)
        }
    }

    @Test
    fun `the host chooses how long the chat stays and can clear it`() {
        show(ui(status = status))
        rule.press(text(R.string.host_chat))
        rule.press(text(R.string.host_chat_day))
        assertEquals(ChatKeep.DAY, changed.chatKeep)
        rule.press(text(R.string.host_chat_session))
        assertEquals(ChatKeep.SESSION, changed.chatKeep)
        rule.press(text(R.string.host_chat_clear))
        assertEquals(emptyList<String>(), calls)
        // Only after the question.
        rule.press(text(R.string.host_chat_clear))
        assertEquals(listOf("clearChat"), calls)
    }

    @Test
    fun `nobody can clear the chat without being the host`() {
        show(ui())
        rule.press(text(R.string.host_chat))
        rule.assertMissing(text(R.string.host_chat_clear))
        rule.assertShows(text(R.string.host_chat_not_hosting))
    }

    @Test
    fun `a short address that leads nowhere is not shown`() {
        val told = ui(status = status).copy(hasRouter = true).let { it.copy(choice = it.choice.copy(shortAddress = true)) }
        val state = androidx.compose.runtime.mutableStateOf(told)
        rule.showApp(language = language) { HostContent(state.value, actions, {}) }
        rule.assertShows("http://slope.lan")
        rule.assertMissing(text(R.string.host_no_short))
        state.value = told.copy(choice = told.choice.copy(shortAddress = false))
        rule.waitForIdle()
        rule.assertShows(text(R.string.host_no_short))
        rule.assertShows(status.url)
    }

    @Test
    fun `the host can switch the PIN off`() {
        show(ui())
        rule.press(text(R.string.host_pin))
        rule.press(text(R.string.host_pin_ask))
        assertEquals(false, changed.pinOn)
    }

    @Test
    fun `without a PIN none is shown`() {
        show(ui(status = status).copy(choice = HostChoice(pin = "1234", pinOn = false)))
        rule.assertMissing("1234")
        rule.assertShows(text(R.string.host_pin_off))
    }

    @Test
    fun `the code grows and shrinks, and the PIN stays`() {
        show(ui(status = status))
        val code = { rule.onNodeWithContentDescription(text(R.string.host_qr)).fetchSemanticsNode().size.width }
        val small = code()
        rule.press(text(R.string.host_qr))
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        assertTrue("${code()} is not much more than $small", code() > small * 1.8)
        rule.assertShows("1234")
        rule.press(text(R.string.host_qr))
        rule.waitForIdle()
        assertEquals(small, code())
        rule.assertShows("1234")
    }
}
