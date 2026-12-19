package dev.wifivc.app.ui.setup

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.audio.CheckPhase
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.showApp
import dev.wifivc.app.ui.Place
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class SetupContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var went: Place? = null

    private val actions = SetupActions(
        setLanguage = { calls += "language:$it" },
        setName = { calls += "name:$it" },
        setHost = { calls += "host:$it" },
        setPassword = { calls += "password:$it" },
        allowMic = { calls += "mic" },
        allowNotifications = { calls += "notifications" },
        allowBattery = { calls += "battery" },
        startCheck = { calls += "check" },
        back = { calls += "back" },
        next = { calls += "next" },
        finish = { calls += "finish" },
    )

    private fun ui(
        step: Int,
        name: String = "Joon",
        host: String = "192.168.8.1",
        permissions: Permissions = Permissions(microphone = false, notifications = false, battery = false),
        check: CheckPhase = CheckPhase.Idle,
        tested: Boolean = false,
        key: TalkKey = TalkKey.VolumeUp,
    ) = SetupUi(SetupForm(step, name, host), Language.English, hasPassword = false, permissions, check, tested, key)

    private fun show(ui: SetupUi) = rule.showApp(language = language) { SetupContent(ui, actions) { went = it } }

    @Test
    fun `step 3 says which step it is`() {
        show(ui(3))
        rule.assertShows(text(R.string.setup_step, 3, SETUP_STEPS))
    }

    @Test
    fun `step 1 offers the languages and no back button`() {
        show(ui(1))
        rule.assertShows(text(R.string.setup_welcome))
        rule.assertShows(text(R.string.settings_korean))
        rule.assertMissing(text(R.string.back))
        rule.press(text(R.string.settings_korean))
        assertEquals(listOf("language:Korean"), calls)
    }

    @Test
    fun `next and back reach the model`() {
        show(ui(2))
        rule.press(text(R.string.setup_next))
        rule.press(text(R.string.back))
        assertEquals(listOf("next", "back"), calls)
    }

    @Test
    fun `a bad name stops next`() {
        show(ui(2, name = "Joon!"))
        rule.assertShows(text(R.string.settings_name_chars))
        rule.onAllNodes(hasText(text(R.string.setup_next))).onFirst().assertIsNotEnabled()
    }

    @Test
    fun `an empty name stops next`() {
        show(ui(2, name = ""))
        rule.onAllNodes(hasText(text(R.string.setup_next))).onFirst().assertIsNotEnabled()
    }

    @Test
    fun `permissions never stop next and each says why`() {
        show(ui(3))
        rule.assertShows(text(R.string.reason_microphone))
        rule.assertShows(text(R.string.setup_battery_why))
        rule.press(text(R.string.setup_next))
        assertEquals(listOf("next"), calls)
    }

    @Test
    fun `a missing permission can be allowed with one touch`() {
        show(ui(3))
        rule.assertShows(text(R.string.setup_not_allowed))
        rule.press(text(R.string.setup_allow))
        assertEquals(listOf("mic"), calls)
    }

    @Test
    fun `allowed permissions say so and have no button`() {
        show(ui(3, permissions = Permissions(microphone = true, notifications = true, battery = true)))
        rule.assertShows(text(R.string.setup_allowed))
        rule.assertMissing(text(R.string.setup_not_allowed))
    }

    @Test
    fun `phones before Android 13 are not asked for notifications`() {
        show(ui(3, permissions = Permissions(microphone = true, notifications = null, battery = true)))
        rule.assertMissing(text(R.string.setup_notifications_why))
    }

    @Test
    fun `a wrong address stops next and the server screen is one touch away`() {
        show(ui(4, host = "bad host"))
        rule.assertShows(text(R.string.server_address_error))
        rule.onAllNodes(hasText(text(R.string.setup_next))).onFirst().assertIsNotEnabled()
        rule.press(text(R.string.setup_server_more))
        assertEquals(Place.Server, went)
    }

    @Test
    fun `the sound check starts with a touch and says what happens`() {
        show(ui(5, permissions = Permissions(microphone = true, notifications = true, battery = true)))
        rule.press(text(R.string.setup_check_start))
        assertEquals(listOf("check"), calls)
    }

    @Test
    fun `the sound check needs the microphone`() {
        show(ui(5))
        rule.assertShows(text(R.string.setup_check_needs_mic))
        rule.assertMissing(text(R.string.setup_check_start))
    }

    @Test
    fun `the sound check says when to speak and when it plays back`() {
        val allowed = Permissions(microphone = true, notifications = true, battery = true)
        show(ui(5, permissions = allowed, check = CheckPhase.Listening))
        rule.assertShows(text(R.string.setup_check_listening))
    }

    @Test
    fun `the sound check says that it plays back`() {
        val allowed = Permissions(microphone = true, notifications = true, battery = true)
        show(ui(5, permissions = allowed, check = CheckPhase.Playing))
        rule.assertShows(text(R.string.setup_check_playing))
    }

    @Test
    fun `after a check it can be done again`() {
        val allowed = Permissions(microphone = true, notifications = true, battery = true)
        show(ui(5, permissions = allowed, tested = true))
        rule.assertShows(text(R.string.setup_check_again))
    }

    @Test
    fun `the last step explains gloves and the talk key, then finishes`() {
        show(ui(SETUP_STEPS))
        rule.assertShows(text(R.string.setup_gloves_1))
        rule.assertShows(text(R.string.setup_key_up))
        rule.assertMissing(text(R.string.setup_next))
        rule.press(text(R.string.setup_finish))
        assertEquals(listOf("finish"), calls)
    }

    @Test
    fun `the talk key text follows the setting`() {
        show(ui(SETUP_STEPS, key = TalkKey.None))
        rule.assertShows(text(R.string.setup_key_none))
    }
}
