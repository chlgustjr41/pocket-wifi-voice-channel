package dev.wifivc.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.settings.ThemeChoice
import dev.wifivc.app.settings.TouchGuard
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.ListStepper
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Stepper
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.ToggleButton
import dev.wifivc.app.ui.ride.rememberMicrophoneQuestion
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.TalkMode
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.emptyFlow

internal typealias Change = ((AppSettings) -> AppSettings) -> Unit

@Composable
fun SettingsScreen(go: (Place) -> Unit, onBack: () -> Unit, model: SettingsViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micAllowed by remember { mutableStateOf(context.mayRecord()) }
    val allowMic = rememberMicrophoneQuestion { micAllowed = context.mayRecord() }
    val metering = ui?.settings?.talk?.mode == TalkMode.VOICE && micAllowed
    // The microphone is only open while the meter is on the screen.
    val level by remember(metering) { if (metering) model.level else emptyFlow() }.collectAsStateWithLifecycle(METER_MIN_DB)
    ui?.let { SettingsContent(it, level.takeIf { metering }, micAllowed, remember { context.versionName() }, model::change, allowMic, go, onBack) }
}

private fun Context.mayRecord() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun Context.versionName(): String {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    return info.versionName.orEmpty()
}

/** [level] is null while the meter is off. */
@Composable
internal fun SettingsContent(
    ui: SettingsUi,
    level: Float?,
    micAllowed: Boolean,
    version: String,
    onChange: Change,
    onAllowMic: () -> Unit,
    go: (Place) -> Unit,
    onBack: () -> Unit,
) {
    val settings = ui.settings
    Screen(stringResource(R.string.settings_title), onBack) {
        MeCard(settings, onChange)
        TalkingCard(settings, level, micAllowed, onChange, onAllowMic)
        AlertsCard(settings, ui.voiceInstalled, onChange)
        ScreenCard(settings, onChange)
        GloveButton(stringResource(R.string.settings_server), R.drawable.ic_plug, { go(Place.Server) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        GloveButton(stringResource(R.string.settings_diagnostics), R.drawable.ic_info, { go(Place.Diagnostics) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        GloveButton(stringResource(R.string.settings_setup), R.drawable.ic_reload, { go(Place.Setup) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
        Card(title = stringResource(R.string.settings_about)) {
            Fact(stringResource(R.string.settings_version), version)
            Text(stringResource(R.string.settings_license))
        }
    }
}

@Composable
private fun MeCard(settings: AppSettings, onChange: Change) {
    var name by rememberSaveable(settings.riderName) { mutableStateOf(settings.riderName) }
    val problem = checkName(name)
    Card(title = stringResource(R.string.settings_me)) {
        Field(
            stringResource(R.string.settings_name),
            name,
            { name = it },
            hint = stringResource(R.string.settings_name_hint),
            error = problem?.takeIf { name.isNotEmpty() }?.text(),
        )
        GloveButton(
            stringResource(R.string.settings_name_save),
            R.drawable.ic_check,
            { onChange { it.copy(riderName = cleanName(name)) } },
            Modifier.fillMaxWidth(),
            height = Sizes.indoorTouch,
            enabled = problem == null && cleanName(name) != settings.riderName,
        )
        Text(stringResource(R.string.settings_language), style = Type.strong)
        Choices(
            listOf(
                Triple(Language.System, stringResource(R.string.settings_automatic), null),
                Triple(Language.English, stringResource(R.string.settings_english), null),
                Triple(Language.Korean, stringResource(R.string.settings_korean), null),
            ),
            settings.language,
            { language -> onChange { it.copy(language = language) } },
        )
        Text(stringResource(R.string.settings_theme), style = Type.strong)
        Choices(
            listOf(
                Triple(ThemeChoice.Auto, stringResource(R.string.settings_automatic), null),
                Triple(ThemeChoice.Snow, stringResource(R.string.settings_snow), stringResource(R.string.settings_snow_hint)),
                Triple(ThemeChoice.Night, stringResource(R.string.settings_night), stringResource(R.string.settings_night_hint)),
            ),
            settings.theme,
            { theme -> onChange { it.copy(theme = theme) } },
        )
    }
}

@Composable
private fun TalkingCard(settings: AppSettings, level: Float?, micAllowed: Boolean, onChange: Change, onAllowMic: () -> Unit) {
    val talk = settings.talk
    fun change(update: (TalkChoice) -> TalkChoice) = onChange { it.copy(talk = update(it.talk)) }
    Card(title = stringResource(R.string.settings_talking)) {
        Choices(
            listOf(
                Triple(TalkMode.HOLD, stringResource(R.string.zone_hold), stringResource(R.string.settings_mode_hold_hint)),
                Triple(TalkMode.TAP, stringResource(R.string.zone_tap), stringResource(R.string.settings_mode_tap_hint)),
                Triple(TalkMode.VOICE, stringResource(R.string.zone_voice), stringResource(R.string.settings_mode_voice_hint)),
            ),
            talk.mode,
            { mode -> change { it.copy(mode = mode) } },
        )
        when (talk.mode) {
            TalkMode.VOICE -> Sensitivity(settings, level, micAllowed, ::change, onAllowMic)
            TalkMode.TAP -> ListStepper(
                stringResource(R.string.settings_tap_limit),
                stringResource(R.string.settings_seconds, talk.tapLimitS),
                TAP_LIMITS,
                talk.tapLimitS,
                { value -> change { it.copy(tapLimitS = value) } },
            )
            TalkMode.HOLD -> Unit
        }
        Text(stringResource(R.string.settings_key), style = Type.strong)
        Choices(
            listOf(
                Triple(TalkKey.None, stringResource(R.string.settings_key_none), null),
                Triple(TalkKey.VolumeUp, stringResource(R.string.settings_key_up), null),
                Triple(TalkKey.VolumeDown, stringResource(R.string.settings_key_down), null),
            ),
            talk.key,
            { key -> change { it.copy(key = key) } },
        )
        Hint(stringResource(R.string.settings_key_hint))
        SwitchRow(stringResource(R.string.settings_earwear_button), talk.earwearButton, { on -> change { it.copy(earwearButton = on) } })
        ListStepper(
            stringResource(R.string.settings_quality),
            stringResource(R.string.settings_kbit, talk.bitrate / 1000),
            QUALITIES,
            talk.bitrate,
            { value -> change { it.copy(bitrate = value) } },
        )
    }
}

@Composable
private fun Sensitivity(
    settings: AppSettings,
    level: Float?,
    micAllowed: Boolean,
    change: ((TalkChoice) -> TalkChoice) -> Unit,
    onAllowMic: () -> Unit,
) {
    val talk = settings.talk
    Text(stringResource(R.string.settings_sensitivity), style = Type.strong)
    if (micAllowed) {
        LevelMeter(level ?: METER_MIN_DB, talk.thresholdDb)
    } else {
        Hint(stringResource(R.string.settings_meter_needs_mic))
        GloveButton(stringResource(R.string.zone_allow_mic), R.drawable.ic_mic, onAllowMic, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
    Stepper(
        stringResource(R.string.settings_threshold),
        stringResource(R.string.settings_db, talk.thresholdDb),
        onLess = { change { it.moveThreshold(-1) } },
        onMore = { change { it.moveThreshold(1) } },
        canLess = talk.thresholdDb > THRESHOLD_MIN_DB,
        canMore = talk.thresholdDb < THRESHOLD_MAX_DB,
    )
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        ToggleButton(stringResource(R.string.settings_preset_normal), R.drawable.ic_mic, talk.isNormalPreset, { change { it.normalPreset() } }, Modifier.weight(1f).fillMaxHeight(), Sizes.indoorTouch)
        ToggleButton(stringResource(R.string.settings_preset_wind), R.drawable.ic_wave, talk.isWindPreset, { change { it.windPreset() } }, Modifier.weight(1f).fillMaxHeight(), Sizes.indoorTouch)
    }
    Fact(stringResource(R.string.settings_hold), stringResource(R.string.settings_ms, talk.holdMs))
}

/** The bar shows how loud it is now, the line where the microphone opens. */
@Composable
private fun LevelMeter(db: Float, thresholdDb: Int) {
    val palette = LocalPalette.current
    val open = db >= thresholdDb
    val description = stringResource(R.string.settings_meter, db.roundToInt(), thresholdDb)
    Canvas(Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = description }) {
        val corner = CornerRadius(8.dp.toPx())
        drawRoundRect(palette.quiet.copy(alpha = 0.35f), size = size, cornerRadius = corner)
        drawRoundRect((if (open) palette.talk else palette.main).area, size = Size(size.width * meterShare(db), size.height), cornerRadius = corner)
        val x = size.width * meterShare(thresholdDb.toFloat())
        drawLine(palette.screen.text, Offset(x, 0f), Offset(x, size.height), strokeWidth = 4.dp.toPx())
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(if (open) R.drawable.ic_mic else R.drawable.ic_mic_off)
        Text(stringResource(if (open) R.string.settings_level_open else R.string.settings_level_closed, db.roundToInt()), style = Type.strong)
    }
}

@Composable
private fun AlertsCard(settings: AppSettings, voiceInstalled: Boolean?, onChange: Change) {
    val alerts = settings.alerts
    fun change(update: (Alerts) -> Alerts) = onChange { it.copy(alerts = update(it.alerts)) }
    Card(title = stringResource(R.string.settings_alerts)) {
        SwitchRow(stringResource(R.string.settings_alert_speech), alerts.speech, { on -> change { it.copy(speech = on) } })
        if (alerts.speech && voiceInstalled == false) Notice(stringResource(R.string.settings_no_voice), LocalPalette.current.warn, R.drawable.ic_alert)
        SwitchRow(stringResource(R.string.settings_alert_signal), alerts.mySignal, { on -> change { it.copy(mySignal = on) } })
        SwitchRow(stringResource(R.string.settings_alert_connection), alerts.connection, { on -> change { it.copy(connection = on) } })
        SwitchRow(stringResource(R.string.settings_alert_riders), alerts.riders, { on -> change { it.copy(riders = on) } })
        Stepper(
            stringResource(R.string.settings_weak),
            stringResource(R.string.riders_dbm, alerts.weakDbm),
            onLess = { change { it.withWeak(it.weakDbm - 1) } },
            onMore = { change { it.withWeak(it.weakDbm + 1) } },
            canLess = alerts.weakDbm > WEAK_MIN_DBM,
            canMore = alerts.weakDbm < WEAK_MAX_DBM,
        )
        Stepper(
            stringResource(R.string.settings_edge),
            stringResource(R.string.riders_dbm, alerts.edgeDbm),
            onLess = { change { it.withEdge(it.edgeDbm - 1) } },
            onMore = { change { it.withEdge(it.edgeDbm + 1) } },
            canLess = alerts.edgeDbm > EDGE_MIN_DBM,
            canMore = alerts.edgeDbm < alerts.weakDbm - 1,
        )
    }
}

@Composable
private fun ScreenCard(settings: AppSettings, onChange: Change) {
    val touch = settings.touch
    fun change(update: (TouchGuard) -> TouchGuard) = onChange { it.copy(touch = update(it.touch)) }
    Card(title = stringResource(R.string.settings_screen)) {
        SwitchRow(stringResource(R.string.settings_keep_on), settings.keepScreenOn, { on -> onChange { it.copy(keepScreenOn = on) } })
        SwitchRow(stringResource(R.string.settings_over_lock), settings.overLockScreen, { on -> onChange { it.copy(overLockScreen = on) } })
        SwitchRow(stringResource(R.string.settings_bright), settings.brightSnow, { on -> onChange { it.copy(brightSnow = on) } })
        ListStepper(
            stringResource(R.string.settings_auto_lock),
            if (touch.autoLockS == 0) stringResource(R.string.settings_never) else stringResource(R.string.settings_seconds, touch.autoLockS),
            AUTO_LOCKS,
            touch.autoLockS,
            { value -> change { it.copy(autoLockS = value) } },
        )
        ListStepper(
            stringResource(R.string.settings_shortest),
            stringResource(R.string.settings_ms, touch.shortestTouchMs),
            SHORTEST_TOUCHES,
            touch.shortestTouchMs,
            { value -> change { it.copy(shortestTouchMs = value) } },
        )
        ListStepper(
            stringResource(R.string.settings_edge_ignored),
            stringResource(R.string.settings_dp, touch.edgeDp),
            EDGES,
            touch.edgeDp,
            { value -> change { it.copy(edgeDp = value) } },
        )
    }
}

private val TAP_LIMITS = listOf(15, 30, 60, 120, 180, 300)
private val QUALITIES = listOf(16_000, 24_000, 32_000, 48_000)
private val AUTO_LOCKS = listOf(0, 10, 20, 30, 60, 120)
private val SHORTEST_TOUCHES = listOf(0, 20, 40, 60, 80, 100)
private val EDGES = listOf(0, 8, 12, 16, 24, 32)
