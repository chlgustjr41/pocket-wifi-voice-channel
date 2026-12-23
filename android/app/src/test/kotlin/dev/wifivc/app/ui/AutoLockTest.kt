package dev.wifivc.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.wifivc.app.ui.components.LONGEST_WAIT_MS
import dev.wifivc.app.ui.components.Waits
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutoLockTest {
    private class FakeScreen : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    @get:Rule
    val rule = createComposeRule()

    private val screen = FakeScreen()
    private var locks = 0

    private fun show(content: @Composable () -> Unit = {}) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides screen) {
                AutoLock(active = true, seconds = 20, onLock = { locks++ }) { content() }
            }
        }
    }

    @Test
    fun `it locks after the time`() {
        show()
        rule.mainClock.advanceTimeBy(19_000)
        assertEquals(0, locks)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(1, locks)
    }

    @Test
    fun `it waits with the rider, but not forever`() {
        show { Waits() }
        rule.mainClock.advanceTimeBy(LONGEST_WAIT_MS)
        assertEquals(0, locks)
        rule.mainClock.advanceTimeBy(21_000)
        assertEquals(1, locks)
    }

    @Test
    fun `a question of Android gets its answer first`() {
        show()
        screen.lifecycle.currentState = Lifecycle.State.STARTED
        rule.mainClock.advanceTimeBy(60_000)
        assertEquals(0, locks)
        screen.lifecycle.currentState = Lifecycle.State.RESUMED
        rule.mainClock.advanceTimeBy(19_000)
        assertEquals(0, locks)
        rule.mainClock.advanceTimeBy(2_000)
        assertEquals(1, locks)
    }

    @Test
    fun `it locks while the screen is off`() {
        show()
        screen.lifecycle.currentState = Lifecycle.State.CREATED
        rule.mainClock.advanceTimeBy(21_000)
        assertEquals(1, locks)
    }
}
