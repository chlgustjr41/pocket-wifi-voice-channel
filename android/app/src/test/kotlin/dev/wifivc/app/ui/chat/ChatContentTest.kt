package dev.wifivc.app.ui.chat

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.press
import dev.wifivc.app.room.ChatLine
import dev.wifivc.app.room.LineKind
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class ChatContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val typed = mutableListOf<String>()
    private var sent = 0
    private var older = 0
    private var pins = 0

    private val lines = listOf(
        ChatLine("1", 1_767_243_909_000L, "Mina", "Hello from the lift", LineKind.Voice),
        ChatLine("2", 1_767_243_999_000L, "Joon", "I am on the web", LineKind.Web),
        ChatLine("3", 1_767_244_099_000L, "Ari", "Only for you", LineKind.Private),
        ChatLine("4", 1_767_244_199_000L, "Sam", "", LineKind.Listening),
        ChatLine("5", 1_767_244_299_000L, "Joon", "That was me", LineKind.Voice),
    )

    private fun ui(
        lines: List<ChatLine> = this.lines,
        access: ChatAccess = ChatAccess.Open,
        draft: String = "",
        hasOlder: Boolean = false,
        sending: Boolean = false,
    ) = ChatUi(lines, hasOlder, loadingOlder = false, unread = 0, access = access, draft = draft, sending = sending, myName = "Joon")

    private fun show(ui: ChatUi) = rule.showApp(language = language) { ChatContent(ui, { typed += it }, { sent++ }, { older++ }, { pins++ }) }

    @Test
    fun `the lines are shown with their marks`() {
        show(ui())
        rule.assertShows("Hello from the lift")
        rule.assertShows("I am on the web")
        rule.assertShows("Only for you")
        rule.assertShows(text(R.string.chat_private))
        rule.assertShows(text(R.string.chat_listening, "Sam"))
    }

    @Test
    fun `what the hub writes is a card with one fact in each line`() {
        val text = "Ranking\nPowder\n\n1. Mina · 1:20.1\n2. Jo · 1:30.0\n\n/go – you start"
        val parts = listOf(
            listOf(CardLine.Plain("Powder")),
            listOf(CardLine.Place("1. Mina", "1:20.1"), CardLine.Place("2. Jo", "1:30.0")),
            listOf(CardLine.Command("/go", "you start")),
        )
        assertEquals(HubCard("Ranking", parts), hubCard(text))
        assertEquals(HubCard("Only a title", emptyList()), hubCard("Only a title"))
        show(ui(listOf(ChatLine("9", 1_767_244_399_000L, "WiFiVC", text, LineKind.Info))))
        listOf("Ranking", "Powder", "1. Mina", "1:30.0", "/go", "you start").forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    }

    @Test
    fun `my messages are on the right and the others on the left`() {
        show(ui())
        val screen = rule.onRoot().getUnclippedBoundsInRoot()
        fun bounds(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
        for (mine in listOf("I am on the web", "That was me")) assertTrue(mine, bounds(mine).let { screen.right - it.right < it.left })
        for (other in listOf("Hello from the lift", "Only for you")) assertTrue(other, bounds(other).let { it.left < screen.right - it.right })
        rule.onAllNodes(hasStateDescription(text(R.string.chat_you))).assertCountEquals(2)
        rule.assertMissing("Joon")
    }

    @Test
    fun `a name shows once for several messages in a row`() {
        val first = ChatLine("1", 1_767_243_909_000L, "Mina", "One", LineKind.Voice)
        show(ui(lines = listOf(first, first.copy(key = "2", at = first.at + 60_000, text = "Two"), first.copy(key = "3", at = first.at + 900_000, text = "Three"))))
        rule.onAllNodes(hasText("Mina"), useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun `an empty chat says so`() {
        show(ui(lines = emptyList()))
        rule.assertShows(text(R.string.chat_empty))
    }

    @Test
    fun `older messages can be asked for`() {
        show(ui(hasOlder = true))
        rule.press(text(R.string.chat_older))
        assertEquals(1, older)
    }

    @Test
    fun `typing and sending work for an open chat`() {
        show(ui(draft = "Hi"))
        rule.onNode(hasSetTextAction()).performTextInput("!")
        assertTrue(typed.single().contains("!"))
        rule.press(text(R.string.chat_send))
        assertEquals(1, sent)
    }

    @Test
    fun `the field and the button are level and do not touch the bar below`() {
        show(ui(draft = "Hi"))
        val field = rule.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        val button = rule.onAllNodes(hasText(text(R.string.chat_send)) and hasClickAction()).onFirst().getUnclippedBoundsInRoot()
        assertEquals(field.top.value, button.top.value, 1f)
        assertEquals(field.bottom.value, button.bottom.value, 1f)
        assertTrue(rule.onRoot().getUnclippedBoundsInRoot().bottom - field.bottom >= 8.dp)
    }

    @Test
    fun `an empty draft cannot be sent`() {
        show(ui(draft = "  "))
        rule.onAllNodes(hasText(text(R.string.chat_send))).onFirst().assertIsNotEnabled()
    }

    @Test
    fun `a guest is asked for the PIN instead of getting an input`() {
        show(ui(access = ChatAccess.NeedsPin))
        rule.assertShows(text(R.string.chat_need_pin))
        rule.assertMissing(text(R.string.chat_send))
        rule.press(text(R.string.pin_enter))
        assertEquals(1, pins)
    }

    @Test
    fun `offline the chat says why nobody can write`() {
        show(ui(access = ChatAccess.Offline))
        rule.assertShows(text(R.string.chat_offline))
        rule.assertMissing(text(R.string.chat_send))
    }

    @Test
    fun `the chat opens at the newest message and stays there`() {
        val many = List(60) { ChatLine("$it", 1_767_243_909_000L + it, "Mina", "Message $it.", LineKind.Voice) }
        var now by mutableStateOf(ui(many, hasOlder = true))
        rule.showApp(language = language) { ChatContent(now, {}, {}, {}, {}) }
        rule.assertShows("Message 59.")
        rule.assertMissing("Message 0.")
        now = ui(many + many[0].copy(key = "new", text = "The last one"), hasOlder = true)
        rule.waitForIdle()
        rule.assertShows("The last one")
    }

    @Test
    fun `messages that come later are also shown from the end`() {
        var now by mutableStateOf(ui(emptyList()))
        rule.showApp(language = language) { ChatContent(now, {}, {}, {}, {}) }
        rule.waitForIdle()
        now = ui(List(60) { ChatLine("$it", 1_767_243_909_000L + it, "Mina", "Message $it.", LineKind.Voice) })
        rule.waitForIdle()
        rule.assertShows("Message 59.")
    }
}
