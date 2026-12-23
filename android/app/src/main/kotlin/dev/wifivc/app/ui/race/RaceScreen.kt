package dev.wifivc.app.ui.race

import android.Manifest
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.may
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.slope.LengthUnit
import dev.wifivc.app.slope.SlopeEnd
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.SlopeState
import dev.wifivc.app.slope.metresOf
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.PlainRow
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.ride.openLocationSettings
import dev.wifivc.app.ui.ride.rememberLocationQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.model.Race
import java.util.Locale

/** The slope and the race, for the host. The buttons are big, because the host stands on the slope. */
@Composable
fun RaceScreen(onBack: () -> Unit, model: RaceViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    var asked by rememberSaveable { mutableStateOf(SlopeEnd.Start) }
    val askLocation = rememberLocationQuestion { if (context.may(Manifest.permission.ACCESS_FINE_LOCATION)) model.measure(asked) }
    val actions = RaceActions(
        measure = { end ->
            asked = end
            if (context.may(Manifest.permission.ACCESS_FINE_LOCATION)) model.measure(end) else askLocation()
        },
        cancel = model::cancel,
        openLocation = context::openLocationSettings,
        save = model::save,
        remove = model::remove,
        start = { model.start(it, korean) },
        stop = model::stop,
    )
    ui?.let { RaceContent(it, actions, onBack) }
}

internal class RaceActions(
    val measure: (SlopeEnd) -> Unit,
    val cancel: () -> Unit,
    val openLocation: () -> Unit,
    val save: (Slope) -> Unit,
    val remove: (Slope) -> Unit,
    val start: (Slope?) -> Unit,
    val stop: () -> Unit,
)

@Composable
internal fun RaceContent(ui: RaceUi, actions: RaceActions, onBack: () -> Unit) {
    // Without any slope, adding one is the first thing to do. A measurement goes on while the host looks around.
    var wantsNew by rememberSaveable { mutableStateOf(false) }
    val adding = wantsNew || ui.slope != SlopeState()
    Screen(stringResource(R.string.race_title), onBack) {
        RaceBox(ui.race, ui.slopes, ui.mayStart, actions.start, actions.stop, onManage = null)
        if (ui.race != null) return@Screen
        if (ui.slopes.isNotEmpty()) {
            Group(title = stringResource(R.string.race_slopes)) { ui.slopes.forEach { SavedSlope(it, actions.remove) } }
        }
        if (adding) {
            NewSlope(ui.slope, actions, onSaved = { wantsNew = false })
        } else {
            GloveButton(stringResource(R.string.race_add), R.drawable.ic_plus, { wantsNew = true }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SavedSlope(slope: Slope, onRemove: (Slope) -> Unit) {
    PlainRow {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(slope.name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(stringResource(R.string.race_metres, slope.metres))
            }
            BareButton(stringResource(R.string.race_remove, slope.name), R.drawable.ic_trash, { onRemove(slope) }, height = Sizes.indoorTouch)
        }
    }
}

/** The name and the length: from a slope map in the unit of the map, or measured here. */
@Composable
private fun NewSlope(slope: SlopeState, actions: RaceActions, onSaved: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(LengthUnit.Metre) }
    val metres = metresOf(typed, unit)
    val measured = slope.length
    LaunchedEffect(measured) {
        if (measured != null) {
            typed = measured.metres.toString()
            unit = LengthUnit.Metre
        }
    }
    Card(title = stringResource(R.string.race_add)) {
        Field(
            stringResource(R.string.race_name),
            name,
            { name = it.take(NAME_CHARS) },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        Field(
            stringResource(R.string.race_course),
            typed,
            { typed = it },
            hint = when {
                typed.isBlank() -> stringResource(R.string.race_by_hand_hint)
                metres == null -> null
                measured?.metres == metres -> stringResource(R.string.race_error, measured.errorM)
                else -> "= " + stringResource(R.string.race_metres, metres)
            },
            error = if (typed.isNotBlank() && metres == null) stringResource(R.string.race_range) else null,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        )
        Segments(LengthUnit.entries.map { it to it.symbol }, unit, { unit = it })
        GloveButton(
            stringResource(R.string.race_save),
            R.drawable.ic_check,
            {
                if (metres != null) actions.save(Slope(name.trim(), metres))
                onSaved()
            },
            Modifier.fillMaxWidth(),
            LocalPalette.current.main,
            enabled = metres != null && name.isNotBlank(),
        )
    }
    Text(stringResource(R.string.race_measure), style = Type.title)
    Measure(slope, actions)
}

@Composable
private fun Measure(slope: SlopeState, actions: RaceActions) {
    val palette = LocalPalette.current
    val now = slope.measuring
    if (now != null) {
        Card(paint = palette.main) {
            val text = when {
                now.moving -> stringResource(R.string.race_stand_still)
                now.secondsLeft != null -> stringResource(R.string.race_stand_seconds, now.secondsLeft)
                else -> stringResource(R.string.race_waiting)
            }
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.name)
            if (now.errorM != null && now.errorM < SENSELESS_M) Text(stringResource(R.string.race_error, now.errorM))
        }
        GloveButton(stringResource(R.string.cancel), R.drawable.ic_close, actions.cancel, Modifier.fillMaxWidth())
        return
    }
    slope.problem?.let {
        val text = when (it) {
            SlopeProblem.NoPermission -> R.string.race_no_permission
            SlopeProblem.LocationOff -> R.string.race_location_off
            SlopeProblem.NoSignal -> R.string.race_no_signal
            SlopeProblem.TooShort -> R.string.race_too_short
        }
        Notice(stringResource(text), palette.warn, R.drawable.ic_alert)
        if (it == SlopeProblem.LocationOff) GloveButton(stringResource(R.string.race_open_location), R.drawable.ic_settings, actions.openLocation, Modifier.fillMaxWidth())
    }
    val hasStart = slope.start != null
    Text(stringResource(if (hasStart && slope.length == null) R.string.race_measure_next else R.string.race_measure_how))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        val half = Modifier.weight(1f).fillMaxHeight()
        val next = hasStart && slope.length == null
        GloveButton(stringResource(R.string.race_at_start), if (hasStart) R.drawable.ic_check else R.drawable.ic_ride, { actions.measure(SlopeEnd.Start) }, half, if (next) palette.plain else palette.main, Sizes.mainTouch)
        GloveButton(stringResource(R.string.race_at_finish), if (slope.length != null) R.drawable.ic_check else R.drawable.ic_flag, { actions.measure(SlopeEnd.Finish) }, half, if (next) palette.main else palette.plain, Sizes.mainTouch, enabled = hasStart)
    }
}

/**
 * Before a race the host starts one here and says on which slope. During the race it is
 * the ranking for everybody. [onManage] is null where the slopes are on the same page.
 */
@Composable
internal fun RaceBox(race: Race?, slopes: List<Slope>, mayStart: Boolean, onStart: (Slope?) -> Unit, onStop: () -> Unit, onManage: (() -> Unit)?) {
    val palette = LocalPalette.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val wide = Modifier.fillMaxWidth()
    if (race != null) {
        val about = listOfNotNull(race.slope, race.courseM?.let { stringResource(R.string.race_metres, it.toInt()) })
        Card(title = (listOf(stringResource(R.string.race_title)) + about).joinToString(" · ")) { Ranking(race) }
        if (mayStart) StopRace(onStop)
        return
    }
    if (!mayStart) return
    if (!choosing) {
        GloveButton(stringResource(R.string.race_start), R.drawable.ic_flag, { choosing = true }, wide, palette.host)
        return
    }
    val start = { slope: Slope? ->
        choosing = false
        onStart(slope)
    }
    Text(stringResource(R.string.race_which), style = Type.title)
    slopes.forEach { slope ->
        GloveButton(slope.name + "  " + stringResource(R.string.race_metres, slope.metres), R.drawable.ic_flag, { start(slope) }, wide, palette.host)
    }
    GloveButton(stringResource(R.string.race_no_slope), R.drawable.ic_flag, { start(null) }, wide)
    if (onManage != null) GloveButton(stringResource(R.string.race_edit), R.drawable.ic_ruler, onManage, wide)
}

/** The best time of each rider, the fastest first. */
@Composable
internal fun Ranking(race: Race) {
    if (race.ranking.isEmpty()) Text(stringResource(R.string.race_no_times))
    race.ranking.forEachIndexed { index, best ->
        val speed = best.kmh?.let { "  " + stringResource(R.string.race_about_kmh, it.toInt()) }.orEmpty()
        Fact("${index + 1}. ${best.name}", raceTime(best.bestMs.toLong()) + speed)
    }
}

/** Asks once more, because the times are gone after that. */
@Composable
internal fun StopRace(onStop: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        ConfirmCard(stringResource(R.string.race_stop_ask), stringResource(R.string.race_stop), onYes = onStop, onNo = { asking = false })
    } else {
        GloveButton(stringResource(R.string.race_stop), R.drawable.ic_flag, { asking = true }, Modifier.fillMaxWidth(), LocalPalette.current.host)
    }
}

/** For example "1:02.4", like in the chat. */
internal fun raceTime(ms: Long): String = "%d:%02d.%d".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

private const val SENSELESS_M = 1000

/** The hub cuts longer names. */
private const val NAME_CHARS = 40
