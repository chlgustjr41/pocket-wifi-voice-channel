package dev.wifivc.app.slope

import org.junit.Assert.assertEquals
import org.junit.Test

class TypedLengthTest {
    private fun check(unit: LengthUnit, vararg cases: Pair<String, Int?>) = cases.forEach { (typed, metres) -> assertEquals("$typed ${unit.symbol}", metres, metresOf(typed, unit)) }

    @Test
    fun `metres come with and without marks`() = check(
        LengthUnit.Metre,
        "1250" to 1250, " 1 250 " to 1250, "1,250" to 1250, "1.250" to 1250, "820.5" to 821, "820," to 820, "1,250.4" to 1250, "1.250,4" to 1250,
    )

    @Test
    fun `kilometres have decimals`() = check(LengthUnit.Kilometre, "1.25" to 1250, "1,25" to 1250, "1.250" to 1250, "3" to 3000, "0.8" to 800)

    @Test
    fun `feet become metres`() = check(LengthUnit.Foot, "4500" to 1372, "4,500" to 1372, "4,500.5" to 1372)

    @Test
    fun `no length of a slope`() {
        check(LengthUnit.Metre, "" to null, "." to null, "abc" to null, "-50" to null, "0" to null, "9" to null, "10" to 10, "20000" to 20_000, "20001" to null, "99999999999999" to null)
        check(LengthUnit.Kilometre, "1.2.5x" to null, "21" to null, ".5" to null)
    }
}
