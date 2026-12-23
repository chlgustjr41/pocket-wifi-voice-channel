package dev.wifivc.app.ui.map

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.settings.Slope
import dev.wifivc.app.slope.Fix
import dev.wifivc.app.slope.LengthUnit
import dev.wifivc.app.slope.Level
import dev.wifivc.app.slope.Point
import dev.wifivc.app.slope.Resort
import dev.wifivc.app.slope.Run
import dev.wifivc.app.slope.SlopeProblem
import dev.wifivc.app.slope.metresOf
import dev.wifivc.app.slope.middle
import dev.wifivc.app.slope.slopeLength
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.LinkRow
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.PlainRow
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Stepper
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.gloveClick
import dev.wifivc.app.ui.ride.openLocationSettings
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the editor shows. Without a [resort] it is the list, and an empty id is a new one. */
data class EditorPage(val resort: String? = null, val run: String? = null)

@HiltViewModel
class EditorViewModel @Inject constructor() : ViewModel() {
    private val _page = MutableStateFlow(EditorPage())
    private var first = EditorPage()
    val page: StateFlow<EditorPage> = _page

    /** From another screen. The way back leads there. */
    fun open(resort: String?, run: String?) {
        first = EditorPage(resort, run)
        _page.value = first
    }

    fun go(page: EditorPage) {
        _page.value = page
    }

    /** False when the editor is over. */
    fun back(): Boolean {
        val now = _page.value
        if (now == first) return false
        _page.value = if (now.run != null) now.copy(run = null) else EditorPage()
        return true
    }
}

internal class EditorActions(
    val go: (EditorPage) -> Unit,
    val back: () -> Unit,
    val saveResort: (id: String?, name: String, region: String, Point) -> Unit,
    val removeResort: (String) -> Unit,
    val restore: (String) -> Unit,
    val restoreRemoved: () -> Unit,
    val saveRun: (resort: String, Run) -> Unit,
    val removeRun: (resort: String, run: String) -> Unit,
    val removeSlope: (Slope) -> Unit,
    val locate: () -> Unit,
    val openLocation: () -> Unit,
)

@Composable
fun ResortsScreen(onBack: () -> Unit, model: SlopeViewModel = hiltViewModel(), editor: EditorViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val page by editor.page.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // The next one who opens the editor begins with the list.
    DisposableEffect(editor) { onDispose { if (activity?.isChangingConfigurations != true) editor.open(null, null) } }
    val back = { if (!editor.back()) onBack() }
    BackHandler(onBack = back)
    val actions = EditorActions(
        editor::go,
        back,
        model::saveResort,
        model::removeResort,
        model::restore,
        model::restoreRemoved,
        model::saveRun,
        model::removeRun,
        model::removeSlope,
        rememberLocate(model),
        context::openLocationSettings,
    )
    ui?.let { EditorContent(it, page, actions) }
}

@Composable
internal fun EditorContent(ui: SlopeUi, page: EditorPage, actions: EditorActions) {
    val resort = ui.resorts.all.firstOrNull { it.id == page.resort }
    val run = resort?.runs?.firstOrNull { it.id == page.run }
    when {
        // Something can be deleted while it is open.
        page.resort == null || resort == null && page.resort.isNotEmpty() -> ResortsPage(ui, actions)
        resort != null && page.run != null -> Screen(run?.name ?: stringResource(R.string.resorts_add_run), actions.back) { RunForm(ui, resort, run, actions) }
        else -> Screen(resort?.name ?: stringResource(R.string.resorts_add), actions.back) { ResortForm(ui, resort, actions) }
    }
}

@Composable
private fun ResortsPage(ui: SlopeUi, actions: EditorActions) = Screen(stringResource(R.string.resorts_title), actions.back) {
    val wide = Modifier.fillMaxWidth()
    Hint(stringResource(R.string.resorts_what))
    if (ui.resorts.all.isNotEmpty()) {
        Group {
            ui.resorts.all.forEach { LinkRow(it.name, R.drawable.ic_map, { actions.go(EditorPage(it.id)) }, value = stringResource(R.string.map_runs, it.runs.size)) }
        }
    }
    if (ui.slopes.isNotEmpty()) {
        Group(title = stringResource(R.string.race_slopes)) {
            ui.slopes.forEach { slope -> OwnRow(slope.name, stringResource(R.string.race_metres, slope.metres), onOpen = null) { actions.removeSlope(slope) } }
        }
    }
    GloveButton(stringResource(R.string.resorts_add), R.drawable.ic_plus, { actions.go(EditorPage("")) }, wide)
    if (ui.resorts.hasRemoved) GloveButton(stringResource(R.string.resorts_bring_back), R.drawable.ic_reload, actions.restoreRemoved, wide)
}

@Composable
private fun ResortForm(ui: SlopeUi, resort: Resort?, actions: EditorActions) {
    var name by rememberSaveable(resort?.name) { mutableStateOf(resort?.name.orEmpty()) }
    var region by rememberSaveable(resort?.region) { mutableStateOf(resort?.region.orEmpty()) }
    val saved = resort?.center?.text().orEmpty()
    var place by rememberSaveable(saved) { mutableStateOf(saved) }
    val point = placeOf(place)
    val wide = Modifier.fillMaxWidth()
    Field(stringResource(R.string.resorts_name), name, { name = it.take(NAME_CHARS) }, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
    Field(stringResource(R.string.resorts_region), region, { region = it.take(NAME_CHARS) }, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
    Field(
        stringResource(R.string.resorts_place),
        place,
        { place = it },
        hint = stringResource(R.string.resorts_place_hint),
        error = if (place.isNotBlank() && point == null) stringResource(R.string.resorts_place_wrong) else null,
        placeholder = "39.26, -120.125",
        keyboard = KeyboardOptions(imeAction = ImeAction.Done),
    )
    HereButton(ui, stringResource(R.string.resorts_here), actions) { place = it.text() }
    GloveButton(
        stringResource(R.string.resorts_save),
        R.drawable.ic_check,
        {
            if (point != null) actions.saveResort(resort?.id, name.trim(), region.trim(), point)
            if (resort == null) actions.back()
        },
        wide,
        LocalPalette.current.main,
        enabled = point != null && name.isNotBlank() && (resort == null || name.trim() != resort.name || region.trim() != resort.region || place != saved),
    )
    if (resort == null) return
    val ownIds = ui.resorts.ownRuns[resort.id].orEmpty()
    val (own, given) = resort.runs.partition { it.id in ownIds }
    if (own.isNotEmpty()) {
        Group(title = stringResource(R.string.resorts_own_runs)) {
            own.forEach { run ->
                OwnRow(run.name, run.level.title() + " · " + stringResource(R.string.race_metres, run.metres), { actions.go(EditorPage(resort.id, run.id)) }) {
                    actions.removeRun(resort.id, run.id)
                }
            }
        }
    }
    Group(title = stringResource(R.string.map_runs, given.size)) {
        LinkRow(stringResource(R.string.resorts_add_run), R.drawable.ic_plus, { actions.go(EditorPage(resort.id, "")) })
        given.forEach { run ->
            LinkRow(run.name, R.drawable.ic_ride, { actions.go(EditorPage(resort.id, run.id)) }, value = run.level.title() + " · " + stringResource(R.string.race_metres, run.metres))
        }
    }
    if (resort.id in ui.resorts.changed) {
        Asking(stringResource(R.string.resorts_restore), R.drawable.ic_reload, stringResource(R.string.resorts_restore_ask, resort.name)) { actions.restore(resort.id) }
    }
    Asking(stringResource(R.string.resorts_delete), R.drawable.ic_trash, stringResource(R.string.resorts_delete_ask, resort.name)) {
        actions.back()
        actions.removeResort(resort.id)
    }
}

@Composable
private fun RunForm(ui: SlopeUi, resort: Resort, run: Run?, actions: EditorActions) {
    var name by rememberSaveable { mutableStateOf(run?.name.orEmpty()) }
    var level by rememberSaveable { mutableStateOf(run?.level ?: Level.Easy) }
    var typed by rememberSaveable { mutableStateOf(run?.metres?.toString().orEmpty()) }
    var unit by rememberSaveable { mutableStateOf(LengthUnit.Metre) }
    var drop by rememberSaveable { mutableStateOf(run?.dropM?.toString().orEmpty()) }
    var checked by rememberSaveable { mutableStateOf(run?.checked ?: false) }
    // Two places are enough for a rough line. A line from a map is better, so it stays.
    var top by rememberSaveable { mutableStateOf(run?.line?.firstOrNull()?.toDoubleArray()) }
    var bottom by rememberSaveable { mutableStateOf(run?.line?.lastOrNull()?.toDoubleArray()) }
    val hasMap = (run?.line?.size ?: 0) > 2
    val metres = metresOf(typed, unit)
    val dropM = drop.toIntOrNull()
    val wide = Modifier.fillMaxWidth()
    val measured = { (top to bottom).let { (a, b) -> if (a != null && b != null) slopeLength(a.spot(), b.spot())?.metres else null } }
    val fill = {
        val length = measured()
        if (typed.isBlank() && length != null) {
            typed = length.toString()
            unit = LengthUnit.Metre
        }
    }
    Field(stringResource(R.string.race_name), name, { name = it.take(SLOPE_NAME_CHARS) }, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
    val levels = Level.entries
    Stepper(
        stringResource(R.string.resorts_level),
        level.title(),
        { level = levels[level.ordinal - 1] },
        { level = levels[level.ordinal + 1] },
        canLess = level != levels.first(),
        canMore = level != levels.last(),
    )
    LengthField(typed, unit, {
        typed = it
        // Somebody who types a length has looked it up.
        checked = true
    }, { unit = it })
    SwitchRow(stringResource(R.string.resorts_checked), checked, { checked = it }, hint = stringResource(R.string.resorts_checked_hint))
    Field(
        stringResource(R.string.resorts_drop),
        drop,
        { text -> drop = text.filter { it in '0'..'9' }.take(DROP_DIGITS) },
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
    )
    if (hasMap) {
        Hint(stringResource(R.string.resorts_has_line))
    } else {
        Text(stringResource(R.string.resorts_ends), style = Type.title)
        Hint(stringResource(R.string.resorts_ends_hint))
        val done = stringResource(R.string.resorts_done)
        HereButton(ui, stringResource(R.string.resorts_top) + if (top != null) " $done" else "", actions) {
            top = it.array()
            fill()
        }
        HereButton(ui, stringResource(R.string.resorts_bottom) + if (bottom != null) " $done" else "", actions) {
            bottom = it.array()
            fill()
        }
    }
    GloveButton(
        stringResource(R.string.race_save),
        R.drawable.ic_check,
        {
            val line = if (hasMap) run?.line.orEmpty() else listOfNotNull(top?.toList(), bottom?.toList()).takeIf { it.size == 2 }.orEmpty()
            if (metres != null) actions.saveRun(resort.id, Run(run?.id.orEmpty(), name.trim(), level, metres, dropM, checked, line))
            actions.back()
        },
        wide,
        LocalPalette.current.main,
        enabled = metres != null && name.isNotBlank(),
    )
    if (run != null) {
        Asking(stringResource(R.string.resorts_delete_run), R.drawable.ic_trash, stringResource(R.string.resorts_delete_ask, run.name)) {
            actions.back()
            actions.removeRun(resort.id, run.id)
        }
    }
}

/** What the host has made. The can deletes it without opening it, and asks once more. */
@Composable
private fun OwnRow(name: String, value: String, onOpen: (() -> Unit)?, onDelete: () -> Unit) {
    var asking by rememberSaveable(name) { mutableStateOf(false) }
    if (asking) {
        ConfirmCard(
            stringResource(R.string.resorts_delete_ask, name),
            stringResource(R.string.race_delete),
            onYes = {
                asking = false
                onDelete()
            },
            onNo = { asking = false },
        )
        return
    }
    PlainRow {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val open = if (onOpen != null) Modifier.gloveClick(onClick = onOpen) else Modifier
            Column(Modifier.weight(1f).then(open).heightIn(min = Sizes.indoorTouch), Arrangement.Center) {
                Text(name, style = Type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Hint(value)
            }
            BareButton(stringResource(R.string.race_remove, name), R.drawable.ic_trash, { asking = true }, height = Sizes.indoorTouch)
        }
    }
}

/** Takes the place of the phone. The first touch turns the GPS on, and the second one takes the place. */
@Composable
private fun HereButton(ui: SlopeUi, text: String, actions: EditorActions, onPlace: (Point) -> Unit) {
    val here = ui.here
    val good = here.fix?.takeIf { it.errorM <= GOOD_ERROR_M }
    val off = here.problem == SlopeProblem.LocationOff
    if (here.problem != null) Notice(stringResource(if (off) R.string.race_location_off else R.string.map_no_permission), LocalPalette.current.warn, R.drawable.ic_alert)
    GloveButton(
        text,
        R.drawable.ic_place,
        {
            when {
                good != null -> onPlace(good.point())
                off -> actions.openLocation()
                else -> actions.locate()
            }
        },
        Modifier.fillMaxWidth(),
    )
    if (here.on) {
        Hint(
            when {
                good != null -> stringResource(R.string.race_error, good.errorM.toInt().coerceAtLeast(1))
                else -> stringResource(R.string.race_waiting)
            },
        )
    }
}

/** A button that asks once more. */
@Composable
private fun Asking(text: String, icon: Int, question: String, onYes: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        ConfirmCard(
            question,
            text,
            onYes = {
                asking = false
                onYes()
            },
            onNo = { asking = false },
        )
    } else {
        GloveButton(text, icon, { asking = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

/** Reads "39.26, -120.125", the way map apps copy it. Null when it is no place on the earth. */
internal fun placeOf(typed: String): Point? {
    val parts = typed.trim().trim('(', ')').split(',', ' ', ';').filter { it.isNotBlank() }
    if (parts.size != 2) return null
    val (latitude, longitude) = parts.map { it.toDoubleOrNull() ?: return null }
    return Point(latitude, longitude).takeIf { latitude in -90.0..90.0 && longitude in -180.0..180.0 }
}

internal fun Point.text(): String = "%.5f, %.5f".format(Locale.ROOT, latitude, longitude)

private fun Fix.point() = Point(latitude, longitude, altitude)

private fun Point.array() = listOfNotNull(latitude, longitude, up).toDoubleArray()

private fun DoubleArray.spot() = listOf(Fix(this[0], this[1], GOOD_ERROR_M, getOrNull(2))).middle()

private const val NAME_CHARS = 60
private const val DROP_DIGITS = 4
private const val GOOD_ERROR_M = 15.0
