package dev.wifivc.app.ui.map

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.may
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.slope.Level
import dev.wifivc.app.slope.NearRun
import dev.wifivc.app.slope.Resort
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Corner
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.LinkRow
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.components.painted
import dev.wifivc.app.ui.ride.openLocationSettings
import dev.wifivc.app.ui.ride.rememberLocationQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

internal class MapActions(
    val choose: (resort: String) -> Unit,
    /** Shows where the phone is. Asks for the permission when it is needed. */
    val locate: () -> Unit,
    val stopLocating: () -> Unit,
    val openLocation: () -> Unit,
    /** Starts a race on this slope, or changes the slope of the race that is on. */
    val race: (Slope) -> Unit,
    /** Opens the editor for this run, or for the resorts. */
    val edit: (resort: String?, run: String?) -> Unit,
    /** The ground behind the runs, or only the lines. */
    val showPicture: (Boolean) -> Unit,
)

@Composable
fun MapScreen(go: (Place) -> Unit, onRace: () -> Unit, model: SlopeViewModel = hiltViewModel(), editor: EditorViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    val actions = MapActions(
        choose = model::choose,
        locate = rememberLocate(model),
        stopLocating = model::stopLocating,
        openLocation = context::openLocationSettings,
        race = {
            model.race(it, korean)
            onRace()
        },
        edit = { resort, run ->
            editor.open(resort, run)
            go(Place.Resorts)
        },
        showPicture = model::showPicture,
    )
    ui?.let { MapContent(it, actions) }
}

/** Only a touch may ask for the exact location. */
@Composable
internal fun rememberLocate(model: SlopeViewModel): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLocationQuestion(model::locate)
    return { if (context.may(Manifest.permission.ACCESS_FINE_LOCATION)) model.locate() else ask() }
}

/** The runs of the resort from above and as a list. With the GPS on, the nearest come first. */
@Composable
internal fun MapContent(ui: SlopeUi, actions: MapActions) {
    val resort = ui.resort
    var choosing by rememberSaveable { mutableStateOf(false) }
    Screen(stringResource(R.string.map_title), onBack = null, scrolls = resort == null || choosing) {
        if (resort == null || choosing) {
            BackHandler(choosing) { choosing = false }
            ResortList(ui, { id ->
                choosing = false
                actions.choose(id)
            }, actions)
        } else {
            ResortMap(ui, resort, actions, onOther = { choosing = true }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ResortList(ui: SlopeUi, onChoose: (String) -> Unit, actions: MapActions) {
    val palette = LocalPalette.current
    Hint(stringResource(R.string.map_which_resort))
    if (ui.resorts.all.isNotEmpty()) {
        Group {
            ui.resorts.all.forEach { resort ->
                LinkRow(
                    resort.name,
                    R.drawable.ic_map,
                    { onChoose(resort.id) },
                    value = listOf(resort.region, stringResource(R.string.map_runs, resort.runs.size)).filter { it.isNotBlank() }.joinToString(" · "),
                    paint = if (resort.id == ui.resort?.id) palette.main else palette.card,
                )
            }
        }
    }
    GloveButton(stringResource(R.string.map_edit_resorts), R.drawable.ic_settings, { actions.edit(null, null) }, Modifier.fillMaxWidth())
}

@Composable
private fun ResortMap(ui: SlopeUi, resort: Resort, actions: MapActions, onOther: () -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    var chosenId by rememberSaveable(resort.id) { mutableStateOf<String?>(null) }
    var typed by rememberSaveable(resort.id) { mutableStateOf("") }
    val chosen = resort.runs.firstOrNull { it.id == chosenId }
    val view = remember { MapView() }
    BackHandler(chosen != null) { chosenId = null }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
        GloveButton(resort.name, R.drawable.ic_map, onOther, Modifier.weight(1f).fillMaxHeight())
        BareButton(
            stringResource(if (ui.here.on) R.string.map_hide_me else R.string.map_show_me),
            R.drawable.ic_place,
            if (ui.here.on) actions.stopLocating else actions.locate,
            Modifier.fillMaxHeight(),
            if (ui.here.on) palette.host else palette.plain,
        )
        BareButton(stringResource(R.string.map_edit_resort), R.drawable.ic_settings, { actions.edit(resort.id, null) }, Modifier.fillMaxHeight())
    }
    Whereabouts(ui, actions)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(MAP_SHARE).fillMaxWidth().painted(palette.screen).clipToBounds()) {
            SlopeMap(resort, chosen, ui.here.fix, ui.showPicture, view, stringResource(R.string.map_words, resort.name), { chosenId = it?.id })
            if (resort.picture != null) {
                BareButton(
                    stringResource(if (ui.showPicture) R.string.map_hide_picture else R.string.map_show_picture),
                    R.drawable.ic_layers,
                    { actions.showPicture(!ui.showPicture) },
                    Modifier.align(Alignment.BottomStart).padding(8.dp),
                    if (ui.showPicture) palette.main else palette.plain,
                    height = Sizes.indoorTouch,
                )
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), Arrangement.spacedBy(8.dp)) {
                BareButton(stringResource(R.string.map_closer), R.drawable.ic_plus, { view.zoomBy(ZOOM_STEP) }, height = Sizes.indoorTouch)
                BareButton(stringResource(R.string.map_farther), R.drawable.ic_minus, { view.zoomBy(1 / ZOOM_STEP) }, height = Sizes.indoorTouch)
            }
        }
        if (chosen != null) {
            RunCard(chosen, ui, { actions.race(chosen.slope) }, { actions.edit(resort.id, chosen.id) }, onClose = { chosenId = null })
        } else {
            Field(
                stringResource(R.string.map_search),
                typed,
                { typed = it },
                keyboard = KeyboardOptions(imeAction = ImeAction.Search),
                labelAbove = false,
            )
            RunList(ui.runs(typed), { chosenId = it.id }, Modifier.weight(1 - MAP_SHARE))
        }
    }
    Hint(stringResource(R.string.map_source), Modifier.padding(bottom = 4.dp))
}

/** A run of the list, with its distance when the place of the phone is known. */
internal data class ListedRun(val run: Run, val near: NearRun? = null)

/** The nearest first. Without a place, and for runs without a line, by name. */
internal fun SlopeUi.runs(typed: String): List<ListedRun> {
    val near = near.map { ListedRun(it.run, it) }
    val known = near.map { it.run.id }.toSet()
    val rest = resort?.runs.orEmpty().filter { it.id !in known }.map { ListedRun(it) }
    val words = typed.trim()
    return (near + rest).filter { it.run.name.contains(words, ignoreCase = true) }
}

/** What the GPS says, when there is something to say. */
@Composable
internal fun Whereabouts(ui: SlopeUi, actions: MapActions) {
    val palette = LocalPalette.current
    ui.here.problem?.let {
        Notice(stringResource(if (it == SlopeProblem.LocationOff) R.string.race_location_off else R.string.map_no_permission), palette.warn, R.drawable.ic_alert)
        if (it == SlopeProblem.LocationOff) GloveButton(stringResource(R.string.race_open_location), R.drawable.ic_settings, actions.openLocation, Modifier.fillMaxWidth())
        return
    }
    if (ui.here.on && ui.here.fix == null) Hint(stringResource(R.string.race_waiting))
    val other = ui.otherResort
    if (other != null) {
        GloveButton(stringResource(R.string.map_you_are_at, other.name), R.drawable.ic_place, { actions.choose(other.id) }, Modifier.fillMaxWidth(), palette.main)
    } else {
        val away = ui.near.firstOrNull()?.away
        if (away != null && away > FAR_AWAY_M) Hint(stringResource(R.string.map_far_away, distance(away)))
    }
}

@Composable
private fun RunList(runs: List<ListedRun>, onChoose: (Run) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    if (runs.isEmpty()) return Text(stringResource(R.string.map_no_runs), modifier)
    LazyColumn(modifier.fillMaxWidth().clip(Corner), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(runs, key = { it.run.id }) { (run, near) ->
            CompositionLocalProvider(LocalContentColor provides palette.card.text) {
                Row(
                    Modifier.fillMaxWidth().background(palette.card.area).gloveClick { onChoose(run) }.heightIn(min = Sizes.touch).padding(horizontal = 16.dp, vertical = 6.dp),
                    Arrangement.spacedBy(12.dp),
                    Alignment.CenterVertically,
                ) {
                    LevelDot(run.level)
                    Column(Modifier.weight(1f)) {
                        Text(run.name, style = Type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(listOf(run.level.title(), stringResource(R.string.race_metres, run.metres)).joinToString(" · "))
                    }
                    if (near != null) Text(if (near.away <= ON_IT_M) stringResource(R.string.map_here) else distance(near.away), style = Type.strong)
                }
            }
        }
    }
}

@Composable
internal fun LevelDot(level: Level) = Box(Modifier.size(16.dp).clip(Corner).background(level.color(LocalPalette.current)))

/** Everything about one run, and what can be done with it. */
@Composable
internal fun RunCard(run: Run, ui: SlopeUi, onRace: () -> Unit, onEdit: () -> Unit, onClose: () -> Unit) {
    val palette = LocalPalette.current
    val near = ui.near.firstOrNull { it.run.id == run.id }
    Card {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            LevelDot(run.level)
            Column(Modifier.weight(1f)) {
                Text(run.name, style = Type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Hint(run.level.title())
            }
            BareButton(stringResource(R.string.close), R.drawable.ic_close, onClose, height = Sizes.indoorTouch)
        }
        val drop = run.dropM?.let { stringResource(R.string.map_drop, it) }
        val steep = run.steepness?.let { stringResource(R.string.map_steep, it) }
        Text(listOfNotNull(stringResource(R.string.race_metres, run.metres), drop, steep).joinToString(" · "), style = Type.strong)
        if (near != null) Text(stringResource(R.string.map_to_top, distance(near.toTop)))
        if (!run.checked) Hint(stringResource(R.string.map_not_checked))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
            if (ui.mayRace) {
                GloveButton(stringResource(if (ui.race == null) R.string.map_race_here else R.string.map_use_for_race), R.drawable.ic_flag, onRace, Modifier.weight(1f).fillMaxHeight(), palette.host)
            }
            GloveButton(stringResource(R.string.map_edit), R.drawable.ic_settings, onEdit, (if (ui.mayRace) Modifier else Modifier.weight(1f)).fillMaxHeight())
        }
    }
}

@Composable
internal fun Level.title(): String = stringResource(
    when (this) {
        Level.Easy -> R.string.level_easy
        Level.Intermediate -> R.string.level_intermediate
        Level.Advanced -> R.string.level_advanced
        Level.Expert -> R.string.level_expert
        Level.Unknown -> R.string.level_unknown
    },
)

/** For example "40 m" or "3.2 km". The GPS does not know single metres. */
@Composable
internal fun distance(metres: Int): String =
    if (metres < KM) stringResource(R.string.race_metres, (metres + 5) / 10 * 10) else stringResource(R.string.map_km, metres / KM.toFloat())

private const val MAP_SHARE = 0.55f
private const val ZOOM_STEP = 1.6f
private const val KM = 1000
private const val ON_IT_M = 30
private const val FAR_AWAY_M = 3_000
