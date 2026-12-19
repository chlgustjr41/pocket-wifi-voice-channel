package dev.wifivc.app.ui.router

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.core.Problem
import dev.wifivc.app.router.RouterBackup
import dev.wifivc.app.router.RouterLink
import dev.wifivc.app.router.WifiChange
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.ConfirmCard
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.Field
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Hint
import dev.wifivc.app.ui.components.MainButton
import dev.wifivc.app.ui.components.Notice
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.text
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.router.PromptSettings
import dev.wifivc.engine.router.RouterStatus
import dev.wifivc.engine.router.VoiceSettings
import dev.wifivc.engine.router.WifiSettings
import kotlinx.coroutines.delay

internal enum class RouterPage(@param:StringRes val title: Int, @param:DrawableRes val icon: Int) {
    Overview(R.string.router_title, R.drawable.ic_router),
    Setup(R.string.router_setup, R.drawable.ic_check),
    Wifi(R.string.router_wifi, R.drawable.ic_signal),
    Devices(R.string.router_devices, R.drawable.ic_users),
    Voice(R.string.router_voice, R.drawable.ic_mic),
    Prompt(R.string.router_prompt, R.drawable.ic_bell),
    Backup(R.string.router_backup, R.drawable.ic_download),
    Admin(R.string.router_admin, R.drawable.ic_globe),
}

internal class RouterActions(
    val signIn: (address: String, password: String) -> Unit,
    val signOut: () -> Unit,
    val trust: (key: String) -> Unit,
    val forgetChange: () -> Unit,
    val reboot: () -> Unit,
    val watchDevices: suspend () -> Unit,
    val loadWifi: () -> Unit,
    val changeWifi: (WifiSettings) -> Unit,
    val loadVoice: () -> Unit,
    val changeVoice: (VoiceSettings) -> Unit,
    val restartVoice: () -> Unit,
    val loadPrompt: () -> Unit,
    val changePrompt: (PromptSettings) -> Unit,
    val makeBackup: () -> Unit,
    val restore: (RouterBackup) -> Unit,
    val setUp: (VoiceSettings) -> Unit,
    val openWebPage: () -> Unit,
    val closeWebPage: () -> Unit,
)

@Composable
fun RouterScreen(onBack: () -> Unit, model: RouterViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() } }
    val actions = RouterActions(
        signIn = model::signIn,
        signOut = model::signOut,
        trust = model::trust,
        forgetChange = model::forgetChange,
        reboot = model::reboot,
        watchDevices = model::watchDevices,
        loadWifi = model::loadWifi,
        changeWifi = model::changeWifi,
        loadVoice = model::loadVoice,
        changeVoice = model::changeVoice,
        restartVoice = model::restartVoice,
        loadPrompt = model::loadPrompt,
        changePrompt = model::changePrompt,
        makeBackup = model::makeBackup,
        restore = model::restore,
        setUp = model::setUp,
        openWebPage = model::openWebPage,
        closeWebPage = model::closeWebPage,
    )
    ui?.let { RouterContent(it, actions, onBack) }
}

@Composable
internal fun RouterContent(ui: RouterUi, actions: RouterActions, onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(RouterPage.Overview) }
    val back = { if (page == RouterPage.Overview) onBack() else page = RouterPage.Overview }
    BackHandler(enabled = page != RouterPage.Overview) { back() }
    if (page == RouterPage.Admin) {
        AdminPage(ui.webPage, actions, back)
        return
    }
    Screen(stringResource(page.title), back) {
        ui.change?.let { ChangeCard(it, actions.forgetChange) }
        when (page) {
            RouterPage.Overview -> Overview(ui, actions) { page = it }
            RouterPage.Setup -> SetupPage(ui, actions, toWifi = { page = RouterPage.Wifi })
            RouterPage.Wifi -> WifiPage(ui, actions)
            RouterPage.Devices -> DevicesPage(ui.pages.devices, actions)
            RouterPage.Voice -> VoicePage(ui, actions)
            RouterPage.Prompt -> PromptPage(ui.pages, actions)
            RouterPage.Backup -> BackupPage(ui.pages, actions)
            RouterPage.Admin -> Unit
        }
    }
}

@Composable
private fun Overview(ui: RouterUi, actions: RouterActions, open: (RouterPage) -> Unit) {
    when (val link = ui.link) {
        RouterLink.SignedOut -> SignInCard(ui.pages.address, problem = null, actions.signIn)
        RouterLink.Connecting -> Notice(stringResource(R.string.router_connecting), LocalPalette.current.card, R.drawable.ic_reload)
        is RouterLink.Failed -> FailedCard(ui, link.problem, actions)
        is RouterLink.Open -> {
            StatusCard(link.status)
            Pages(link.status, open)
            More(ui.pages.busy, actions)
        }
    }
}

@Composable
private fun SignInCard(known: String, problem: Problem?, signIn: (String, String) -> Unit) {
    var address by rememberSaveable(known) { mutableStateOf(known) }
    // Not saveable: Android would write it to the disk.
    var password by remember { mutableStateOf("") }
    val ready = address.isNotBlank() && password.isNotEmpty()
    val go = { signIn(address, password) }
    Card(title = stringResource(R.string.router_sign_in)) {
        Text(stringResource(R.string.router_sign_in_why))
        Field(stringResource(R.string.server_address), address, { address = it }, keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
        Field(
            stringResource(R.string.router_admin_password),
            password,
            { password = it },
            hint = stringResource(R.string.router_password_hint),
            error = problem?.text(),
            secret = true,
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            actions = KeyboardActions(onGo = { if (ready) go() }),
        )
        MainButton(stringResource(R.string.router_sign_in), R.drawable.ic_unlock, go, enabled = ready)
    }
}

@Composable
private fun FailedCard(ui: RouterUi, problem: Problem, actions: RouterActions) {
    val palette = LocalPalette.current
    when (problem) {
        Problem.RouterPassword -> SignInCard(ui.pages.address, problem, actions.signIn)
        is Problem.RouterKey -> Card(title = stringResource(R.string.router_key_title), paint = palette.warn) {
            Text(stringResource(R.string.router_key_why))
            Text(problem.seen, style = Type.hint)
            GloveButton(stringResource(R.string.router_key_trust), R.drawable.ic_check, { actions.trust(problem.seen) }, Modifier.fillMaxWidth(), paint = palette.danger)
            Text(stringResource(R.string.router_key_hint), style = Type.hint)
        }
        else -> {
            Notice(problem.text(), palette.warn, R.drawable.ic_alert)
            Hint(stringResource(R.string.router_tries_again))
            GloveButton(stringResource(R.string.router_sign_out), R.drawable.ic_leave, actions.signOut, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun StatusCard(status: RouterStatus) {
    Card(title = status.model.ifEmpty { stringResource(R.string.router_title) }) {
        if (!status.hasFiles) {
            Text(stringResource(R.string.router_not_set_up))
            return@Card
        }
        Fact(stringResource(R.string.router_voice), stringResource(if (status.voiceRuns) R.string.router_runs else R.string.router_stopped))
        Fact(stringResource(R.string.router_prompt), stringResource(if (status.promptActive) R.string.router_on else R.string.router_off))
        Fact(stringResource(R.string.router_internet), stringResource(if (status.uplink != null) R.string.router_internet_yes else R.string.router_internet_no))
        status.hubUrl?.let { Fact(stringResource(R.string.router_page), it.removePrefix("http://")) }
        Fact(stringResource(R.string.router_load), stringResource(R.string.percent, (status.load * 100).toInt()))
        Fact(stringResource(R.string.router_memory), stringResource(R.string.host_mb, (status.memoryFreeKb / 1024u).toInt()))
        Fact(stringResource(R.string.router_storage), stringResource(R.string.host_mb, (status.storageFreeKb / 1024u).toInt()))
        Fact(stringResource(R.string.router_uptime), uptime(status.uptimeS.toLong()))
        Fact(stringResource(R.string.router_firmware), status.firmware)
    }
}

@Composable
private fun uptime(seconds: Long): String {
    val minutes = (seconds / 60).toInt()
    return stringResource(R.string.router_hours_minutes, minutes / 60, minutes % 60)
}

@Composable
private fun Pages(status: RouterStatus, open: (RouterPage) -> Unit) {
    if (!(status.hasFiles && status.hasVoice && status.hasPrompt)) {
        MainButton(stringResource(R.string.router_setup), RouterPage.Setup.icon, { open(RouterPage.Setup) })
        PageButton(RouterPage.Admin, open)
        return
    }
    listOf(RouterPage.Wifi, RouterPage.Devices, RouterPage.Voice, RouterPage.Prompt, RouterPage.Backup, RouterPage.Setup, RouterPage.Admin)
        .forEach { PageButton(it, open) }
}

@Composable
private fun PageButton(page: RouterPage, open: (RouterPage) -> Unit) =
    GloveButton(stringResource(page.title), page.icon, { open(page) }, Modifier.fillMaxWidth())

@Composable
private fun More(busy: Boolean, actions: RouterActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (asking) {
        ConfirmCard(
            stringResource(R.string.router_reboot_ask),
            stringResource(R.string.router_reboot),
            onYes = {
                asking = false
                actions.reboot()
            },
            onNo = { asking = false },
        )
        return
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Sizes.gap)) {
        GloveButton(stringResource(R.string.router_reboot), R.drawable.ic_reload, { asking = true }, Modifier.weight(1f), enabled = !busy)
        GloveButton(stringResource(R.string.router_sign_out), R.drawable.ic_leave, actions.signOut, Modifier.weight(1f))
    }
}

/** What happens after a Wi-Fi change, on every page. */
@Composable
private fun ChangeCard(change: WifiChange, onClose: () -> Unit) {
    val palette = LocalPalette.current
    when (change) {
        is WifiChange.Waiting -> WaitingCard(change)
        WifiChange.Kept -> Card(paint = palette.main) {
            Text(stringResource(R.string.router_wifi_kept), style = Type.strong)
            GloveButton(stringResource(R.string.close), R.drawable.ic_check, onClose, Modifier.fillMaxWidth())
        }
        WifiChange.Undone -> Card(paint = palette.warn) {
            Text(stringResource(R.string.router_wifi_undone), style = Type.strong)
            GloveButton(stringResource(R.string.close), R.drawable.ic_check, onClose, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun WaitingCard(change: WifiChange.Waiting) {
    val context = LocalContext.current
    var left by remember(change) { mutableIntStateOf(change.secondsLeft()) }
    LaunchedEffect(change) {
        while (left > 0) {
            delay(500)
            left = change.secondsLeft()
        }
    }
    Card(title = stringResource(R.string.router_wifi_waiting), paint = LocalPalette.current.warn) {
        Text(stringResource(R.string.router_wifi_left, left))
        if (change.isNewNetwork) {
            Text(stringResource(R.string.router_wifi_join, change.wifi.ssid))
            MainButton(stringResource(R.string.router_wifi_save_here), R.drawable.ic_phone, { context.addNetwork(change.wifi) })
        }
    }
}

private fun WifiChange.Waiting.secondsLeft(): Int = ((endsAt - SystemClock.elapsedRealtime()) / 1000).toInt().coerceAtLeast(0)

/** Android asks the rider, and then joins the network like any other saved one. */
private fun Context.addNetwork(wifi: WifiSettings) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val network = WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).setWpa2Passphrase(wifi.password).setIsHiddenSsid(wifi.hidden).build()
        Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network))
    } else {
        Intent(Settings.ACTION_WIFI_SETTINGS)
    }
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
