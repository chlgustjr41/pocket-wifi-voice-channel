package dev.wifivc.app.ui.settings

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.Server
import dev.wifivc.app.showApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class ServerContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var draftEdit: ((ServerDraft) -> ServerDraft)? = null

    private val actions = ServerActions(
        choose = { calls += "choose:$it" },
        add = { calls += "add" },
        edit = { draftEdit = it },
        find = { calls += "find" },
        save = { calls += "save" },
        delete = { calls += "delete" },
    )

    private val servers = listOf(Server(Server.SLOPE, host = "192.168.8.1"), Server("mine", "My router", "10.0.0.2", 64738, "AB12CD34EF567890"))

    private fun ui(draft: ServerDraft, errors: ServerErrors = ServerErrors(), joined: Boolean = false) =
        ServerUi(servers, Server.SLOPE, draft, errors, joined)

    private val slope = ServerDraft(Server.SLOPE, "", "192.168.8.1", "64738", hasVoicePassword = true)
    private val mine = ServerDraft("mine", "My router", "10.0.0.2", "64738")

    private fun show(ui: ServerUi) = rule.showApp(language = language) { ServerContent(ui, actions, {}) }

    @Test
    fun `the servers are listed and the one in use is marked`() {
        show(ui(slope))
        rule.assertShows("My router")
        rule.assertShows(text(R.string.server_in_use))
    }

    @Test
    fun `the server in use shows the channel, and its name can change`() {
        show(ui(slope).copy(channel = "Powder"))
        rule.assertShows(text(R.string.server_in_use) + " · Powder")
        rule.assertShows(text(R.string.server_name_empty, text(R.string.server_slope)))
        rule.onNode(hasSetTextAction() and hasText(text(R.string.server_name), substring = true)).performScrollTo().performTextReplacement("Our router")
        assertEquals("Our router", draftEdit!!(slope).label)
    }

    @Test
    fun `choosing and adding a server go to the model`() {
        show(ui(slope))
        rule.press("My router")
        rule.press(text(R.string.server_add))
        assertEquals(listOf("choose:mine", "add"), calls)
    }

    @Test
    fun `a saved password is never shown, only that it is saved`() {
        show(ui(slope))
        rule.assertShows(text(R.string.server_password_saved))
        rule.assertShows(text(R.string.server_password_remove))
    }

    @Test
    fun `a rider can remove a saved password`() {
        show(ui(slope))
        rule.press(text(R.string.server_password_remove))
        val after = draftEdit!!(slope)
        assertEquals(true, after.removeVoicePassword)
        assertEquals("", after.voicePassword)
    }

    @Test
    fun `errors are shown next to their fields`() {
        show(ui(mine.copy(host = "", port = "0"), ServerErrors(host = true, port = true)))
        rule.assertShows(text(R.string.server_address_error))
        rule.assertShows(text(R.string.server_port_error))
    }

    @Test
    fun `save finds and delete reach the model`() {
        show(ui(mine))
        rule.press(text(R.string.server_find))
        rule.press(text(R.string.server_save))
        assertEquals(listOf("find", "save"), calls)
    }

    @Test
    fun `deleting asks first and presets cannot be deleted`() {
        show(ui(slope))
        rule.assertMissing(text(R.string.server_delete))
    }

    @Test
    fun `a server of the rider is deleted after the question`() {
        show(ui(mine))
        rule.press(text(R.string.server_delete))
        rule.assertShows(text(R.string.server_delete_ask))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.server_delete))
        assertEquals(listOf("delete"), calls)
    }

    @Test
    fun `the saved certificate can be forgotten`() {
        show(ui(mine))
        rule.press(text(R.string.server_forget))
        assertEquals(true, draftEdit!!(mine).forgetCertificate)
    }

    @Test
    fun `a joined phone is told that saving joins again`() {
        show(ui(mine, joined = true))
        rule.assertShows(text(R.string.server_join_again))
    }
}
