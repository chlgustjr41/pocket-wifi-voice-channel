package dev.wifivc.app.slope

import dev.wifivc.app.connected
import dev.wifivc.app.hub
import dev.wifivc.app.member
import dev.wifivc.app.race
import dev.wifivc.engine.model.RunState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideFollowerTest {
    private val left = run("left", 0.0)
    private val right = run("right", 0.01)
    private val rides = MutableStateFlow(HostRide(race = false))
    private val gps = MutableSharedFlow<Answer>()
    private val said = mutableListOf<String>()

    /** About 1100 m to the south. */
    private fun run(name: String, east: Double) = Run(name, name, metres = 1100, line = listOf(listOf(0.01, east), listOf(0.0, east)))

    private fun TestScope.follow(known: Run? = null) = launch {
        RideFollower(Recognizer(listOf(left, right), known), gps, { said += "found ${it.name}" }, { said += it.toString().substringBefore('(') }).follow(rides)
    }.also { runCurrent() }

    private fun TestScope.state(state: RunState, since: ULong? = null) {
        rides.value = HostRide(race = true, state, since)
        runCurrent()
    }

    private suspend fun TestScope.ride(east: Double, to: Int = 100) {
        state(RunState.RUNNING, 1UL)
        for (i in 0..to) gps.emit(Answer(Fix(0.01 - i / 10_000.0, east, 5.0), null, i * 1000L))
        runCurrent()
    }

    @Test
    fun `the run is named once, from go to goal`() = runTest {
        val following = follow()
        state(RunState.NONE)
        ride(0.0)
        state(RunState.DOWN)
        assertEquals(listOf("found left"), said)
        rides.value = HostRide(race = false)
        runCurrent()
        assertTrue(following.isCompleted)
        assertEquals(0, gps.subscriptionCount.value)
    }

    @Test
    fun `the GPS rests at the bottom`() = runTest {
        val following = follow()
        ride(0.0)
        assertEquals(1, gps.subscriptionCount.value)
        state(RunState.DOWN)
        assertEquals(0, gps.subscriptionCount.value)
        following.cancel()
    }

    @Test
    fun `another run than that of the race is a question`() = runTest {
        val following = follow(known = left)
        ride(0.01)
        state(RunState.DOWN)
        assertEquals(listOf("OtherRun"), said)
        following.cancel()
    }

    @Test
    fun `far from every run the app asks`() = runTest {
        val following = follow()
        ride(0.005)
        state(RunState.DOWN)
        assertEquals(listOf("Which"), said)
        following.cancel()
    }

    @Test
    fun `a rider who was down before is not asked`() = runTest {
        val following = follow()
        state(RunState.DOWN)
        assertTrue(said.isEmpty())
        following.cancel()
    }

    @Test
    fun `a lost voice does not end the ride`() {
        val racing = connected { copy(race = race(), hub = hub(isMine = true), myId = "m:me", members = listOf(member("me", id = "m:me"))) }
        assertEquals(HostRide(race = true, RunState.NONE), racing.hostRide())
        assertNull(racing.copy(members = emptyList()).hostRide())
        assertEquals(HostRide(race = false), racing.copy(race = null).hostRide())
        assertEquals(HostRide(race = false), racing.copy(hub = hub(isMine = false)).hostRide())
    }
}
