package dev.wifivc.app.ui.sound

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.LinkRow
import dev.wifivc.app.ui.components.ListStepper
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.NumberInput
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.ToggleButton
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.ride.rememberMicrophoneQuestion
import dev.wifivc.app.ui.settings.METER_MIN_DB
import dev.wifivc.app.ui.settings.THRESHOLD_MAX_DB
import dev.wifivc.app.ui.settings.THRESHOLD_MIN_DB
import dev.wifivc.app.ui.settings.isNormalPreset
import dev.wifivc.app.ui.settings.isWindPreset
import dev.wifivc.app.ui.settings.meterShare
import dev.wifivc.app.ui.settings.normalPreset
import dev.wifivc.app.ui.settings.windPreset
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.TalkMode
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map

/** Everything about talking and hearing, on one page. */
@Composable
fun SoundScreen(go: (Place) -> Unit, onBack: () -> Unit, model: SoundViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micAllowed by remember { mutableStateOf(context.mayRecord()) }
    val allowMic = rememberMicrophoneQuestion { micAllowed = context.mayRecord() }
    val metering = ui?.talk?.mode == TalkMode.VOICE && micAllowed
    // The microphone is only open while the meter is on the screen.
    val level by remember(metering) { if (metering) model.level else emptyFlow() }.collectAsStateWithLifecycle(METER_MIN_DB)
    val actions = SoundActions(model::choose, model::changeTalk, model::changeAlerts, allowMic, openRiders = { go(Place.Riders) })
    ui?.let { SoundContent(it, level.takeIf { metering }, micAllowed, actions, onBack) }
}

internal class SoundActions(
    val choose: (AudioMode) -> Unit,
    val changeTalk: ((TalkChoice) -> TalkChoice) -> Unit,
    val changeAlerts: ((Alerts) -> Alerts) -> Unit,
    val allowMic: () -> Unit,
    val openRiders: () -> Unit,
)

/** [level] is null while the meter is off. */
@Composable
internal fun SoundContent(ui: SoundUi, level: Float?, micAllowed: Boolean, actions: SoundActions, onBack: () -> Unit) {
    val talk = ui.talk
    Screen(stringResource(R.string.sound_title), onBack) {
        Card(title = stringResource(R.string.settings_talking)) {
            Segments(TalkMode.entries.map { it to it.title() }, talk.mode, { mode -> actions.changeTalk { it.copy(mode = mode) } }, height = Sizes.touch)
            Hint(
                stringResource(
                    when (talk.mode) {
                        TalkMode.HOLD -> R.string.settings_mode_hold_hint
                        TalkMode.TAP -> R.string.settings_mode_tap_hint
                        TalkMode.VOICE -> R.string.settings_mode_voice_hint
                    },
                ),
            )
            if (talk.mode == TalkMode.VOICE) Sensitivity(talk, level, micAllowed, actions.changeTalk, actions.allowMic)
        }
        Card(title = stringResource(R.string.sound_device)) {
            Segments(AudioMode.entries.map { it to it.short() }, ui.mode, actions.choose, height = Sizes.touch)
            Hint(
                stringResource(
                    when (ui.mode) {
                        AudioMode.Earwear -> R.string.sound_earwear_hint
                        AudioMode.PhoneMic -> R.string.sound_phone_mic_hint
                        AudioMode.Auto -> R.string.sound_auto_hint
                    },
                ),
            )
            if (ui.active && ui.audio.earwear == null) Notice(stringResource(R.string.sound_no_earwear), LocalPalette.current.warn, R.drawable.ic_headphones)
        }
        Group {
            if (ui.active) LinkRow(stringResource(R.string.sound_volumes), R.drawable.ic_volume, actions.openRiders)
            FoldRow(stringResource(R.string.settings_key), R.drawable.ic_phone, talk.key.title()) {
                Segments(TalkKey.entries.map { it to it.title() }, talk.key, { key -> actions.changeTalk { it.copy(key = key) } }, height = Sizes.touch)
                Hint(stringResource(R.string.settings_key_hint))
                SwitchRow(stringResource(R.string.settings_earwear_button), talk.earwearButton, { on -> actions.changeTalk { it.copy(earwearButton = on) } })
            }
            FoldRow(stringResource(R.string.sound_effects), R.drawable.ic_bell) {
                SwitchRow(stringResource(R.string.sound_effect_touch), ui.alerts.touchSound, { on -> actions.changeAlerts { it.copy(touchSound = on) } }, hint = stringResource(R.string.sound_effect_touch_hint))
                SwitchRow(stringResource(R.string.sound_effect_voice), ui.alerts.voiceSound, { on -> actions.changeAlerts { it.copy(voiceSound = on) } }, hint = stringResource(R.string.sound_effect_voice_hint))
            }
            FoldRow(stringResource(R.string.settings_advanced), R.drawable.ic_settings) { Advanced(ui, actions.changeTalk) }
        }
    }
}

@Composable
private fun AudioMode.short() = stringResource(
    when (this) {
        AudioMode.Earwear -> R.string.sound_earwear
        AudioMode.PhoneMic -> R.string.sound_phone_mic_short
        AudioMode.Auto -> R.string.sound_auto
    },
)

@Composable
private fun TalkKey.title() = stringResource(
    when (this) {
        TalkKey.None -> R.string.settings_key_none
        TalkKey.VolumeUp -> R.string.settings_key_up
        TalkKey.VolumeDown -> R.string.settings_key_down
    },
)

@Composable
private fun Advanced(ui: SoundUi, change: ((TalkChoice) -> TalkChoice) -> Unit) {
    val talk = ui.talk
    NumberInput(
        stringResource(R.string.settings_threshold),
        talk.thresholdDb,
        THRESHOLD_MIN_DB..THRESHOLD_MAX_DB,
        { value -> change { it.copy(thresholdDb = value) } },
        hint = stringResource(R.string.settings_threshold_hint),
    ) { stringResource(R.string.settings_db, it) }
    NumberInput(
        stringResource(R.string.settings_hold),
        talk.holdMs,
        HOLD_MS,
        { value -> change { it.copy(holdMs = value) } },
        step = 50,
        hint = stringResource(R.string.settings_hold_hint),
    ) { stringResource(R.string.settings_ms, it) }
    NumberInput(
        stringResource(R.string.settings_tap_limit),
        talk.tapLimitS,
        TAP_LIMIT_S,
        { value -> change { it.copy(tapLimitS = value) } },
        step = 5,
    ) { stringResource(R.string.settings_seconds, it) }
    ListStepper(
        stringResource(R.string.settings_quality),
        stringResource(R.string.settings_kbit, talk.bitrate / 1000),
        QUALITIES,
        talk.bitrate,
        { value -> change { it.copy(bitrate = value) } },
    )
    if (!ui.active) return
    Column {
        Fact(stringResource(R.string.sound_you_hear), ui.audio.earwear ?: stringResource(R.string.sound_phone))
        Fact(stringResource(R.string.sound_microphone), if (ui.audio.phoneMic) stringResource(R.string.sound_phone) else ui.audio.earwear.orEmpty())
        Fact(
            stringResource(R.string.sound_quality),
            stringResource(if (ui.audio.path == SoundPath.Call) R.string.sound_quality_call else R.string.sound_quality_music),
        )
    }
}

@Composable
private fun Sensitivity(
    talk: TalkChoice,
    level: Float?,
    micAllowed: Boolean,
    change: ((TalkChoice) -> TalkChoice) -> Unit,
    onAllowMic: () -> Unit,
) {
    Text(stringResource(R.string.settings_sensitivity), style = Type.strong)
    if (micAllowed) {
        LevelMeter(level ?: METER_MIN_DB, talk.thresholdDb)
    } else {
        Hint(stringResource(R.string.settings_meter_needs_mic))
        GloveButton(stringResource(R.string.zone_allow_mic), R.drawable.ic_mic, onAllowMic, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(Sizes.gap)) {
        ToggleButton(stringResource(R.string.settings_preset_normal), R.drawable.ic_mic, talk.isNormalPreset, { change { it.normalPreset() } }, Modifier.weight(1f).fillMaxHeight(), Sizes.indoorTouch)
        ToggleButton(stringResource(R.string.settings_preset_wind), R.drawable.ic_wave, talk.isWindPreset, { change { it.windPreset() } }, Modifier.weight(1f).fillMaxHeight(), Sizes.indoorTouch)
    }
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

private val TAP_LIMIT_S = 5..300
private val HOLD_MS = 100..2000
private val QUALITIES = listOf(16_000, 24_000, 32_000, 48_000)
