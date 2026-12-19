package dev.wifivc.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlsTest {
    private val values = listOf(0, 25, 50, 75)

    @Test
    fun `a step goes to the next value in the list`() {
        assertEquals(50, values.moved(25, 1))
        assertEquals(0, values.moved(25, -1))
    }

    @Test
    fun `the first and the last value stay`() {
        assertEquals(0, values.moved(0, -1))
        assertEquals(75, values.moved(75, 1))
    }

    @Test
    fun `a value that is not in the list counts as the nearest one`() {
        assertEquals(50, values.moved(30, 1))
        assertEquals(0, values.moved(30, -2))
    }

    @Test
    fun `a fingerprint is shown in groups of four`() {
        assertEquals("AB12 CD34 EF56 7890", "AB12CD34EF567890FFFF".shortPrint())
    }
}
