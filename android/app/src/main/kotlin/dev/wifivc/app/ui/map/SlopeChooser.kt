package dev.wifivc.app.ui.map

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.may
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.slope.FinderState
import dev.wifivc.app.slope.LengthUnit
import dev.wifivc.app.slope.NearRun
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.SlopeQuestion
import dev.wifivc.app.slope.metresOf
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.components.Waits
import dev.wifivc.app.ui.ride.openLocationSettings
import dev.wifivc.app.ui.ride.rememberLocationQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

internal class ChooserActions(
    /** The GPS finds the slope on the way down. */
    val recognize: () -> Unit,
    /** The host knows it. Null: a race without a length. */
    val use: (Slope?) -> Unit,
    val locate: () -> Unit,
    val openLocation: () -> Unit,
    val openMap: () -> Unit,
)

/** On which slope is the race? For a new race, and to correct the slope of the one that is on. */
@Composable
internal fun SlopeChooser(go: (Place) -> Unit, onDone: () -> Unit, model: SlopeViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    val recognize = {
        model.recognize(korean)
        onDone()
    }
    val ask = rememberLocationQuestion { if (context.may(Manifest.permission.ACCESS_FINE_LOCATION)) recognize() else model.locate() }
    val actions = ChooserActions(
        recognize = {
            when {
                !context.may(Manifest.permission.ACCESS_FINE_LOCATION) -> ask()
                // Shows what is wrong, and the list stays open.
                model.cannotLocate() -> model.locate()
                else -> recognize()
            }
        },
        use = {
            model.race(it, korean)
            onDone()
        },
        locate = rememberLocate(model),
        openLocation = context::openLocationSettings,
        openMap = { go(Place.Map) },
    )
    ui?.let { ChooserContent(it, actions) }
}

@Composable
internal fun ChooserContent(ui: SlopeUi, actions: ChooserActions) {
    val palette = LocalPalette.current
    val wide = Modifier.fillMaxWidth()
    var typing by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.race_which), style = Type.title)
    val resort = ui.resort
    if (resort == null) {
        GloveButton(stringResource(R.string.slope_choose_resort), R.drawable.ic_map, actions.openMap, wide, palette.host)
    } else {
        GloveButton(stringResource(R.string.slope_recognize), R.drawable.ic_place, actions.recognize, wide, palette.host)
        Hint(stringResource(R.string.slope_recognize_hint, resort.name))
        Near(ui, actions)
        GloveButton(stringResource(R.string.slope_from_map), R.drawable.ic_map, actions.openMap, wide)
    }
    ui.slopes.forEach { slope -> SlopeButton(slope, null) { actions.use(slope) } }
    if (typing) TypedSlope(actions.use) else GloveButton(stringResource(R.string.slope_type), R.drawable.ic_ruler, { typing = true }, wide)
    if (ui.race == null) GloveButton(stringResource(R.string.race_no_slope), R.drawable.ic_flag, { actions.use(null) }, wide)
}

/** The runs that begin near the phone, because a race starts at the top. */
internal fun List<NearRun>.beginning(): List<NearRun> = sortedBy { it.toTop }.filter { it.toTop <= BEGINS_NEAR_M }.take(MOST_NEAR)

@Composable
private fun Near(ui: SlopeUi, actions: ChooserActions) {
    val here = ui.here
    val near = ui.near.beginning()
    when {
        here.problem != null -> {
            val off = here.problem == SlopeProblem.LocationOff
            Notice(stringResource(if (off) R.string.race_location_off else R.string.map_no_permission), LocalPalette.current.warn, R.drawable.ic_alert)
            if (off) GloveButton(stringResource(R.string.race_open_location), R.drawable.ic_settings, actions.openLocation, Modifier.fillMaxWidth())
        }
        !here.on -> GloveButton(stringResource(R.string.slope_show_near), R.drawable.ic_search, actions.locate, Modifier.fillMaxWidth())
        here.fix == null -> {
            Waits()
            Hint(stringResource(R.string.race_waiting))
        }
        near.isEmpty() -> Hint(stringResource(R.string.slope_none_near))
        else -> {
            Text(stringResource(R.string.slope_near), style = Type.strong)
            near.forEach { (run, _, toTop) -> SlopeButton(run.slope, stringResource(R.string.map_to_top, distance(toTop))) { actions.use(run.slope) } }
        }
    }
}

@Composable
private fun SlopeButton(slope: Slope, hint: String?, onClick: () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Sizes.gap / 4)) {
        GloveButton(slope.name + "  " + stringResource(R.string.race_metres, slope.metres), R.drawable.ic_flag, onClick, Modifier.fillMaxWidth())
        if (hint != null) Hint(hint)
    }

/** For a slope that is on no map. It counts for this race only. */
@Composable
private fun TypedSlope(onUse: (Slope) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var typed by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(LengthUnit.Metre) }
    val metres = metresOf(typed, unit)
    Card(title = stringResource(R.string.slope_type)) {
        Field(
            stringResource(R.string.race_name),
            name,
            { name = it.take(SLOPE_NAME_CHARS) },
            keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
        )
        LengthField(typed, unit, { typed = it }, { unit = it })
        GloveButton(
            stringResource(R.string.slope_use),
            R.drawable.ic_check,
            { if (metres != null) onUse(Slope(name.trim(), metres)) },
            Modifier.fillMaxWidth(),
            LocalPalette.current.host,
            enabled = metres != null && name.isNotBlank(),
        )
    }
}

/** A length in the unit of the slope map. */
@Composable
internal fun LengthField(typed: String, unit: LengthUnit, onType: (String) -> Unit, onUnit: (LengthUnit) -> Unit) {
    val metres = metresOf(typed, unit)
    Field(
        stringResource(R.string.race_course),
        typed,
        onType,
        hint = if (metres != null && unit != LengthUnit.Metre) "= " + stringResource(R.string.race_metres, metres) else null,
        error = if (typed.isNotBlank() && metres == null) stringResource(R.string.race_range) else null,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    )
    Segments(LengthUnit.entries.map { it to it.symbol }, unit, onUnit)
}

internal class FinderActions(val answer: (Run, metres: Int) -> Unit, val changeRun: (Run) -> Unit, val dismiss: () -> Unit)

/** What the GPS does for this race, and what it has to ask. Only for the host. */
@Composable
internal fun SlopeNews(onChoose: () -> Unit, model: SlopeViewModel = hiltViewModel()) {
    val state by model.finding.collectAsStateWithLifecycle()
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    SlopeNewsContent(state, FinderActions(model::answer, { model.changeRun(it, korean) }, model::dismiss), onChoose)
}

@Composable
internal fun SlopeNewsContent(state: FinderState, actions: FinderActions, onChoose: () -> Unit) {
    val wide = Modifier.fillMaxWidth()
    val host = LocalPalette.current.host
    when (val question = state.question) {
        null -> if (state.on) Hint(stringResource(R.string.slope_finding))
        is SlopeQuestion.Which -> Card(title = stringResource(R.string.slope_ask_which)) {
            question.runs.forEach { run ->
                GloveButton(run.name + "  " + stringResource(R.string.race_metres, run.metres), R.drawable.ic_flag, { actions.answer(run, run.metres) }, wide, host)
            }
            GloveButton(stringResource(R.string.slope_other), R.drawable.ic_map, onChoose, wide)
            GloveButton(stringResource(R.string.slope_later), R.drawable.ic_close, actions.dismiss, wide)
        }
        is SlopeQuestion.OtherRun -> Card(title = stringResource(R.string.slope_ask_other, question.run.name)) {
            Hint(stringResource(R.string.slope_ask_other_hint))
            GloveButton(stringResource(R.string.slope_new_ranking), R.drawable.ic_flag, { actions.changeRun(question.run) }, wide, host)
            GloveButton(stringResource(R.string.slope_keep), R.drawable.ic_close, actions.dismiss, wide)
        }
        is SlopeQuestion.Length -> Card(title = stringResource(R.string.slope_ask_length, question.run.name)) {
            GloveButton(stringResource(R.string.slope_length_all, question.run.metres), R.drawable.ic_check, actions.dismiss, wide, host)
            GloveButton(stringResource(R.string.slope_length_rode, question.rodeM), R.drawable.ic_ruler, { actions.answer(question.run, question.rodeM) }, wide)
        }
    }
}

/** The hub cuts longer names. */
internal const val SLOPE_NAME_CHARS = 40
private const val BEGINS_NEAR_M = 500
private const val MOST_NEAR = 3
