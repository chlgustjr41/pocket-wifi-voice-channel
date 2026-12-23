package dev.wifivc.app.ui.settings

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.settings.Alerts
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.ThemeChoice
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.FoldRow
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Group
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.LinkRow
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.NumberInput
import dev.wifivc.app.ui.components.PlainRow
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.Segments
import dev.wifivc.app.ui.components.SwitchRow
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.hasHostTab
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.SIZE_CHOICES
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

internal typealias Change = ((AppSettings) -> AppSettings) -> Unit

/** The tab "Me": what belongs to this rider and this phone. */
@Composable
fun MeScreen(go: (Place) -> Unit, onLeave: () -> Unit, model: SettingsViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ui?.let {
        MeContent(it, remember { context.versionName() }, model::change, go, onLeave = {
            model.leave()
            onLeave()
        })
    }
}

private fun Context.versionName(): String {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0)
    }
    return info.versionName.orEmpty()
}

@Composable
internal fun MeContent(ui: SettingsUi, version: String, onChange: Change, go: (Place) -> Unit, onLeave: () -> Unit) {
    val settings = ui.settings
    val palette = LocalPalette.current
    Screen(stringResource(R.string.tab_me), onBack = null) {
        Group {
            LinkRow(stringResource(R.string.sound_title), R.drawable.ic_headphones, { go(Place.Sound) }, value = settings.talk.mode.title() + " · " + settings.audioMode.title())
            if (ui.connected) LinkRow(stringResource(R.string.riders_title), R.drawable.ic_users, { go(Place.Riders) }, value = stringResource(R.string.me_riders))
            LinkRow(stringResource(R.string.boards_title), R.drawable.ic_flag, { go(Place.Boards) })
            if (!ui.hasHostTab) LinkRow(stringResource(R.string.host_become), R.drawable.ic_host, { go(Place.Host) }, paint = palette.host)
        }
        Group(title = stringResource(R.string.me_profile)) {
            FoldRow(stringResource(R.string.settings_name), R.drawable.ic_me, settings.riderName) { Name(settings, onChange) }
            FoldRow(stringResource(R.string.settings_language), R.drawable.ic_globe, settings.language.title()) {
                Segments(Language.entries.map { it to it.title() }, settings.language, { language -> onChange { it.copy(language = language) } })
            }
            PlainRow {
                Text(stringResource(R.string.settings_theme), style = Type.strong)
                Segments(ThemeChoice.entries.map { it to it.title() }, settings.theme, { theme -> onChange { it.copy(theme = theme) } })
            }
            PlainRow {
                Text(stringResource(R.string.settings_size), style = Type.strong)
                Segments(SIZE_CHOICES.map { it to stringResource(R.string.percent, it) }, settings.sizePercent, { size -> onChange { it.copy(sizePercent = size) } })
                Hint(stringResource(R.string.settings_size_hint))
            }
        }
        Group(title = stringResource(R.string.me_app)) {
            FoldRow(stringResource(R.string.settings_alerts), R.drawable.ic_bell, stringResource(if (settings.alerts.speech) R.string.settings_alert_speech else R.string.me_alerts_tones)) {
                AlertSwitches(settings.alerts, ui.voiceInstalled, onChange)
            }
            FoldRow(stringResource(R.string.settings_screen), R.drawable.ic_lock) { ScreenSwitches(settings, onChange) }
            LinkRow(stringResource(R.string.settings_server), R.drawable.ic_plug, { go(Place.Server) }, value = listOfNotNull(settings.server.title(), ui.channel).joinToString(" · "))
            FoldRow(stringResource(R.string.settings_advanced), R.drawable.ic_settings) { Advanced(settings, onChange, go) }
        }
        if (ui.joined) GloveButton(stringResource(R.string.action_leave), R.drawable.ic_leave, onLeave, Modifier.fillMaxWidth(), palette.danger)
        Hint(stringResource(R.string.app_name) + " " + version + " · " + stringResource(R.string.settings_license))
    }
}

@Composable
private fun Language.title() = stringResource(
    when (this) {
        Language.System -> R.string.settings_automatic
        Language.English -> R.string.settings_english
        Language.Korean -> R.string.settings_korean
    },
)

@Composable
private fun ThemeChoice.title() = stringResource(
    when (this) {
        ThemeChoice.Auto -> R.string.settings_automatic
        ThemeChoice.Snow -> R.string.settings_snow
        ThemeChoice.Night -> R.string.settings_night
    },
)

@Composable
private fun Name(settings: AppSettings, onChange: Change) {
    var name by rememberSaveable(settings.riderName) { mutableStateOf(settings.riderName) }
    val problem = checkName(name)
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
}

@Composable
private fun AlertSwitches(alerts: Alerts, voiceInstalled: Boolean?, onChange: Change) {
    fun change(update: (Alerts) -> Alerts) = onChange { it.copy(alerts = update(it.alerts)) }
    SwitchRow(stringResource(R.string.settings_alert_speech), alerts.speech, { on -> change { it.copy(speech = on) } })
    if (alerts.speech && voiceInstalled == false) Notice(stringResource(R.string.settings_no_voice), LocalPalette.current.warn, R.drawable.ic_alert)
    SwitchRow(stringResource(R.string.settings_alert_signal), alerts.mySignal, { on -> change { it.copy(mySignal = on) } })
    SwitchRow(stringResource(R.string.settings_alert_connection), alerts.connection, { on -> change { it.copy(connection = on) } })
    SwitchRow(stringResource(R.string.settings_alert_riders), alerts.riders, { on -> change { it.copy(riders = on) } })
}

@Composable
private fun ScreenSwitches(settings: AppSettings, onChange: Change) {
    SwitchRow(stringResource(R.string.settings_keep_on), settings.keepScreenOn, { on -> onChange { it.copy(keepScreenOn = on) } })
    SwitchRow(stringResource(R.string.settings_over_lock), settings.overLockScreen, { on -> onChange { it.copy(overLockScreen = on) } })
    SwitchRow(stringResource(R.string.settings_bright), settings.brightSnow, { on -> onChange { it.copy(brightSnow = on) } })
    val never = stringResource(R.string.settings_never)
    NumberInput(
        stringResource(R.string.settings_auto_lock),
        settings.touch.autoLockS,
        AUTO_LOCK_S,
        { value -> onChange { it.copy(touch = it.touch.copy(autoLockS = value)) } },
        step = 5,
    ) { if (it == 0) never else stringResource(R.string.settings_seconds, it) }
}

/** Numbers that are right for almost everybody, and tools for when something does not work. */
@Composable
private fun Advanced(settings: AppSettings, onChange: Change, go: (Place) -> Unit) {
    val (touch, alerts) = settings.touch to settings.alerts
    NumberInput(stringResource(R.string.settings_weak), alerts.weakDbm, WEAK_MIN_DBM..WEAK_MAX_DBM, { value -> onChange { it.copy(alerts = it.alerts.withWeak(value)) } }) {
        stringResource(R.string.riders_dbm, it)
    }
    NumberInput(stringResource(R.string.settings_edge), alerts.edgeDbm, EDGE_MIN_DBM..alerts.weakDbm - 1, { value -> onChange { it.copy(alerts = it.alerts.withEdge(value)) } }) {
        stringResource(R.string.riders_dbm, it)
    }
    NumberInput(stringResource(R.string.settings_shortest), touch.shortestTouchMs, SHORTEST_TOUCH_MS, { value -> onChange { it.copy(touch = it.touch.copy(shortestTouchMs = value)) } }, step = 10) {
        stringResource(R.string.settings_ms, it)
    }
    NumberInput(stringResource(R.string.settings_edge_ignored), touch.edgeDp, EDGE_DP, { value -> onChange { it.copy(touch = it.touch.copy(edgeDp = value)) } }) {
        stringResource(R.string.settings_dp, it)
    }
    GloveButton(stringResource(R.string.settings_diagnostics), R.drawable.ic_info, { go(Place.Diagnostics) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    GloveButton(stringResource(R.string.settings_setup), R.drawable.ic_reload, { go(Place.Setup) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
}

private val AUTO_LOCK_S = 0..300
private val SHORTEST_TOUCH_MS = 0..100
private val EDGE_DP = 0..32
