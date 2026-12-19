package dev.wifivc.app.ui.setup

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.CheckPhase
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.ui.Place
import dev.wifivc.app.ui.components.AppIcon
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Choices
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.ride.rememberMicrophoneQuestion
import dev.wifivc.app.ui.settings.checkName
import dev.wifivc.app.ui.settings.text
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type

internal class SetupActions(
    val setLanguage: (Language) -> Unit,
    val setName: (String) -> Unit,
    val setHost: (String) -> Unit,
    val setPassword: (String) -> Unit,
    val allowMic: () -> Unit,
    val allowNotifications: () -> Unit,
    val allowBattery: () -> Unit,
    val startCheck: () -> Unit,
    val back: () -> Unit,
    val next: () -> Unit,
    val finish: () -> Unit,
)

/** The first start, and again when the rider asks for it. */
@Composable
fun SetupScreen(go: (Place) -> Unit, onDone: () -> Unit, model: SetupViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose { }
    }
    val askMic = rememberMicrophoneQuestion(model::refresh)
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.refresh() }
    val actions = SetupActions(
        setLanguage = model::setLanguage,
        setName = model::setName,
        setHost = model::setHost,
        setPassword = model::setPassword,
        allowMic = askMic,
        allowNotifications = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
        allowBattery = { context.askBatteryException() },
        startCheck = model::startCheck,
        back = model::back,
        next = model::next,
        finish = { model.finish(onDone) },
    )
    ui?.let { SetupContent(it, actions, go) }
}

/** Our own app is not a battery drain here: it must keep the voice channel alive in a pocket. */
@SuppressLint("BatteryLife")
private fun Context.askBatteryException() =
    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

@Composable
internal fun SetupContent(ui: SetupUi, actions: SetupActions, go: (Place) -> Unit) {
    val step = ui.form.step
    Screen(stringResource(R.string.setup_title), onBack = null) {
        Text(stringResource(R.string.setup_step, step, SETUP_STEPS), style = Type.title)
        when (step) {
            1 -> Welcome(ui, actions)
            NAME_STEP -> Name(ui, actions)
            3 -> Permissions(ui, actions)
            SERVER_STEP -> Server(ui, actions, go)
            5 -> Check(ui, actions)
            else -> Gloves(ui)
        }
        if (step < SETUP_STEPS) {
            MainButton(stringResource(R.string.setup_next), R.drawable.ic_forward, actions.next, enabled = ui.form.canGoOn)
        } else {
            MainButton(stringResource(R.string.setup_finish), R.drawable.ic_check, actions.finish)
        }
        if (step > 1) GloveButton(stringResource(R.string.back), R.drawable.ic_back, actions.back, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

@Composable
private fun Welcome(ui: SetupUi, actions: SetupActions) {
    Text(stringResource(R.string.setup_welcome), style = Type.title)
    Text(stringResource(R.string.setup_welcome_text))
    Text(stringResource(R.string.setup_language))
    Choices(
        listOf(
            Triple(Language.System, stringResource(R.string.settings_automatic), null),
            Triple(Language.English, stringResource(R.string.settings_english), null),
            Triple(Language.Korean, stringResource(R.string.settings_korean), null),
        ),
        ui.language,
        actions.setLanguage,
    )
}

@Composable
private fun Name(ui: SetupUi, actions: SetupActions) {
    val name = ui.form.name
    Text(stringResource(R.string.setup_name_why))
    Field(
        stringResource(R.string.settings_name),
        name,
        actions.setName,
        hint = stringResource(R.string.settings_name_hint),
        error = checkName(name)?.takeIf { name.isNotEmpty() }?.text(),
    )
}

@Composable
private fun Permissions(ui: SetupUi, actions: SetupActions) {
    Text(stringResource(R.string.setup_permissions_text))
    val permissions = ui.permissions
    Permission(R.drawable.ic_mic, R.string.setup_mic, R.string.reason_microphone, permissions.microphone, actions.allowMic)
    permissions.notifications?.let {
        Permission(R.drawable.ic_bell, R.string.setup_notifications, R.string.setup_notifications_why, it, actions.allowNotifications)
    }
    Permission(R.drawable.ic_battery, R.string.setup_battery, R.string.setup_battery_why, permissions.battery, actions.allowBattery)
}

/** Never blocks the way on. */
@Composable
private fun Permission(@DrawableRes icon: Int, @StringRes title: Int, @StringRes why: Int, allowed: Boolean, onAllow: () -> Unit) {
    Card {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(icon)
            Text(stringResource(title), Modifier.weight(1f), style = Type.title)
        }
        Text(stringResource(why))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(if (allowed) R.drawable.ic_check else R.drawable.ic_alert)
            Text(stringResource(if (allowed) R.string.setup_allowed else R.string.setup_not_allowed), style = Type.strong)
        }
        if (!allowed) GloveButton(stringResource(R.string.setup_allow), null, onAllow, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

@Composable
private fun Server(ui: SetupUi, actions: SetupActions, go: (Place) -> Unit) {
    Text(stringResource(R.string.setup_server_text))
    Field(
        stringResource(R.string.server_address),
        ui.form.host,
        actions.setHost,
        error = if (ui.form.canGoOn) null else stringResource(R.string.server_address_error),
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )
    Field(
        stringResource(R.string.server_password),
        ui.form.password,
        actions.setPassword,
        hint = if (ui.hasPassword) stringResource(R.string.server_password_saved) else null,
        secret = true,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    GloveButton(stringResource(R.string.setup_server_more), R.drawable.ic_settings, { go(Place.Server) }, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
}

@Composable
private fun Check(ui: SetupUi, actions: SetupActions) {
    Text(stringResource(R.string.setup_check_text))
    when (ui.check) {
        CheckPhase.Idle -> {
            if (ui.permissions.microphone) {
                GloveButton(
                    stringResource(if (ui.tested) R.string.setup_check_again else R.string.setup_check_start),
                    R.drawable.ic_mic,
                    actions.startCheck,
                    Modifier.fillMaxWidth(),
                    height = Sizes.mainTouch,
                )
                if (ui.tested) Text(stringResource(R.string.setup_check_done))
            } else {
                Notice(stringResource(R.string.setup_check_needs_mic), LocalPalette.current.warn, R.drawable.ic_mic_off)
            }
        }
        CheckPhase.Listening -> Notice(stringResource(R.string.setup_check_listening), LocalPalette.current.main, R.drawable.ic_mic)
        CheckPhase.Playing -> Notice(stringResource(R.string.setup_check_playing), LocalPalette.current.talk, R.drawable.ic_headphones)
    }
}

@Composable
private fun Gloves(ui: SetupUi) {
    Text(stringResource(R.string.setup_gloves_1))
    Text(stringResource(R.string.setup_gloves_2))
    Card(title = stringResource(R.string.setup_key_title)) {
        Text(
            stringResource(
                when (ui.talkKey) {
                    TalkKey.VolumeUp -> R.string.setup_key_up
                    TalkKey.VolumeDown -> R.string.setup_key_down
                    TalkKey.None -> R.string.setup_key_none
                },
            ),
        )
        Hint(stringResource(R.string.setup_key_change))
    }
}
