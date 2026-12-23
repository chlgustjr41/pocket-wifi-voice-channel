package dev.wifivc.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.delay

/** Then a panel closes and the screen locks as always, because the phone may be in a pocket by now. */
internal const val LONGEST_WAIT_MS = 60_000L

/** True while the rider waits for something on the screen. Null where nothing closes or locks by itself. */
internal val LocalWaiting = compositionLocalOf<MutableState<Boolean>?> { null }

/** While this is on the screen, the panel around it stays open and the screen does not lock by itself. */
@Composable
internal fun Waits() {
    val waiting = LocalWaiting.current ?: return
    LaunchedEffect(waiting) {
        waiting.value = true
        try {
            delay(LONGEST_WAIT_MS)
        } finally {
            waiting.value = false
        }
    }
}
