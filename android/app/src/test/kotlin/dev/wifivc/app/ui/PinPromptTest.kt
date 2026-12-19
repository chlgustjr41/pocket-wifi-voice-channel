package dev.wifivc.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.app.tap
import dev.wifivc.app.ui.prompts.PinPrompt
import dev.wifivc.app.words
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = PHONE)
class PinPromptTest {
    @get:Rule
    val rule = createComposeRule()

    private val pins = mutableListOf<String>()
    private var later = 0

    private fun show(wasWrong: Boolean = false, language: Language = Language.English) =
        rule.showApp(language = language) { PinPrompt(Prompt.Pin("Mina", "w:1", wasWrong), { pins += it }, { later++ }) }

    private fun type(digits: String) = digits.forEach { rule.onNodeWithText(it.toString()).tap() }

    @Test
    fun fourDigitsCallOnPin() {
        show()
        type("1234")
        assertEquals(listOf("1234"), pins)
    }

    @Test
    fun threeDigitsDoNothingYet() {
        show()
        type("123")
        assertEquals(emptyList<String>(), pins)
    }

    @Test
    fun deleteTakesTheLastDigitBack() {
        show()
        type("12")
        rule.onNodeWithText(words(Language.English, R.string.delete)).tap()
        type("345")
        assertEquals(listOf("1345"), pins)
    }

    @Test
    fun deleteWaitsForADigit() {
        show()
        rule.onNodeWithText(words(Language.English, R.string.delete)).assertIsNotEnabled()
        type("1")
        rule.onNodeWithText(words(Language.English, R.string.delete)).assertIsEnabled()
    }

    @Test
    fun laterLetsGo() {
        show()
        rule.onNodeWithText(words(Language.English, R.string.later)).tap()
        assertEquals(1, later)
    }

    private fun wrongIsTold(language: Language) {
        show(wasWrong = true, language = language)
        rule.onNodeWithText(words(language, R.string.refused_wrong_pin)).assertExists()
    }

    @Test
    fun aWrongPinIsToldInEnglish() = wrongIsTold(Language.English)

    @Test
    fun aWrongPinIsToldInKorean() = wrongIsTold(Language.Korean)
}
