package dev.wifivc.app.slope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up places near 0 degrees, where one degree is 111 195 m in every direction. */
class SlopeTest {
    private val metre = 1 / 111_195.0

    private fun fix(north: Double, east: Double = 0.0, up: Double? = null, error: Double = 4.0) = Fix(north * metre, east * metre, error, up, up?.let { 6.0 })

    private fun spot(north: Double, east: Double = 0.0, up: Double? = null, error: Double = 4.0) = listOf(fix(north, east, up, error)).middle()

    @Test
    fun `the height counts too`() {
        val length = checkNotNull(slopeLength(spot(0.0, up = 1300.0), spot(800.0, up = 700.0)))
        assertEquals(1000, length.metres)
        // 80 % of 5.7 m and 60 % of 8.5 m
        assertEquals(7, length.errorM)
    }

    @Test
    fun `without a height it is the way on the map`() {
        assertEquals(SlopeLength(500, 6), slopeLength(spot(0.0), spot(300.0, 400.0)))
        assertEquals(500, slopeLength(spot(0.0, up = 900.0), spot(300.0, 400.0))?.metres)
    }

    @Test
    fun `two places close together give no length`() {
        assertNull(slopeLength(spot(0.0), spot(40.0)))
    }

    @Test
    fun `better answers count more, and the error does not get smaller`() {
        val spot = listOf(fix(0.0, error = 2.0), fix(10.0, error = 2.0), fix(50.0, error = 14.0)).middle()
        assertTrue(spot.latitude / metre in 5.0..6.0)
        assertEquals(6.0, spot.errorM, 0.01)
    }

    @Test
    fun `answers without a height do not pull it down`() {
        assertEquals(1200.0, checkNotNull(listOf(fix(0.0, up = 1200.0), fix(0.0)).middle().altitude), 0.01)
    }
}
