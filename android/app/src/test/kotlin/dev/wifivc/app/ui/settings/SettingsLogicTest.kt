package dev.wifivc.app.ui.settings

import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.Server
import dev.wifivc.app.settings.TalkChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {
    // Name

    @Test
    fun `a good name has no problem`() {
        for (name in listOf("Joon", "Mina_2", "Ski-Joon", "민수", "A B")) assertNull(name, checkName(name))
    }

    @Test
    fun `an empty name is a problem`() {
        assertEquals(NameProblem.Empty, checkName(""))
        assertEquals(NameProblem.Empty, checkName("   "))
    }

    @Test
    fun `a long name is a problem`() {
        assertNull(checkName("a".repeat(20)))
        assertEquals(NameProblem.Long, checkName("a".repeat(21)))
    }

    @Test
    fun `other signs are a problem`() {
        for (name in listOf("Joon!", "a@b", "x/y", "emoji😀")) assertEquals(name, NameProblem.Chars, checkName(name))
    }

    @Test
    fun `extra spaces are taken away before the name is checked`() {
        assertEquals("Ski Joon", cleanName("  Ski    Joon "))
        assertNull(checkName("  " + "a".repeat(20) + "  "))
    }

    // Level meter and talk choices

    @Test
    fun `the meter bar is full at 0 dB and empty at minus 80`() {
        assertEquals(0f, meterShare(-80f), 0f)
        assertEquals(1f, meterShare(0f), 0f)
        assertEquals(0.5f, meterShare(-40f), 0.001f)
    }

    @Test
    fun `the meter bar stays inside its frame`() {
        assertEquals(0f, meterShare(-200f), 0f)
        assertEquals(1f, meterShare(20f), 0f)
    }

    @Test
    fun `the threshold moves in steps of 3 dB and stops at its ends`() {
        val talk = TalkChoice(thresholdDb = -42)
        assertEquals(-39, talk.moveThreshold(1).thresholdDb)
        assertEquals(-45, talk.moveThreshold(-1).thresholdDb)
        assertEquals(THRESHOLD_MAX_DB, talk.copy(thresholdDb = -11).moveThreshold(1).thresholdDb)
        assertEquals(THRESHOLD_MIN_DB, talk.copy(thresholdDb = -59).moveThreshold(-1).thresholdDb)
    }

    @Test
    fun `the presets are recognised`() {
        val normal = TalkChoice().normalPreset()
        val wind = TalkChoice().windPreset()
        assertTrue(normal.isNormalPreset)
        assertFalse(normal.isWindPreset)
        assertTrue(wind.isWindPreset)
        assertFalse(wind.isNormalPreset)
        assertFalse(normal.moveThreshold(1).isNormalPreset)
    }

    @Test
    fun `the presets keep the other choices`() {
        val talk = TalkChoice(bitrate = 24_000, tapLimitS = 30)
        assertEquals(24_000, talk.windPreset().bitrate)
        assertEquals(30, talk.windPreset().tapLimitS)
    }

    // Signal alerts

    @Test
    fun `a weaker weak limit pulls the edge limit down with it`() {
        val alerts = Alerts(weakDbm = -75, edgeDbm = -82).withWeak(-90)
        assertEquals(-90, alerts.weakDbm)
        assertEquals(-91, alerts.edgeDbm)
    }

    @Test
    fun `a stronger weak limit keeps the edge limit`() {
        val alerts = Alerts(weakDbm = -75, edgeDbm = -82).withWeak(-60)
        assertEquals(-60, alerts.weakDbm)
        assertEquals(-82, alerts.edgeDbm)
    }

    @Test
    fun `the weak limit stays in its range`() {
        assertEquals(WEAK_MAX_DBM, Alerts().withWeak(-10).weakDbm)
        assertEquals(WEAK_MIN_DBM, Alerts().withWeak(-200).weakDbm)
    }

    @Test
    fun `the edge limit stays below the weak limit`() {
        assertEquals(-76, Alerts(weakDbm = -75).withEdge(-60).edgeDbm)
        assertEquals(EDGE_MIN_DBM, Alerts(weakDbm = -75).withEdge(-300).edgeDbm)
    }

    // Servers

    private fun draft(host: String = "192.168.8.1", port: String = "64738") = ServerDraft(id = "x", label = "Home ", host = host, port = port)

    private val joinedBefore = Server("x", "Home", "192.168.8.1", fingerprint = "abcd")

    @Test
    fun `a good draft has no errors`() {
        assertFalse(draft().errors().any)
    }

    @Test
    fun `an address needs letters and no spaces`() {
        assertTrue(draft(host = "").errors().host)
        assertTrue(draft(host = "  ").errors().host)
        assertTrue(draft(host = "my router").errors().host)
        assertFalse(draft(host = "slope.lan").errors().host)
    }

    @Test
    fun `a port is a number from 1 to 65535`() {
        for (port in listOf("", "0", "65536", "abc", "-1", "1.5")) assertTrue(port, draft(port = port).errors().port)
        for (port in listOf("1", "64738", "65535")) assertFalse(port, draft(port = port).errors().port)
    }

    @Test
    fun `a new address keeps the certificate, so another server is noticed`() {
        assertEquals("abcd", draft(host = "192.168.8.2", port = "1234").toServer(joinedBefore).fingerprint)
    }

    @Test
    fun `the certificate only goes when the rider says so`() {
        assertNull(draft().copy(forgetCertificate = true).toServer(joinedBefore).fingerprint)
        assertNull(draft().toServer(saved = null).fingerprint)
    }

    @Test
    fun `a certificate that came while the screen is open is shown`() {
        val ui = ServerUi(listOf(joinedBefore), "x", draft(), ServerErrors(), joined = true)
        assertEquals("abcd", ui.fingerprint)
        assertNull(ui.copy(draft = ui.draft.copy(forgetCertificate = true)).fingerprint)
    }

    @Test
    fun `saving trims the words and the label`() {
        val server = draft(host = " slope.lan ").toServer(saved = null)
        assertEquals("slope.lan", server.host)
        assertEquals("Home", server.label)
        assertEquals(64738, server.port)
    }

    @Test
    fun `a preset can get its own name`() {
        val preset = ServerDraft(Server.SLOPE, " Powder ", "192.168.8.1", "64738")
        assertTrue(preset.isPreset)
        assertEquals("Powder", preset.toServer(saved = null).label)
    }
}
