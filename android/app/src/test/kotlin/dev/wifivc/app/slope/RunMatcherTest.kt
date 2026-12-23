package dev.wifivc.app.slope

import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rides on the real lines of the resorts in the app, with made-up errors. */
class RunMatcherTest {
    private val northstar = resort("northstar-ca")
    private val appalachian = resort("appalachian-nc")
    private val random = Random(7)

    private fun Resort.run(name: String) = runs.first { it.name == name }

    /** Places every 10 m from [from] to [to] (0 to 1) of the run. [wide]: how far the rider and the GPS are off the line. */
    private fun ride(run: Run, wide: Double, from: Double = 0.0, to: Double = 1.0): List<Fix> {
        val points = run.points
        val lengths = points.zipWithNext { a, b -> metresBetween(a, b) }
        val total = lengths.sum()
        val (offNorth, offEast) = random.nextGaussian() * wide / 1.4 to random.nextGaussian() * wide / 1.4
        return generateSequence(total * from) { it + 10 }.takeWhile { it <= total * to }.map { at ->
            var left = at
            val part = lengths.indexOfFirst { length -> (left <= length).also { if (!it) left -= length } }.let { if (it < 0) lengths.lastIndex else it }
            val share = (left / lengths[part]).coerceIn(0.0, 1.0)
            val (a, b) = points[part] to points[part + 1]
            val degree = 180 / PI / 6_371_000
            val latitude = a.latitude + (b.latitude - a.latitude) * share
            Fix(
                latitude + (offNorth + random.nextGaussian() * wide / 3) * degree,
                a.longitude + (b.longitude - a.longitude) * share + (offEast + random.nextGaussian() * wide / 3) * degree / cos(latitude * PI / 180),
                errorM = 8.0,
            )
        }.toList()
    }

    /** Share of right, wrong and open answers in percent. */
    private fun score(resort: Resort, wide: Double, to: Double, atGoal: Boolean): Triple<Int, Int, Int> {
        var right = 0
        var wrong = 0
        var all = 0
        for (run in resort.runs.filter { it.metres >= 150 }) repeat(6) {
            val matcher = RunMatcher(resort.runs)
            ride(run, wide, to = to).forEach(matcher::add)
            when (matcher.guess(atGoal).sure?.run) {
                run -> right++
                null -> Unit
                else -> wrong++
            }
            all++
        }
        println("${resort.name} wide $wide to $to goal $atGoal: right ${100 * right / all} wrong ${100.0 * wrong / all}")
        return Triple(100 * right / all, (100.0 * wrong / all).toInt(), 100 * (all - right - wrong) / all)
    }

    @Test
    fun `at the goal most runs are recognized and almost none is wrong`() {
        for ((resort, wide, least) in listOf(Triple(northstar, 10.0, 90), Triple(northstar, 20.0, 80), Triple(appalachian, 10.0, 80))) {
            val (right, wrong) = score(resort, wide, to = 1.0, atGoal = true)
            assertTrue("${resort.name} with $wide m: only $right % right", right >= least)
            assertTrue("${resort.name} with $wide m: $wrong % wrong", wrong < 2)
        }
    }

    @Test
    fun `on the way the app rather waits than says something wrong`() {
        for (resort in listOf(northstar, appalachian)) for (to in listOf(0.3, 0.6)) {
            assertTrue(score(resort, 15.0, to, atGoal = false).second < 3)
        }
    }

    @Test
    fun `the upper part, the lower part and both together are told apart at the goal`() {
        for (name in listOf("Upper Big Appal", "Lower Big Appal", "Big Appal")) {
            val matcher = RunMatcher(appalachian.runs)
            ride(appalachian.run(name), 6.0).forEach(matcher::add)
            assertEquals(name, matcher.guess(atGoal = true).sure?.run?.name)
        }
    }

    @Test
    fun `standing still, going up, bad answers and a place far away say nothing`() {
        val challenger = northstar.run("Challenger")
        val down = ride(challenger, 5.0)
        fun sure(fixes: List<Fix>) = RunMatcher(northstar.runs).apply { fixes.forEach(::add) }.guess(atGoal = true).sure
        assertEquals("Challenger", sure(down)?.run?.name)
        assertNull(sure(List(100) { down.first() }))
        assertNull(sure(down.reversed()))
        assertNull(sure(down.map { it.copy(errorM = 60.0) }))
        assertNull(sure(down.map { it.copy(latitude = it.latitude + 1) }))
        assertNull(sure(emptyList()))
        assertTrue(RunMatcher(emptyList()).apply { add(down.first()) }.guess(atGoal = true).best.isEmpty())
    }

    @Test
    fun `half of one run and half of another is a question`() {
        val fixes = ride(northstar.run("Challenger"), 5.0, to = 0.5) + ride(northstar.run("Iron Horse"), 5.0, from = 0.5)
        val matcher = RunMatcher(northstar.runs)
        fixes.forEach(matcher::add)
        assertNull(matcher.guess(atGoal = true).sure)
    }

    @Test
    fun `the first ride names the slope and a later one on another run asks`() {
        val recognizer = Recognizer(northstar.runs)
        val (burnout, challenger) = northstar.run("Burnout") to northstar.run("Challenger")
        recognizer.go()
        val found = ride(challenger, 5.0).mapNotNull(recognizer::place)
        assertEquals("said once", listOf(challenger), found)
        assertEquals(Arrival(), recognizer.goal())

        recognizer.go()
        assertTrue(ride(burnout, 5.0).mapNotNull(recognizer::place).isEmpty())
        assertEquals(Arrival(question = SlopeQuestion.OtherRun(burnout)), recognizer.goal())
        recognizer.use(burnout)
        recognizer.go()
        ride(burnout, 5.0).forEach(recognizer::place)
        assertEquals(Arrival(), recognizer.goal())
    }

    @Test
    fun `a ride that is not clear asks, and a short one asks for the length`() {
        val challenger = northstar.run("Challenger")
        val recognizer = Recognizer(northstar.runs)
        recognizer.go()
        recognizer.place(ride(challenger, 5.0).first())
        assertTrue(recognizer.goal().question is SlopeQuestion.Which)
        assertEquals("nothing without a go", Arrival(), recognizer.goal())

        recognizer.go()
        ride(challenger, 3.0, to = 0.6).forEach(recognizer::place)
        val question = recognizer.goal().question as SlopeQuestion.Length
        assertEquals(challenger, question.run)
        assertTrue("${question.rodeM}", question.rodeM in 1080..1200)
    }

    @Test
    fun `runs near a place come with their distance`() {
        val top = northstar.run("Challenger").points.first()
        val near = northstar.runs.near(top)
        assertEquals(0, near.first { it.run.name == "Challenger" }.toTop)
        assertTrue(near.zipWithNext().all { (a, b) -> a.away <= b.away })
        assertTrue(near.all { it.toTop >= it.away })
    }

    @Test
    fun `the files in the app are complete`() {
        for (resort in listOf(northstar, appalachian)) {
            assertEquals(resort.runs.size, resort.runs.map { it.id }.toSet().size)
            for (run in resort.runs) {
                val way = run.points.zipWithNext { a, b -> hypot(metresBetween(a, b), b.up!! - a.up!!) }.sum()
                assertTrue("${run.name}: $way m", run.checked || way in run.metres * 0.95 - 10..run.metres * 1.05 + 10)
                assertTrue(run.name, run.points.first().up!! >= run.points.last().up!!)
                assertTrue(run.name, run.level != Level.Unknown)
            }
        }
    }

    @Test
    fun `a new id is never taken`() {
        assertEquals("my-run", newId("My run", emptyList()))
        assertEquals("슬로프-2", newId("슬로프", listOf("슬로프")))
        assertEquals("new", newId("!!", emptyList()))
    }

    companion object {
        internal fun resort(id: String): Resort = Json { ignoreUnknownKeys = true }.decodeFromString(File("src/main/assets/resorts/$id.json").readText())
    }
}
