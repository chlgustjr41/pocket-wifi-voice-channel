package dev.wifivc.app.ui.host

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.result
import dev.wifivc.app.host.ScanState
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.ListStepper
import dev.wifivc.app.ui.components.NumberInput
import dev.wifivc.app.ui.components.PlainRow
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.VolumeInput
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlinx.coroutines.launch

internal class MusicSettingsActions(
    val change: ((HostChoice) -> HostChoice) -> Unit,
    val addFolder: () -> Unit,
    val removeFolder: (String) -> Unit,
    val scanAgain: () -> Unit,
    val clearUploads: () -> Unit,
)

/** What the host may want to change on the slope. The Ride screen shows it behind the tile of the DJ. */
@Composable
internal fun DjSettings(choice: HostChoice, change: ((HostChoice) -> HostChoice) -> Unit) {
    // For gloves, like everything on the Ride screen.
    val high = Modifier.heightIn(min = Sizes.touch)
    GroupVolume(choice, change)
    SwitchRow(stringResource(R.string.host_duck), choice.duck, { on -> change { it.copy(duck = on) } }, high)
    if (choice.duck) DuckLevel(choice, change)
    SwitchRow(stringResource(R.string.host_riders_control), choice.ridersControl, { on -> change { it.copy(ridersControl = on) } }, high)
}

@Composable
private fun GroupVolume(choice: HostChoice, change: ((HostChoice) -> HostChoice) -> Unit) =
    VolumeInput(stringResource(R.string.host_music_volume), choice.groupVolume, { value -> change { it.copy(groupVolume = value) } })

@Composable
private fun DuckLevel(choice: HostChoice, change: ((HostChoice) -> HostChoice) -> Unit) =
    NumberInput(stringResource(R.string.host_duck_percent), choice.duckPercent, 0..100, { value -> change { it.copy(duckPercent = value) } }, step = 5) {
        stringResource(R.string.percent, it)
    }

/** What the host sets for the music. It is part of the Music tab. */
@Composable
fun MusicSettingsGroup(model: HostViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder -> folder?.let(model::addFolder) }
    val actions = MusicSettingsActions(model::change, { picker.launch(null) }, model::removeFolder, model::scanAgain, model::clearUploads)
    ui?.let { MusicSettingsContent(it, actions) }
}

@Composable
internal fun MusicSettingsContent(ui: HostUi, actions: MusicSettingsActions) {
    val choice = ui.choice
    Group(title = stringResource(R.string.music_settings)) {
        PlainRow { GroupVolume(choice, actions.change) }
        PlainRow { SwitchRow(stringResource(R.string.host_riders_control), choice.ridersControl, { on -> actions.change { it.copy(ridersControl = on) } }) }
        PlainRow { SwitchRow(stringResource(R.string.host_duck), choice.duck, { on -> actions.change { it.copy(duck = on) } }) }
        val songs = (ui.scan as? ScanState.Done)?.let { stringResource(R.string.host_scan_found, it.result.songs.toInt()) }
        FoldRow(stringResource(R.string.host_folders), R.drawable.ic_folder, songs) { Folders(ui, actions) }
        FoldRow(stringResource(R.string.settings_advanced), R.drawable.ic_settings) { Advanced(choice, actions) }
        FoldRow(stringResource(R.string.music_help), R.drawable.ic_info) {
            Text(stringResource(R.string.music_capture_hint))
            Text(stringResource(R.string.music_access_why))
            Text(stringResource(R.string.music_volume_help))
        }
    }
}

@Composable
private fun Folders(ui: HostUi, actions: MusicSettingsActions) {
    if (ui.folders.isEmpty()) Text(stringResource(R.string.host_folders_none))
    ui.folders.forEach { folder ->
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(folder.name, Modifier.weight(1f), style = Type.strong)
            GloveButton(stringResource(R.string.host_remove_folder), R.drawable.ic_trash, { actions.removeFolder(folder.uri) }, height = Sizes.indoorTouch)
        }
    }
    GloveButton(stringResource(R.string.host_add_folder), R.drawable.ic_plus, actions.addFolder, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    if (ui.folders.isEmpty()) return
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

@Composable
private fun Advanced(choice: HostChoice, actions: MusicSettingsActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    ListStepper(
        stringResource(R.string.host_bitrate_label),
        stringResource(R.string.host_kbit, choice.musicBitrate / 1000),
        BITRATES,
        choice.musicBitrate,
        { value -> actions.change { it.copy(musicBitrate = value) } },
    )
    if (choice.duck) DuckLevel(choice, actions.change)
    NumberInput(stringResource(R.string.host_upload_max), choice.maxUploadMb, UPLOAD_MB, { value -> actions.change { it.copy(maxUploadMb = value) } }, step = 5) {
        stringResource(R.string.host_mb, it)
    }
    ListStepper(
        stringResource(R.string.host_upload_total),
        if (choice.maxUploadsTotalMb >= MB_PER_GB) stringResource(R.string.host_gb, choice.maxUploadsTotalMb / MB_PER_GB) else stringResource(R.string.host_mb, choice.maxUploadsTotalMb),
        STORAGE_MB,
        choice.maxUploadsTotalMb,
        { value -> actions.change { it.copy(maxUploadsTotalMb = value) } },
    )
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

private const val MB_PER_GB = 1024
private val BITRATES = listOf(64_000, 96_000, 128_000)
private val UPLOAD_MB = 5..200
private val STORAGE_MB = listOf(512, 1024, 2048, 4096, 8192)
