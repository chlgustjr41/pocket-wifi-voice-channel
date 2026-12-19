package dev.wifivc.app.ui.riders

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.wifivc.app.channel
import dev.wifivc.app.connected
import dev.wifivc.app.member
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.HubView
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RidersLogicTest {
    private val room = connected {
        copy(
            channels = listOf(channel(1u, "Slope"), channel(2u, "Lift"), channel(3u, "Empty")),
            members = listOf(
                member("me", id = "m:me"),
                member("Mina"),
                member("Joon", channelId = 2u),
                member("Lost", channelId = null),
                member("DJ_Mina", kind = MemberKind.DJ),
                member("Visitor", id = "w:9", kind = MemberKind.WEB, channelId = null),
            ),
        )
    }

    @Test
    fun `each channel shows how many riders are in it, without the DJ`() {
        val ui = ridersUi(room, AppSettings())
        assertEquals(listOf(2, 1, 0), ui.tiles.map { it.people })
        assertEquals(listOf(true, false, false), ui.tiles.map { it.mine })
    }

    @Test
    fun `riders are grouped by channel and the ones without a channel come last`() {
        val groups = ridersUi(room, AppSettings()).groups
        assertEquals(listOf("Slope", "Lift", null), groups.map { it.name })
        assertEquals(listOf("me", "Mina", "DJ_Mina"), groups[0].members.map { it.name })
        assertEquals(listOf("Lost"), groups[2].members.map { it.name })
    }

    @Test
    fun `an empty channel has no group`() {
        assertFalse(ridersUi(room, AppSettings()).groups.any { it.name == "Empty" })
    }

    @Test
    fun `web visitors are listed apart`() {
        val ui = ridersUi(room, AppSettings())
        assertEquals(listOf("Visitor"), ui.web.map { it.name })
        assertEquals("Visitor", ui.find("w:9")?.name)
        assertNull(ui.find("w:404"))
    }

    @Test
    fun `the host knows that they are the host`() {
        assertFalse(ridersUi(room, AppSettings()).iAmHost)
        val hosting = room.copy(hub = HubView("me", "http://192.168.8.2:8080", null, true, Role.HOST, myId = "w:1"))
        assertTrue(ridersUi(hosting, AppSettings()).iAmHost)
    }

    @Test
    fun `saved levels and the music level come from the settings`() {
        val ui = ridersUi(room, AppSettings(riderLevels = mapOf("Mina" to 8), musicOn = false, musicLevel = 3))
        assertEquals(mapOf("Mina" to 8), ui.levels)
        assertFalse(ui.musicOn)
        assertEquals(3, ui.musicLevel)
    }

    @Test
    fun `a level is stored and changed by name`() {
        assertEquals(mapOf("Mina" to 8), withRiderLevel(emptyMap(), "Mina", 8))
        assertEquals(mapOf("Mina" to 2), withRiderLevel(mapOf("Mina" to 8), "Mina", 2))
    }

    @Test
    fun `normal level is the same as nothing stored`() {
        assertEquals(emptyMap<String, Int>(), withRiderLevel(mapOf("Mina" to 8), "Mina", AppSettings.NORMAL_LEVEL))
    }

    @Test
    fun `a level stays between 0 and the maximum`() {
        assertEquals(mapOf("Mina" to AppSettings.MAX_LEVEL), withRiderLevel(emptyMap(), "Mina", 99))
        assertEquals(mapOf("Mina" to 0), withRiderLevel(emptyMap(), "Mina", -4))
    }
}
