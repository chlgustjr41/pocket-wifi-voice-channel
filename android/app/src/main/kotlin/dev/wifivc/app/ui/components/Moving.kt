package dev.wifivc.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/** A row and whether it is on its way in or out. */
internal class MovingRow<T>(val key: Any, val item: T, val visible: MutableTransitionState<Boolean>) {
    val isLeaving: Boolean get() = !visible.targetState
}

/** The rows of now, and at their old places those that are still folding away. */
internal fun <T> moved(before: List<MovingRow<T>>, items: List<T>, key: (T) -> Any): List<MovingRow<T>> {
    val old = before.associateBy { it.key }
    val rows = items.map { item ->
        val id = key(item)
        // A row that was leaving turns around.
        val visible = old[id]?.visible ?: MutableTransitionState(false)
        MovingRow(id, item, visible.apply { targetState = true })
    }.toMutableList()
    val now = rows.mapTo(HashSet()) { it.key }
    before.forEachIndexed { index, row ->
        if (row.key in now) return@forEachIndexed
        row.visible.targetState = false
        // Right behind the row that was above it.
        val above = before.subList(0, index).asReversed().firstNotNullOfOrNull { up -> rows.indexOfFirst { it.key == up.key }.takeIf { it >= 0 } }
        rows.add((above ?: -1) + 1, row)
    }
    return rows
}

/** A list whose rows open and fold smoothly when it changes. The keys must differ. */
@Composable
internal fun <T> MovingRows(items: List<T>, key: (T) -> Any, content: @Composable (T) -> Unit) {
    var rows by remember { mutableStateOf(items.map { MovingRow(key(it), it, MutableTransitionState(true)) }) }
    LaunchedEffect(items) { rows = moved(rows, items, key) }
    // What a row says is always new, also before the next list is ready.
    val fresh = items.associateBy(key)
    rows.forEach { row ->
        key(row.key) {
            AnimatedVisibility(row.visible, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { content(fresh[row.key] ?: row.item) }
            if (row.isLeaving && row.visible.isIdle) LaunchedEffect(row) { rows = rows - row }
        }
    }
}

/** Something that slides up when the next one takes its place, for example the title of a song. */
@Composable
internal fun <T> Rolling(value: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        value,
        modifier,
        transitionSpec = { slideInVertically { it / 2 } + fadeIn() togetherWith slideOutVertically { -it / 2 } + fadeOut() },
        label = "rolling",
    ) { content(it) }
}

/** The next page comes from the side where its tab is. [position] counts the tabs from the left. */
@Composable
internal fun <T> Sideways(page: T, position: (T) -> Int, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        page,
        modifier,
        transitionSpec = {
            val side = if (position(targetState) > position(initialState)) 1 else -1
            slideInHorizontally(tween(PAGE_MS)) { side * it / 5 } + fadeIn(tween(PAGE_MS)) togetherWith
                slideOutHorizontally(tween(PAGE_MS)) { -side * it / 5 } + fadeOut(tween(PAGE_MS / 2))
        },
        label = "page",
    ) { content(it) }
}

private const val PAGE_MS = 260
