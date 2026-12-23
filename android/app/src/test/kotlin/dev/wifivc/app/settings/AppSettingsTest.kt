package dev.wifivc.app.settings

import dev.wifivc.app.audio.announcement
import dev.wifivc.app.ui.components.inTwoLines
import dev.wifivc.app.ui.components.toStep
import dev.wifivc.app.ui.components.typedNumber
import dev.wifivc.engine.Notice
import dev.wifivc.engine.TalkMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppSettingsTest {
    private fun read(text: String) = Json.decodeFromString(AppSettings.serializer(), text).upgraded()

    @Test
    fun `settings of an older version sound the same and keep the slope`() {
        val all = read("""{"musicLevel":10,"riderLevels":{"Mina":8,"Joon":0},"host":{"courseM":820}}""")
        assertEquals(50, all.musicVolume)
        assertEquals(mapOf("Mina" to 40, "Joon" to 0), all.riderVolumes)
        assertEquals(1.6f, volumeToGain(40), 0.001f)
        assertEquals(listOf(Slope("820 m", 820)), all.host.slopes)
        // It happens only once.
        val later = all.copy(musicVolume = 30, host = all.host.copy(slopes = emptyList()))
        assertEquals(later, read(Json.encodeToString(AppSettings.serializer(), later)))
    }

    @Test
    fun `normal is a quarter of the loudest`() {
        assertEquals(1f, volumeToGain(AppSettings().musicVolume), 0f)
        assertEquals(4f, volumeToGain(AppSettings.MAX_VOLUME), 0f)
        assertEquals(0f, volumeToGain(0), 0f)
    }

    @Test
    fun `just talk can be without a sound, and the other ways keep theirs`() {
        val quiet = Alerts(voiceSound = false)
        for (notice in listOf(Notice.TalkStarted, Notice.TalkStopped)) {
            assertNull(announcement(notice, quiet, TalkMode.VOICE))
            assertNotNull(announcement(notice, quiet, TalkMode.HOLD))
            assertNotNull(announcement(notice, Alerts(), TalkMode.VOICE))
        }
    }

    @Test
    fun `a typed number is always possible`() {
        assertEquals(100, typedNumber("250", 0..100))
        assertEquals(37, typedNumber("37", 0..100))
        // Many keyboards for numbers have no minus.
        assertEquals(-42, typedNumber("42", -60..-10))
        assertEquals(-42, typedNumber("-42", -60..-10))
        assertNull(typedNumber("", 0..100))
        assertNull(typedNumber("4-2", 0..100))
    }

    @Test
    fun `sliding stops at the steps`() {
        assertEquals(35, 33.1f.toStep(0..300, 5))
        assertEquals(300, 999f.toStep(0..300, 5))
        assertEquals(-60, (-70f).toStep(-60..-10, 1))
    }

    @Test
    fun `korean words stay whole in narrow buttons`() {
        assertEquals("누르고\n말하기", "누르고 말하기".inTwoLines())
        assertEquals("눌러서\n켜고 끄기", "눌러서 켜고 끄기".inTwoLines())
        assertEquals("자동", "자동".inTwoLines())
        assertEquals("Hold to talk", "Hold to talk".inTwoLines())
    }
}
