package dev.wifivc.app.ui.race

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.may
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
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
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
        setLength = model::setLength,
        start = { model.start(korean) },
        stop = model::stop,
    )
    ui?.let { RaceContent(it, actions, onBack) }
}

internal class RaceActions(
    val measure: (SlopeEnd) -> Unit,
    val cancel: () -> Unit,
    val openLocation: () -> Unit,
    val setLength: (Int) -> Unit,
    val start: () -> Unit,
    val stop: () -> Unit,
)

@Composable
internal fun RaceContent(ui: RaceUi, actions: RaceActions, onBack: () -> Unit) {
    Screen(stringResource(R.string.race_title), onBack) {
        if (ui.race != null) {
            Card { Ranking(ui.race) }
            StopRace(actions.stop)
        } else {
            Length(ui, actions.setLength)
            Measure(ui.slope, actions)
            if (ui.slope.measuring == null) TypeLength(actions.setLength)
            if (ui.mayStart) MainButton(stringResource(R.string.race_start), R.drawable.ic_flag, actions.start, paint = LocalPalette.current.host)
        }
    }
}

@Composable
private fun Int.metres() = if (this == 0) stringResource(R.string.race_course_none) else stringResource(R.string.race_metres, this)

@Composable
private fun Length(ui: RaceUi, setLength: (Int) -> Unit) {
    Card {
        Text(stringResource(R.string.race_course), style = Type.strong)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
            Text(ui.courseM.metres(), Modifier.weight(1f), style = Type.talk)
            if (ui.courseM > 0) BareButton(stringResource(R.string.race_clear), R.drawable.ic_trash, { setLength(0) }, height = Sizes.indoorTouch)
        }
        val measured = ui.slope.length?.takeIf { it.metres == ui.courseM }
        Hint(if (measured != null) stringResource(R.string.race_error, measured.errorM) else stringResource(R.string.race_what_for))
    }
}

/** For the official length from a slope map, in the unit of the map. */
@Composable
private fun TypeLength(setLength: (Int) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf(LengthUnit.Metre) }
    val focus = LocalFocusManager.current
    val metres = metresOf(typed, unit)
    val save = {
        if (metres != null) {
            setLength(metres)
            typed = ""
            focus.clearFocus()
        }
    }
    Card(title = stringResource(R.string.race_by_hand)) {
        Segments(LengthUnit.entries.map { it to it.symbol }, unit, { unit = it })
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
            Field(
                stringResource(R.string.race_course),
                typed,
                { typed = it },
                Modifier.weight(1f),
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                actions = KeyboardActions(onDone = { save() }),
            )
            BareButton(stringResource(R.string.race_use), R.drawable.ic_check, save, paint = LocalPalette.current.main, height = Sizes.indoorTouch, enabled = metres != null)
        }
        Hint(
            when {
                typed.isBlank() -> stringResource(R.string.race_by_hand_hint)
                metres == null -> stringResource(R.string.race_range)
                else -> "= " + stringResource(R.string.race_metres, metres)
            },
        )
    }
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

/** The best time of each rider, the fastest first. */
@Composable
internal fun Ranking(race: Race) {
    if (race.ranking.isEmpty()) Text(stringResource(R.string.race_no_times))
    race.ranking.forEachIndexed { index, best ->
        val speed = best.kmh?.let { "  " + stringResource(R.string.race_kmh, it.toInt()) }.orEmpty()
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
