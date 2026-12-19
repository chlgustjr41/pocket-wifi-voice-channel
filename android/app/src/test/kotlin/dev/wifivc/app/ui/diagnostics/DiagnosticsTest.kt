package dev.wifivc.app.ui.diagnostics

import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.connected
import dev.wifivc.app.network.WifiState
import dev.wifivc.app.press
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.engine.ConnectionStats
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.HubView
import dev.wifivc.engine.model.Role
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

private val stats = ConnectionStats(udp = true, pingMs = 23u, received = 1000u, late = 4u, lost = 7u)
private val status = HostStatus("http://192.168.8.2:8080", 120u, 2u, true, 96_000u, 0u, 3u, 12u)

private fun build(log: List<String> = listOf("old", "middle", "new"), host: HostStatus? = null) = diagnosticsUi(
    room = connected { copy(fingerprint = "ab:12:cd:34:ef:56:78:90:ff:ff", hub = HubView("Mina", "http://192.168.8.2:8080", null, false, Role.MEMBER, myId = "w:1")) },
    settings = AppSettings(),
    audio = AudioView(SoundPath.Music, earwear = "Buds", phoneMic = false),
    wifi = WifiState("192.168.8.55", "192.168.8.1"),
    signalDbm = -61,
    battery = 77,
    stats = stats,
    host = host,
    log = log,
)

/** What a helper will read in the file must never hold a secret. */
@RunWith(AndroidJUnit4::class)
class DiagnosticsFileTest {
    @Test
    fun `the log is shown with the newest line first`() {
        assertEquals(listOf("new", "middle", "old"), build().log)
    }

    @Test
    fun `the file has the numbers`() {
        val text = build(host = status).fileText()
        for (part in listOf("192.168.8.1:64738", "UDP", "delay 23 ms", "received 1000", "late 4", "lost 7", "Buds", "192.168.8.55", "-61 dBm", "77 %", "Mina", "MEMBER", "songs 120", "listeners 2")) {
            assertTrue("The file lacks '$part'", text.contains(part))
        }
    }

    @Test
    fun `the log is in the file, newest first`() {
        val text = build().fileText()
        assertTrue(text.indexOf("new") < text.indexOf("middle"))
        assertTrue(text.indexOf("middle") < text.indexOf("old"))
    }

    @Test
    fun `only the start of the certificate is in the file`() {
        val text = build().fileText()
        assertTrue(text.contains("AB12 CD34 EF56 7890"))
        assertFalse(text.contains("ff:ff"))
    }

    @Test
    fun `the page address of the host is not in the file`() {
        assertFalse(build(host = status).fileText().contains("8080"))
    }

    @Test
    fun `without a host there are no host numbers`() {
        assertFalse(build().fileText().contains("host: songs"))
    }
}

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class DiagnosticsContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private var saved = 0

    private fun show(ui: DiagnosticsUi) = rule.showApp(language = language) { DiagnosticsContent(ui, { saved++ }, {}) }

    @Test
    fun `the numbers of the connection are shown`() {
        show(build())
        rule.assertShows("192.168.8.1:64738")
        rule.assertShows(text(R.string.diag_ms, 23))
        rule.assertShows(text(R.string.diag_udp))
        rule.assertShows("1000")
        rule.assertShows("192.168.8.55")
        rule.assertShows(text(R.string.riders_dbm, -61))
        rule.assertShows("Buds")
    }

    @Test
    fun `the certificate is shown in groups`() {
        show(build())
        rule.assertShows("AB12 CD34 EF56 7890")
    }

    @Test
    fun `the log is shown and the newest line is the first`() {
        show(build(log = listOf("first", "second")))
        rule.assertShows("second")
        rule.assertShows("first")
    }

    @Test
    fun `host numbers are only shown for the host`() {
        show(build())
        rule.assertMissing(text(R.string.host_on))
    }

    @Test
    fun `the host sees host numbers`() {
        show(build(host = status))
        rule.assertShows(text(R.string.host_on))
        rule.assertShows(text(R.string.host_limit))
    }

    @Test
    fun `save as a file is one touch`() {
        show(build())
        rule.press(text(R.string.diag_save))
        assertEquals(1, saved)
    }
}
