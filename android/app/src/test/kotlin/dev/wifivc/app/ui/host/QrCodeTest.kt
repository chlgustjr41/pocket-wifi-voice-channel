package dev.wifivc.app.ui.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {
    @Test
    fun `the code is a square`() {
        val modules = qrModules("http://192.168.8.2:8080")
        assertTrue(modules.size >= 21)
        assertTrue(modules.all { it.size == modules.size })
    }

    @Test
    fun `the three finder corners are there`() {
        val modules = qrModules("http://192.168.8.2:8080")
        val last = modules.size - 1
        // Each corner starts with a dark square and a full dark row of 7.
        assertTrue((0..6).all { modules[0][it] && modules[it][0] })
        assertTrue((0..6).all { modules[0][last - it] && modules[it][last] })
        assertTrue((0..6).all { modules[last][it] && modules[last - it][0] })
    }

    @Test
    fun `the same text gives the same code and another text another code`() {
        assertEquals(qrModules("http://a.lan"), qrModules("http://a.lan"))
        assertTrue(qrModules("http://a.lan") != qrModules("http://b.lan"))
    }
}
