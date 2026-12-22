package dev.wifivc.app.ui.router

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.wifivc.app.R
import dev.wifivc.app.router.RouterBackup
import dev.wifivc.app.router.RouterLink
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.BareButton
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.ListStepper
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.text
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.router.PromptMode
import dev.wifivc.engine.router.VoiceSettings
import java.text.DateFormat
import java.util.Date

@Composable
private fun Loading() = Hint(stringResource(R.string.router_loading))

@Composable
internal fun WifiPage(ui: RouterUi, actions: RouterActions) {
    LaunchedEffect(Unit) { actions.loadWifi() }
    val saved = ui.pages.wifi ?: return Loading()
    var wifi by remember(saved) { mutableStateOf(saved) }
    var asking by remember { mutableStateOf(false) }
    Card {
        Field(stringResource(R.string.router_wifi_name), wifi.ssid, { wifi = wifi.copy(ssid = it) })
        Field(
            stringResource(R.string.router_wifi_password),
            wifi.password,
            { wifi = wifi.copy(password = it) },
            hint = stringResource(R.string.router_wifi_password_hint),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        )
    }
    Card(title = stringResource(R.string.router_channel)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap)) {
            CHANNELS.forEach { channel ->
                ChannelButton(channel.toString(), wifi.channel == channel, Modifier.weight(1f)) { wifi = wifi.copy(channel = channel) }
            }
        }
        ChannelButton(stringResource(R.string.settings_automatic), wifi.channel == null, Modifier.fillMaxWidth()) { wifi = wifi.copy(channel = null) }
        Hint(stringResource(R.string.router_channel_hint))
    }
    Card {
        ListStepper(
            stringResource(R.string.router_power),
            wifi.powerDbm?.let { stringResource(R.string.riders_dbm, it.toInt()) } ?: stringResource(R.string.router_power_max),
            POWERS,
            wifi.powerDbm?.toInt() ?: POWER_MAX,
            { power -> wifi = wifi.copy(powerDbm = if (power == POWER_MAX) null else power.toUByte()) },
        )
        SwitchRow(stringResource(R.string.router_hidden), wifi.hidden, { wifi = wifi.copy(hidden = it) }, hint = stringResource(R.string.router_hidden_hint))
        SwitchRow(stringResource(R.string.router_slow), wifi.slowRates, { wifi = wifi.copy(slowRates = it) }, hint = stringResource(R.string.router_slow_hint))
    }
    if (asking) {
        ConfirmCard(
            stringResource(R.string.router_wifi_ask),
            stringResource(R.string.router_wifi_change),
            onYes = {
                asking = false
                actions.changeWifi(wifi)
            },
            onNo = { asking = false },
        )
    } else {
        MainButton(stringResource(R.string.router_wifi_change), R.drawable.ic_check, { asking = true }, enabled = wifi != saved && !ui.pages.busy)
    }
}

@Composable
private fun ChannelButton(text: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GloveButton(text, if (on) R.drawable.ic_check else null, onClick, modifier, paint = if (on) palette.main else palette.plain)
}

@Composable
internal fun DevicesPage(devices: List<Device>?, actions: RouterActions) {
    LaunchedEffect(Unit) { actions.watchDevices() }
    if (devices == null) return Loading()
    if (devices.isEmpty()) Hint(stringResource(R.string.router_devices_none))
    devices.forEach { device ->
        Card {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
                AppIcon(if (device.rider != null) R.drawable.ic_users else R.drawable.ic_phone)
                Text(device.title, Modifier.weight(1f), style = Type.strong)
            }
            if (device.rider != null) Hint(stringResource(R.string.router_device_rider))
            Fact(stringResource(R.string.router_signal), device.signalDbm?.let { stringResource(R.string.riders_dbm, it) } ?: stringResource(R.string.router_unknown))
            Fact(stringResource(R.string.server_address), device.address)
        }
    }
}

@Composable
internal fun VoicePage(ui: RouterUi, actions: RouterActions) {
    LaunchedEffect(Unit) { actions.loadVoice() }
    val saved = ui.pages.voice ?: return Loading()
    var voice by remember(saved) { mutableStateOf(saved) }
    val status = (ui.link as? RouterLink.Open)?.status
    if (status?.voiceRuns == false) Notice(stringResource(R.string.router_voice_stopped), LocalPalette.current.warn, R.drawable.ic_alert)
    ChannelNames(voice) { voice = it }
    VoiceForm(voice) { voice = it }
    Hint(stringResource(R.string.router_voice_hint))
    MainButton(stringResource(R.string.server_save), R.drawable.ic_check, { actions.changeVoice(voice) }, enabled = voice != saved && !ui.pages.busy)
    GloveButton(stringResource(R.string.router_voice_restart), R.drawable.ic_reload, actions.restartVoice, Modifier.fillMaxWidth(), enabled = !ui.pages.busy)
}

@Composable
private fun ChannelNames(voice: VoiceSettings, onChange: (VoiceSettings) -> Unit) {
    Card(title = stringResource(R.string.router_channels)) {
        val names = voice.channels
        names.forEachIndexed { i, name ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Field(
                    stringResource(R.string.router_channel_name, i + 1),
                    name,
                    { new -> onChange(voice.copy(channels = names.mapIndexed { at, old -> if (at == i) new else old })) },
                    Modifier.weight(1f),
                )
                // Without a channel there is no place to talk.
                if (names.size > 1) {
                    BareButton(
                        stringResource(R.string.router_channel_remove, name),
                        R.drawable.ic_trash,
                        { onChange(voice.copy(channels = names.filterIndexed { at, _ -> at != i })) },
                        height = Sizes.indoorTouch,
                    )
                }
            }
        }
        if (names.size < MOST_CHANNELS) {
            // One of these is always free.
            val free = (1..MOST_CHANNELS).map { stringResource(R.string.router_channel_name, it) }
            val next = (free.drop(names.size) + free).first { it !in names }
            GloveButton(stringResource(R.string.router_channel_add), R.drawable.ic_plus, { onChange(voice.copy(channels = names + next)) }, Modifier.fillMaxWidth())
        }
        Hint(stringResource(R.string.router_channels_hint, MOST_CHANNELS))
    }
}

@Composable
private fun VoiceForm(voice: VoiceSettings, onChange: (VoiceSettings) -> Unit) {
    Card {
        Field(
            stringResource(R.string.router_voice_password),
            voice.password,
            { onChange(voice.copy(password = it)) },
            hint = stringResource(R.string.router_voice_password_hint),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        )
        ListStepper(stringResource(R.string.router_users), voice.maxUsers.toString(), USERS, voice.maxUsers.toInt(), { onChange(voice.copy(maxUsers = it.toUInt())) })
        ListStepper(
            stringResource(R.string.router_bandwidth),
            stringResource(R.string.settings_kbit, (voice.maxBandwidth / 1000u).toInt()),
            BANDWIDTHS,
            voice.maxBandwidth.toInt(),
            { onChange(voice.copy(maxBandwidth = it.toUInt())) },
        )
    }
}

@Composable
internal fun PromptPage(pages: RouterPages, actions: RouterActions) {
    LaunchedEffect(Unit) { actions.loadPrompt() }
    val saved = pages.prompt ?: return Loading()
    var prompt by remember(saved) { mutableStateOf(saved) }
    Text(stringResource(R.string.router_prompt_what))
    Choices(
        listOf(
            Triple(PromptMode.ONCE, stringResource(R.string.router_prompt_once), stringResource(R.string.router_prompt_once_hint)),
            Triple(PromptMode.EVERY_JOIN, stringResource(R.string.router_prompt_every), stringResource(R.string.router_prompt_every_hint)),
            Triple(PromptMode.OFF, stringResource(R.string.router_prompt_off), stringResource(R.string.router_prompt_off_hint)),
        ),
        prompt.mode,
        { prompt = prompt.copy(mode = it) },
    )
    Field(stringResource(R.string.router_note), prompt.note, { prompt = prompt.copy(note = it) }, hint = stringResource(R.string.router_note_hint))
    MainButton(stringResource(R.string.server_save), R.drawable.ic_check, { actions.changePrompt(prompt) }, enabled = prompt != saved && !pages.busy)
}

@Composable
internal fun BackupPage(pages: RouterPages, actions: RouterActions) {
    var restoring by remember { mutableStateOf<RouterBackup?>(null) }
    Text(stringResource(R.string.router_backup_what))
    MainButton(stringResource(R.string.router_backup_now), R.drawable.ic_download, actions.makeBackup, enabled = !pages.busy)
    if (pages.backups.isEmpty()) Hint(stringResource(R.string.router_backup_none))
    pages.backups.forEach { backup ->
        val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(backup.time))
        if (restoring == backup) {
            ConfirmCard(
                stringResource(R.string.router_restore_ask, time),
                stringResource(R.string.router_restore),
                onYes = {
                    restoring = null
                    actions.restore(backup)
                },
                onNo = { restoring = null },
            )
        } else {
            Card {
                Text(time, style = Type.strong)
                GloveButton(stringResource(R.string.router_restore), R.drawable.ic_upload, { restoring = backup }, Modifier.fillMaxWidth(), enabled = !pages.busy)
            }
        }
    }
}

@Composable
internal fun SetupPage(ui: RouterUi, actions: RouterActions, toWifi: () -> Unit) {
    LaunchedEffect(Unit) { actions.loadVoice() }
    val palette = LocalPalette.current
    val status = (ui.link as? RouterLink.Open)?.status
    val saved = ui.pages.voice ?: return Loading()
    var voice by remember(saved) { mutableStateOf(saved) }
    val setup = ui.pages.setup
    Text(stringResource(R.string.router_setup_what))
    if (status != null && status.hasFiles && !status.hasVoice && status.uplink == null) {
        Notice(stringResource(R.string.router_setup_cable), palette.warn, R.drawable.ic_plug)
    }
    VoiceForm(voice) { voice = it }
    Card {
        SetupStage.entries.forEach { StageRow(it, setup) }
        setup.problem?.let { Notice(it.text(), palette.danger, R.drawable.ic_alert) }
    }
    if (setup.done.size == SetupStage.entries.size) {
        Notice(stringResource(R.string.router_setup_done), palette.main, R.drawable.ic_check)
        MainButton(stringResource(R.string.router_setup_wifi), R.drawable.ic_signal, toWifi)
    } else {
        MainButton(stringResource(R.string.router_setup_start), R.drawable.ic_play, { actions.setUp(voice) }, enabled = setup.running == null)
    }
}

@Composable
private fun StageRow(stage: SetupStage, setup: SetupUi) {
    val (title, what) = when (stage) {
        SetupStage.Backup -> R.string.router_stage_backup to R.string.router_stage_backup_what
        SetupStage.Files -> R.string.router_stage_files to R.string.router_stage_files_what
        SetupStage.Packages -> R.string.router_stage_packages to R.string.router_stage_packages_what
        SetupStage.Voice -> R.string.router_stage_voice to R.string.router_stage_voice_what
        SetupStage.Prompt -> R.string.router_stage_prompt to R.string.router_stage_prompt_what
    }
    val (icon, state) = when (stage) {
        in setup.done -> R.drawable.ic_check to R.string.router_stage_done
        setup.running -> R.drawable.ic_reload to R.string.router_stage_running
        setup.failed -> R.drawable.ic_alert to R.string.router_stage_failed
        else -> R.drawable.ic_forward to R.string.router_stage_waiting
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap), Alignment.CenterVertically) {
        AppIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = Type.strong)
            Hint(stringResource(what))
            Text(stringResource(state))
        }
    }
}

/** The same limit as in the router code, see `good_channels`. */
private const val MOST_CHANNELS = 8
private val CHANNELS: List<UByte> = listOf(1u, 6u, 11u)

/** One step above the strongest that we offer: no limit of our own. */
private const val POWER_MAX = 21
private val POWERS = listOf(5, 8, 11, 14, 17, 20, POWER_MAX)
private val USERS = listOf(4, 6, 8, 10, 12, 16, 20)
private val BANDWIDTHS = listOf(64_000, 96_000, 128_000, 192_000)
