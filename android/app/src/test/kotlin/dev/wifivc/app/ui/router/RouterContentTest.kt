package dev.wifivc.app.ui.router

import android.os.SystemClock
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.core.Problem
import dev.wifivc.app.press
import dev.wifivc.app.router.RouterLink
import dev.wifivc.app.router.WifiChange
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.engine.router.Field
import dev.wifivc.engine.router.PromptMode
import dev.wifivc.engine.router.PromptSettings
import dev.wifivc.engine.router.RouterStatus
import dev.wifivc.engine.router.VoiceSettings
import dev.wifivc.engine.router.WifiSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class RouterContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()

    private val actions = RouterActions(
        signIn = { address, password -> calls += "signIn:$address:$password" },
        signOut = { calls += "signOut" },
        trust = { calls += "trust:$it" },
        forgetChange = { calls += "forgetChange" },
        reboot = { calls += "reboot" },
        watchDevices = { calls += "watchDevices" },
        loadWifi = { calls += "loadWifi" },
        changeWifi = { calls += "changeWifi:${it.channel}" },
        loadVoice = { calls += "loadVoice" },
        changeVoice = { calls += "changeVoice:${it.channels}" },
        restartVoice = { calls += "restartVoice" },
        loadPrompt = { calls += "loadPrompt" },
        changePrompt = { calls += "changePrompt:${it.mode}" },
        makeBackup = { calls += "makeBackup" },
        restore = { calls += "restore" },
        setUp = { calls += "setUp:${it.password}" },
        openWebPage = { calls += "openWebPage" },
        closeWebPage = { calls += "closeWebPage" },
    )

    private val wifi = WifiSettings("Test Wifi", "test-password", false, 1u, null, false)
    private val voice = VoiceSettings("test-voice", "test-admin", 12u, 128_000u, listOf("Slope", "Lift"))

    private fun status(hasFiles: Boolean = true, hasVoice: Boolean = true, hasPrompt: Boolean = true, uplink: String? = null) = RouterStatus(
        hasFiles = hasFiles,
        model = "Test router",
        firmware = "22.03",
        uptimeS = 3_720uL,
        load = 0.25f,
        memoryFreeKb = 40_960uL,
        memoryTotalKb = 122_880uL,
        storageFreeKb = 3_072uL,
        uplink = uplink,
        hasVoice = hasVoice,
        voiceRuns = true,
        hasPrompt = hasPrompt,
        promptActive = true,
        hubUrl = "http://192.168.8.2:8080",
        wifiUndoS = 0u,
    )

    private fun show(link: RouterLink = RouterLink.Open(status()), change: WifiChange? = null, pages: RouterPages = RouterPages(address = "192.168.8.1")) =
        rule.showApp(language = language) { RouterContent(RouterUi(link, change, pages), actions, {}) }

    @Test
    fun `signing in needs a password`() {
        show(RouterLink.SignedOut())
        rule.onAllNodes(hasText(text(R.string.router_sign_in)) and hasClickAction()).assertCountEquals(0)
        rule.onNode(hasSetTextAction() and hasText(text(R.string.router_admin_password), substring = true)).performScrollTo().performTextInput("secret")
        rule.press(text(R.string.router_sign_in))
        assertEquals(listOf("signIn:192.168.8.1:secret"), calls)
    }

    @Test
    fun `a wrong password can be typed again`() {
        show(RouterLink.SignedOut(Problem.RouterPassword))
        rule.assertShows(text(R.string.problem_router_password))
        rule.assertShows(text(R.string.router_sign_in_why))
    }

    @Test
    fun `another key is trusted only on purpose`() {
        show(RouterLink.Failed(Problem.RouterKey("SHA256:abc")))
        rule.assertShows("SHA256:abc")
        rule.assertShows(text(R.string.router_key_hint))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.router_key_trust))
        assertEquals(listOf("trust:SHA256:abc"), calls)
    }

    @Test
    fun `a new router offers only the setup`() {
        show(RouterLink.Open(status(hasFiles = false, hasVoice = false, hasPrompt = false)), pages = RouterPages(voice = voice))
        rule.assertShows(text(R.string.router_not_set_up))
        rule.assertMissing(text(R.string.router_wifi))
        rule.press(text(R.string.router_setup))
        rule.press(text(R.string.router_setup_start))
        assertEquals(listOf("loadVoice", "setUp:test-voice"), calls)
    }

    @Test
    fun `the setup says where it stopped and why`() {
        val stopped = SetupUi(done = setOf(SetupStage.Backup, SetupStage.Files), failed = SetupStage.Packages, problem = Problem.NoRouter)
        show(RouterLink.Open(status(hasVoice = false, hasPrompt = false)), pages = RouterPages(voice = voice, setup = stopped))
        rule.press(text(R.string.router_setup))
        rule.assertShows(text(R.string.router_stage_failed))
        rule.assertShows(text(R.string.problem_no_router))
        rule.assertShows(text(R.string.router_setup_cable))
        rule.assertShows(text(R.string.router_setup_start))
    }

    @Test
    fun `the Wi-Fi changes only after the question`() {
        show(pages = RouterPages(wifi = wifi))
        rule.press(text(R.string.router_wifi))
        rule.press("11", exact = true)
        rule.press(text(R.string.router_wifi_change))
        rule.assertShows(text(R.string.router_wifi_ask))
        assertEquals(listOf("loadWifi"), calls)
        rule.press(text(R.string.router_wifi_change))
        assertEquals(listOf("loadWifi", "changeWifi:11"), calls)
    }

    @Test
    fun `a new Wi-Fi name tells how to come back`() {
        show(change = WifiChange.Waiting(SystemClock.elapsedRealtime() + 60_000, wifi, isNewNetwork = true))
        rule.assertShows(text(R.string.router_wifi_waiting))
        rule.assertShows(text(R.string.router_wifi_join, "Test Wifi"))
        rule.assertShows(text(R.string.router_wifi_save_here))
    }

    @Test
    fun `a change that did not work is explained until it is closed`() {
        show(change = WifiChange.Undone)
        rule.assertShows(text(R.string.router_wifi_undone))
        rule.press(text(R.string.close))
        assertEquals(listOf("forgetChange"), calls)
    }

    @Test
    fun `devices show their rider and their signal`() {
        val devices = listOf(Device("Mina", "192.168.8.20", -61, rider = "Mina"), Device("printer", "192.168.8.21", null, rider = null))
        show(pages = RouterPages(devices = devices))
        rule.press(text(R.string.router_devices))
        rule.assertShows("Mina")
        rule.assertShows(text(R.string.riders_dbm, -61))
        rule.assertShows("printer")
        rule.assertShows(text(R.string.router_unknown))
    }

    @Test
    fun `the join prompt has three modes`() {
        show(pages = RouterPages(prompt = PromptSettings(PromptMode.ONCE, "")))
        rule.press(text(R.string.router_prompt))
        rule.press(text(R.string.router_prompt_every))
        rule.press(text(R.string.server_save))
        assertEquals(listOf("loadPrompt", "changePrompt:EVERY_JOIN"), calls)
    }

    @Test
    fun `the host can rename a channel`() {
        show(pages = RouterPages(voice = voice))
        rule.press(text(R.string.router_voice))
        rule.onNode(hasSetTextAction() and hasText("Lift")).performScrollTo().performTextReplacement("Lodge")
        rule.press(text(R.string.server_save))
        assertEquals(listOf("loadVoice", "changeVoice:[Slope, Lodge]"), calls)
    }

    @Test
    fun `the host can add and remove channels`() {
        show(pages = RouterPages(voice = voice))
        rule.press(text(R.string.router_voice))
        repeat(2) { rule.press(text(R.string.router_channel_add)) }
        rule.press(text(R.string.router_channel_remove, "Slope"))
        rule.press(text(R.string.server_save))
        val (third, fourth) = listOf(3, 4).map { text(R.string.router_channel_name, it) }
        assertEquals("changeVoice:[Lift, $third, $fourth]", calls.last())
    }

    @Test
    fun `there is always one channel and never more than eight`() {
        show(pages = RouterPages(voice = voice.copy(channels = listOf("Slope"))))
        rule.press(text(R.string.router_voice))
        rule.assertMissing(text(R.string.router_channel_remove, "Slope"))
        repeat(7) { rule.press(text(R.string.router_channel_add)) }
        rule.assertMissing(text(R.string.router_channel_add))
    }

    @Test
    fun `the router's own page waits for its address`() {
        show()
        rule.press(text(R.string.router_admin))
        rule.assertShows(text(R.string.router_loading))
        rule.press(text(R.string.back))
        rule.assertShows(text(R.string.router_reboot))
        assertEquals(listOf("openWebPage", "closeWebPage"), calls)
    }

    @Test
    fun `a restart needs a second touch`() {
        show()
        rule.press(text(R.string.router_reboot))
        rule.assertShows(text(R.string.router_reboot_ask))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.router_reboot), exact = true)
        assertEquals(listOf("reboot"), calls)
    }

    @Test
    fun `a refused value is explained`() {
        val refused = SetupUi(failed = SetupStage.Voice, problem = Problem.RouterValue(Field.VOICE_PASSWORD))
        show(RouterLink.Open(status(hasVoice = false)), pages = RouterPages(voice = voice, setup = refused))
        rule.press(text(R.string.router_setup))
        rule.assertShows(text(R.string.value_voice_password))
    }
}
