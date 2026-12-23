package dev.wifivc.app.ui.race

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.ui.chat.clockTime
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.IconButton
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.components.Sideways
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.engine.model.Race
import java.text.DateFormat
import java.util.Locale

/** What can be done with leaderboards. All except [save] are only for the host. */
internal class BoardActions(
    /** Asks for the slope, for a new race or for the one that is on. */
    val chooser: @Composable (onDone: () -> Unit) -> Unit,
    /** What the GPS says about the slope. */
    val news: @Composable (onChoose: () -> Unit) -> Unit,
    val stop: () -> Unit,
    /** An empty ranking for the same race. */
    val reset: () -> Unit,
    /** Deletes one of the earlier leaderboards for everybody. */
    val delete: (id: ULong) -> Unit,
    /** Keeps it on this phone. */
    val save: (Race, title: String) -> Unit,
)

private enum class Page { Best, Runs, Earlier }

private enum class Question { Reset, Save, Stop, Slope }

/** The race that is on: its ranking, all runs, and the leaderboards before it. */
@Composable
internal fun RaceNow(race: Race, earlier: List<Race>, isHost: Boolean, actions: BoardActions) {
    var page by rememberSaveable { mutableStateOf(Page.Best) }
    var question by rememberSaveable { mutableStateOf<Question?>(null) }
    val done = { question = null }
    if (isHost) actions.news { question = Question.Slope }
    if (question == Question.Slope) {
        actions.chooser(done)
        GloveButton(stringResource(R.string.cancel), R.drawable.ic_close, done, Modifier.fillMaxWidth())
        return
    }
    val pages = listOf(
        Page.Best to stringResource(R.string.race_page_best),
        Page.Runs to stringResource(R.string.race_page_runs),
        Page.Earlier to stringResource(R.string.race_page_earlier),
    )
    Segments(pages, page, { page = it }, role = Role.Tab)
    Sideways(page, { it.ordinal }, Modifier.fillMaxWidth()) { shown ->
        when (shown) {
            Page.Best -> Ranking(race)
            Page.Runs -> Runs(race)
            Page.Earlier -> if (earlier.isEmpty()) Hint(stringResource(R.string.race_none_earlier)) else Earlier(earlier, isHost, actions)
        }
    }
    if (page == Page.Earlier) return
    when (question) {
        Question.Reset -> ConfirmCard(
            stringResource(R.string.race_reset_ask),
            stringResource(R.string.race_reset),
            onYes = {
                done()
                actions.reset()
            },
            onNo = done,
        )
        // The times stay under "Earlier", but the riders have to begin again.
        Question.Stop -> ConfirmCard(
            stringResource(R.string.race_stop_ask),
            stringResource(R.string.race_stop),
            onYes = {
                done()
                actions.stop()
            },
            onNo = done,
        )
        Question.Save -> SaveBoard(race, actions.save, done)
        null, Question.Slope -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            val one = Modifier.weight(1f).fillMaxHeight()
            val hasTimes = race.tries.isNotEmpty()
            if (isHost) IconButton(stringResource(R.string.race_reset), R.drawable.ic_reload, { question = Question.Reset }, one, enabled = hasTimes)
            IconButton(stringResource(R.string.race_keep), R.drawable.ic_download, { question = Question.Save }, one, enabled = hasTimes)
            if (isHost) IconButton(stringResource(R.string.race_end), R.drawable.ic_flag, { question = Question.Stop }, one, LocalPalette.current.host)
        }
    }
    // The least important, so it is the first that needs scrolling.
    val about = race.about()
    if (isHost) {
        GloveButton(about.ifEmpty { stringResource(R.string.slope_set) }, R.drawable.ic_ruler, { question = Question.Slope }, Modifier.fillMaxWidth())
    } else if (about.isNotEmpty()) {
        Hint(about)
    }
    if (isHost) Hint(stringResource(R.string.race_record_hint))
}

/** The leaderboards that were reset or ended today. Each one opens in place. */
@Composable
internal fun Earlier(races: List<Race>, isHost: Boolean, actions: BoardActions) {
    Group {
        races.forEach { race ->
            key(race.id) { FoldRow(race.shortTitle(), R.drawable.ic_flag, race.winner()) { EarlierBoard(race, isHost, actions) } }
        }
    }
}

@Composable
private fun EarlierBoard(race: Race, isHost: Boolean, actions: BoardActions) {
    var saving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Board(race)
    when {
        saving -> SaveBoard(race, actions.save) { saving = false }
        deleting -> DeleteBoard({ actions.delete(race.id) }) { deleting = false }
        else -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            val one = Modifier.weight(1f).fillMaxHeight()
            IconButton(stringResource(R.string.race_keep), R.drawable.ic_download, { saving = true }, one)
            if (isHost) IconButton(stringResource(R.string.race_delete), R.drawable.ic_trash, { deleting = true }, one)
        }
    }
}

@Composable
internal fun DeleteBoard(onYes: () -> Unit, onNo: () -> Unit) =
    ConfirmCard(stringResource(R.string.race_delete_ask), stringResource(R.string.race_delete), onYes, onNo)

/** The ranking, and every run on a second page. */
@Composable
internal fun Board(race: Race) {
    var runs by rememberSaveable { mutableStateOf(false) }
    Segments(listOf(false to stringResource(R.string.race_page_best), true to stringResource(R.string.race_page_runs)), runs, { runs = it }, role = Role.Tab)
    Sideways(runs, { if (it) 1 else 0 }, Modifier.fillMaxWidth()) { if (it) Runs(race) else Ranking(race) }
}

/** The best time of each rider, the fastest first. */
@Composable
internal fun Ranking(race: Race) {
    if (race.ranking.isEmpty()) return Text(stringResource(R.string.race_no_times))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        race.ranking.forEachIndexed { index, best -> Fact("${index + 1}. ${best.name}", timeAndSpeed(best.bestMs, best.kmh)) }
    }
}

/** Every run, the newest first. */
@Composable
private fun Runs(race: Race) {
    if (race.tries.isEmpty()) return Text(stringResource(R.string.race_no_times))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        race.tries.asReversed().forEach { run -> Fact(clockTime(run.at.toLong()) + "  " + run.name, timeAndSpeed(run.ms, run.kmh)) }
    }
}

@Composable
private fun timeAndSpeed(ms: ULong, kmh: UInt?): String =
    raceTime(ms.toLong()) + kmh?.let { "  " + stringResource(R.string.race_about_kmh, it.toInt()) }.orEmpty()

/** The title is ready, so that one touch is enough. */
@Composable
private fun SaveBoard(race: Race, onSave: (Race, String) -> Unit, onDone: () -> Unit) {
    val ready = race.longTitle()
    var title by rememberSaveable { mutableStateOf(ready) }
    Card {
        Field(
            stringResource(R.string.race_board_title),
            title,
            { title = it.take(TITLE_CHARS) },
            hint = stringResource(R.string.race_keep_where),
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        )
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            val half = Modifier.weight(1f).fillMaxHeight()
            GloveButton(stringResource(R.string.cancel), null, onDone, half)
            GloveButton(
                stringResource(R.string.race_keep),
                null,
                {
                    onSave(race, title.trim())
                    onDone()
                },
                half,
                LocalPalette.current.main,
                Sizes.touch,
                enabled = title.isNotBlank(),
            )
        }
    }
}

/** The slope and its length, as far as they are known. */
@Composable
internal fun Race.about(): String = listOfNotNull(slope, courseM?.let { stringResource(R.string.race_metres, it.toInt()) }).joinToString(" · ")

/** For example "14:05 · Powder". */
private fun Race.shortTitle() = listOfNotNull(clockTime(id.toLong()), slope).joinToString(" · ")

private fun Race.winner(): String? = ranking.firstOrNull()?.let { "1. ${it.name}  ${raceTime(it.bestMs.toLong())}" }

@Composable
private fun Race.longTitle(): String = listOfNotNull(slope, dayAndTime(id.toLong(), LocalConfiguration.current.locales[0])).joinToString(" · ")

/** For example "Dec 22, 2026, 2:05 PM". */
internal fun dayAndTime(at: Long, locale: Locale): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(at)

/** For example "1:02.4", like in the chat. */
internal fun raceTime(ms: Long): String = "%d:%02d.%d".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

private const val TITLE_CHARS = 60
