package dev.wifivc.app.ui.sound

import androidx.compose.foundation.layout.only
import androidx.compose.runtime.key
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.press
import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.showApp
import dev.wifivc.app.ui.settings.isWindPreset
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
internal class SoundContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()
    private var talk = TalkChoice()
    private var alerts = Alerts()
    private val actions = SoundActions({ calls += it.name }, { talk = it(talk) }, { alerts = it(alerts) }, { calls += "mic" }, { calls += "riders" })

    private fun show(mode: TalkMode = TalkMode.HOLD, level: Float? = null, micAllowed: Boolean = true, active: Boolean = true) {
        talk = talk.copy(mode = mode)
        rule.showApp(language = language) { SoundContent(SoundUi(talk, alerts, AudioMode.Earwear, active, AudioView()), level, micAllowed, actions, {}) }
    }

    @Test
    fun `the three ways to talk can be chosen`() {
        show()
        rule.press(text(R.string.zone_tap))
        assertEquals(TalkMode.TAP, talk.mode)
    }

    @Test
    fun `the microphone and the volumes of the riders are here too`() {
        show()
        rule.assertShows(text(R.string.sound_no_earwear))
        rule.press(text(R.string.sound_phone_mic_short))
        rule.press(text(R.string.sound_volumes))
        assertEquals(listOf("PhoneMic", "riders"), calls)
    }

    @Test
    fun `the level meter shows only for voice mode with the microphone`() {
        show(TalkMode.VOICE, level = -30f)
        rule.assertShows(text(R.string.settings_level_open, -30))
    }

    @Test
    fun `voice mode without the microphone asks for it`() {
        show(TalkMode.VOICE, micAllowed = false)
        rule.assertShows(text(R.string.settings_meter_needs_mic))
        rule.press(text(R.string.zone_allow_mic))
        assertEquals(listOf("mic"), calls)
    }

    @Test
    fun `the wind preset sets the threshold`() {
        show(TalkMode.VOICE, level = -50f)
        rule.press(text(R.string.settings_preset_wind), exact = true)
        assertTrue(talk.isWindPreset)
    }

    @Test
    fun `numbers wait in the advanced part`() {
        show()
        rule.assertMissing(text(R.string.settings_threshold))
        rule.assertMissing(text(R.string.settings_quality))
        rule.press(text(R.string.settings_advanced))
        rule.assertShows(text(R.string.settings_threshold))
        rule.assertShows(text(R.string.settings_quality))
    }

    @Test
    fun `the talk key is one touch deeper`() {
        show()
        rule.press(text(R.string.settings_key))
        rule.press(text(R.string.settings_key_none), exact = true)
        assertEquals(TalkKey.None, talk.key)
    }

    @Test
    fun `just talk says where its limit is, and the limit explains itself`() {
        show(TalkMode.VOICE)
        rule.assertShows(text(R.string.settings_mode_voice_hint))
        rule.press(text(R.string.settings_advanced))
        rule.assertShows(text(R.string.settings_threshold_hint))
    }

    @Test
    fun `sound effects can be switched off one by one`() {
        show()
        rule.press(text(R.string.sound_effects))
        rule.press(text(R.string.sound_effect_touch))
        assertEquals(false to true, alerts.touchSound to alerts.voiceSound)
        rule.press(text(R.string.sound_effect_voice))
        assertEquals(false to false, alerts.touchSound to alerts.voiceSound)
    }
}
