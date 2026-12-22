package dev.wifivc.app.ui.host

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.host.ScanState
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.ListStepper
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Stepper
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.HostStatus
import java.util.Locale

internal class HostActions(
    val start: () -> Unit,
    val stop: () -> Unit,
    val newPin: () -> Unit,
    val setPin: (String) -> Unit,
    val change: ((HostChoice) -> HostChoice) -> Unit,
    val addFolder: () -> Unit,
    val removeFolder: (String) -> Unit,
    val scanAgain: () -> Unit,
    val clearUploads: () -> Unit,
    val openPage: () -> Unit,
    val startRace: () -> Unit,
    val stopRace: () -> Unit,
    val setVolume: (Int) -> Unit,
)

@Composable
fun HostScreen(go: (Place) -> Unit, model: HostViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder -> folder?.let(model::addFolder) }
    val actions = HostActions(
        start = model::start,
        stop = model::stop,
        newPin = model::newPin,
        setPin = model::setPin,
        change = model::change,
        addFolder = { picker.launch(null) },
        removeFolder = model::removeFolder,
        scanAgain = model::scanAgain,
        clearUploads = model::clearUploads,
        openPage = { model.pageUrl()?.let { if (!context.openInBrowser(it)) model.noBrowser() } },
        // The rules go to everybody in the language of the host.
        startRace = { model.startRace(korean) },
        stopRace = model::stopRace,
        setVolume = model::setVolume,
    )
    ui?.let { HostContent(it, actions, go) }
}

private fun Context.openInBrowser(address: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

@Composable
internal fun HostContent(ui: HostUi, actions: HostActions, go: (Place) -> Unit) {
    Screen(stringResource(R.string.host_title), onBack = null) {
        val status = ui.status
        if (status != null) {
            RaceCard(ui, actions)
            ui.volume?.let { GroupVolume(it, actions.setVolume) }
        }
        GloveButton(stringResource(R.string.host_router), R.drawable.ic_router, { go(Place.Router) }, Modifier.fillMaxWidth(), LocalPalette.current.host)
        if (status == null) Off(ui, actions) else On(ui, status, actions)
        if (status != null && ui.canCapture) {
            Card(title = stringResource(R.string.music_app)) {
                Text(stringResource(R.string.music_app_why))
                GloveButton(stringResource(R.string.host_open_music), R.drawable.ic_music, { go(Place.Music) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
            }
        }
        Folders(ui, actions)
        if (status != null) Settings(ui.choice, actions)
    }
}

/** Starts and ends a race. The rules and all results are in the chat too. */
@Composable
private fun RaceCard(ui: HostUi, actions: HostActions) {
    Card(title = stringResource(R.string.race_title)) {
        val race = ui.race
        if (race == null) {
            Text(stringResource(R.string.race_what))
            val length = ui.choice.courseM
            ListStepper(
                stringResource(R.string.race_course),
                if (length == 0) stringResource(R.string.race_course_none) else stringResource(R.string.race_metres, length),
                COURSES,
                length,
                { value -> actions.change { it.copy(courseM = value) } },
            )
            Hint(stringResource(R.string.race_course_hint))
            MainButton(stringResource(R.string.race_start), R.drawable.ic_flag, actions.startRace, paint = LocalPalette.current.host)
        } else {
            if (race.ranking.isEmpty()) Text(stringResource(R.string.race_no_times))
            race.ranking.forEachIndexed { index, best ->
                val speed = best.kmh?.let { "  " + stringResource(R.string.race_kmh, it.toInt()) }.orEmpty()
                Fact("${index + 1}. ${best.name}", raceTime(best.bestMs.toLong()) + speed)
            }
            MainButton(stringResource(R.string.race_stop), R.drawable.ic_flag, actions.stopRace, paint = LocalPalette.current.host)
        }
    }
}

/** For example "1:02.4", like in the chat. */
internal fun raceTime(ms: Long): String = "%d:%02d.%d".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms / 100 % 10)

@Composable
private fun GroupVolume(percent: Int, onChange: (Int) -> Unit) {
    Card {
        Stepper(
            stringResource(R.string.music_group_volume),
            stringResource(R.string.percent, percent),
            onLess = { onChange(percent - VOLUME_STEP) },
            onMore = { onChange(percent + VOLUME_STEP) },
            canLess = percent > 0,
            canMore = percent < 100,
        )
        Hint(stringResource(R.string.host_volume_hint))
    }
}

@Composable
private fun Off(ui: HostUi, actions: HostActions) {
    Card {
        Text(stringResource(R.string.host_what_1))
        Text(stringResource(R.string.host_what_2))
        Text(stringResource(R.string.host_what_3))
    }
    var pin by rememberSaveable(ui.choice.pin) { mutableStateOf(ui.choice.pin) }
    val pinOk = pin.length == PIN_LENGTH
    Card(title = stringResource(R.string.host_pin)) {
        Field(
            stringResource(R.string.host_pin),
            pin,
            { typed ->
                pin = typed.filter(Char::isDigit).take(PIN_LENGTH)
                if (pin.length == PIN_LENGTH) actions.setPin(pin)
            },
            hint = stringResource(R.string.host_pin_hint),
            error = if (pin.isNotEmpty() && !pinOk) stringResource(R.string.host_pin_error) else null,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        GloveButton(stringResource(R.string.host_new_pin), R.drawable.ic_reload, actions.newPin, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
    if (ui.ready) {
        MainButton(stringResource(R.string.host_become), R.drawable.ic_host, actions.start, enabled = pinOk || pin.isEmpty())
    } else {
        Notice(stringResource(R.string.host_not_ready), LocalPalette.current.warn, R.drawable.ic_signal_off)
    }
}

@Composable
private fun On(ui: HostUi, status: HostStatus, actions: HostActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Card(title = stringResource(R.string.host_on)) {
        Fact(stringResource(R.string.host_dj), stringResource(if (status.djOnline) R.string.host_dj_on else R.string.host_dj_off))
        Fact(stringResource(R.string.host_web_listeners), status.listeners.toString())
        Fact(stringResource(R.string.host_songs), status.songs.toString())
        Fact(stringResource(R.string.host_bitrate), stringResource(R.string.host_kbit, (status.musicBitrate / 1000u).toInt()))
        Fact(
            stringResource(R.string.host_limit),
            if (status.serverLimit == 0u) stringResource(R.string.host_limit_none) else stringResource(R.string.host_kbit, (status.serverLimit / 1000u).toInt()),
        )
        Fact(stringResource(R.string.host_missed), status.missedFrames.toString())
        Fact(stringResource(R.string.host_load), stringResource(R.string.percent, status.loadPercent.toInt()))
    }
    Card(title = stringResource(R.string.host_channel_page)) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            QrCode(status.url, stringResource(R.string.host_qr))
            Hint(stringResource(R.string.host_qr_hint), Modifier.fillMaxWidth())
            Text(status.url, Modifier.fillMaxWidth(), style = Type.strong, textAlign = TextAlign.Center)
            if (ui.choice.shortAddress) Text(stringResource(R.string.host_short, HostControl.SHORT_URL), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        Text(stringResource(R.string.host_pin), style = Type.strong)
        Text(ui.choice.pin, Modifier.fillMaxWidth(), style = Type.talk, textAlign = TextAlign.Center)
        GloveButton(stringResource(R.string.host_open_page), R.drawable.ic_globe, actions.openPage, Modifier.fillMaxWidth())
    }
    if (asking) {
        ConfirmCard(
            stringResource(R.string.host_stop_ask),
            stringResource(R.string.host_stop),
            onYes = {
                asking = false
                actions.stop()
            },
            onNo = { asking = false },
        )
    } else {
        MainButton(stringResource(R.string.host_stop), R.drawable.ic_leave, { asking = true }, paint = LocalPalette.current.danger)
    }
}

@Composable
private fun Folders(ui: HostUi, actions: HostActions) {
    Card(title = stringResource(R.string.host_folders)) {
        if (ui.folders.isEmpty()) Text(stringResource(R.string.host_folders_none))
        ui.folders.forEach { folder ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Text(folder.name, Modifier.weight(1f), style = Type.strong)
                GloveButton(stringResource(R.string.host_remove_folder), R.drawable.ic_trash, { actions.removeFolder(folder.uri) }, height = Sizes.indoorTouch)
            }
        }
        GloveButton(stringResource(R.string.host_add_folder), R.drawable.ic_folder, actions.addFolder, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        if (ui.status != null) {
            GloveButton(stringResource(R.string.host_rescan), R.drawable.ic_search, actions.scanAgain, Modifier.fillMaxWidth(), height = Sizes.indoorTouch, enabled = ui.scan != ScanState.Running)
            when (val scan = ui.scan) {
                ScanState.Idle -> Unit
                ScanState.Running -> Text(stringResource(R.string.host_scan_running))
                is ScanState.Done -> {
                    Text(stringResource(R.string.host_scan_found, scan.result.songs.toInt()))
                    if (scan.result.unreadable > 0u) Text(stringResource(R.string.host_scan_unreadable, scan.result.unreadable.toInt()))
                }
            }
        }
    }
}

@Composable
private fun Settings(choice: HostChoice, actions: HostActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Card(title = stringResource(R.string.host_settings)) {
        SwitchRow(
            stringResource(R.string.host_riders_control),
            choice.ridersControl,
            { on -> actions.change { it.copy(ridersControl = on) } },
            hint = stringResource(R.string.host_riders_control_hint),
        )
        ListStepper(
            stringResource(R.string.host_bitrate_label),
            stringResource(R.string.host_kbit, choice.musicBitrate / 1000),
            BITRATES,
            choice.musicBitrate,
            { value -> actions.change { it.copy(musicBitrate = value) } },
        )
        SwitchRow(stringResource(R.string.host_duck), choice.duck, { on -> actions.change { it.copy(duck = on) } })
        if (choice.duck) {
            ListStepper(
                stringResource(R.string.host_duck_percent),
                stringResource(R.string.percent, choice.duckPercent),
                DUCK_PERCENTS,
                choice.duckPercent,
                { value -> actions.change { it.copy(duckPercent = value) } },
            )
        }
        ListStepper(
            stringResource(R.string.host_upload_max),
            stringResource(R.string.host_mb, choice.maxUploadMb),
            UPLOAD_MB,
            choice.maxUploadMb,
            { value -> actions.change { it.copy(maxUploadMb = value) } },
        )
        ListStepper(
            stringResource(R.string.host_upload_total),
            if (choice.maxUploadsTotalMb >= MB_PER_GB) stringResource(R.string.host_gb, choice.maxUploadsTotalMb / MB_PER_GB) else stringResource(R.string.host_mb, choice.maxUploadsTotalMb),
            STORAGE_MB,
            choice.maxUploadsTotalMb,
            { value -> actions.change { it.copy(maxUploadsTotalMb = value) } },
        )
        ListStepper(
            stringResource(R.string.host_listeners_max),
            choice.maxListeners.toString(),
            LISTENERS,
            choice.maxListeners,
            { value -> actions.change { it.copy(maxListeners = value) } },
        )
        SwitchRow(stringResource(R.string.host_offer_app), choice.offerApp, { on -> actions.change { it.copy(offerApp = on) } })
        if (asking) {
            ConfirmCard(
                stringResource(R.string.host_clear_ask),
                stringResource(R.string.host_clear),
                onYes = {
                    asking = false
                    actions.clearUploads()
                },
                onNo = { asking = false },
            )
        } else {
            GloveButton(stringResource(R.string.host_clear), R.drawable.ic_trash, { asking = true }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        }
    }
}

private const val PIN_LENGTH = 4
private const val VOLUME_STEP = 10
private val COURSES = listOf(0, 100, 200, 300, 400, 500, 600, 800, 1000, 1200, 1500, 2000, 2500, 3000, 4000, 5000)
private const val MB_PER_GB = 1024
private val BITRATES = listOf(64_000, 96_000, 128_000)
private val DUCK_PERCENTS = listOf(0, 25, 50, 75)
private val UPLOAD_MB = listOf(5, 10, 30, 50, 100, 200)
private val STORAGE_MB = listOf(512, 1024, 2048, 4096, 8192)
private val LISTENERS = (0..5).toList()
