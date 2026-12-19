package dev.wifivc.app.ui.setup

import dev.wifivc.app.settings.Server
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupFormTest {
    private val before = SavedSetup("Joon", Server.SLOPE, "192.168.8.1")
    private val typed = SetupForm(SERVER_STEP, "Joon", "192.168.8.9", "secret")

    @Test
    fun `what was typed stays when nothing else has changed`() {
        assertEquals(typed, typed.follow(before, before))
    }

    @Test
    fun `another server from the server screen replaces the address and the password`() {
        val form = typed.follow(before, before.copy(serverId = Server.HOME, host = "192.168.1.209"))
        assertEquals(SetupForm(SERVER_STEP, "Joon", "192.168.1.209", ""), form)
    }

    @Test
    fun `a new address of the same server is taken over`() {
        assertEquals("10.0.0.2", typed.follow(before, before.copy(host = "10.0.0.2")).host)
    }

    @Test
    fun `a name from the settings is taken over`() {
        assertEquals("Mina", typed.follow(before, before.copy(name = "Mina")).name)
    }
}
