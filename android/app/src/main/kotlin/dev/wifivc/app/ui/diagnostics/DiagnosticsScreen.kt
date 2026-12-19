package dev.wifivc.app.ui.diagnostics

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.R
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.ui.components.Card
import dev.wifivc.app.ui.components.Fact
import dev.wifivc.app.ui.components.GloveButton
import dev.wifivc.app.ui.components.Screen
import dev.wifivc.app.ui.components.shortPrint
import dev.wifivc.app.ui.components.title
import dev.wifivc.app.ui.theme.Sizes
import dev.wifivc.app.ui.theme.Type
import dev.wifivc.engine.Link
import dev.wifivc.engine.model.Role

@Composable
fun DiagnosticsScreen(onBack: () -> Unit, model: DiagnosticsViewModel = hiltViewModel()) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { chosen -> chosen?.let(model::save) }
    ui?.let { DiagnosticsContent(it, onSave = { file.launch(FILE_NAME) }, onBack) }
}

@Composable
internal fun DiagnosticsContent(ui: DiagnosticsUi, onSave: () -> Unit, onBack: () -> Unit) {
    val none = stringResource(R.string.diag_none)
    Screen(stringResource(R.string.diag_title), onBack) {
        Card(title = stringResource(R.string.diag_connection)) {
            Fact(stringResource(R.string.diag_state), ui.link.text())
            Fact(stringResource(R.string.diag_server), ui.server)
            Fact(stringResource(R.string.diag_certificate), ui.certificate?.shortPrint() ?: none)
            ui.stats?.let {
                Fact(stringResource(R.string.diag_transport), stringResource(if (it.udp) R.string.diag_udp else R.string.diag_tcp))
                Fact(stringResource(R.string.diag_delay), stringResource(R.string.diag_ms, it.pingMs.toInt()))
                Fact(stringResource(R.string.diag_received), it.received.toString())
                Fact(stringResource(R.string.diag_late), it.late.toString())
                Fact(stringResource(R.string.diag_lost), it.lost.toString())
            }
        }
        Card(title = stringResource(R.string.sound_title)) {
            Fact(stringResource(R.string.sound_quality), stringResource(if (ui.path == SoundPath.Call) R.string.sound_quality_call else R.string.sound_quality_music))
            Fact(stringResource(R.string.sound_you_hear), ui.earwear ?: stringResource(R.string.sound_phone))
            Fact(stringResource(R.string.sound_microphone), if (ui.phoneMic) stringResource(R.string.sound_phone) else ui.earwear.orEmpty())
        }
        Card(title = stringResource(R.string.diag_phone)) {
            Fact(stringResource(R.string.diag_wifi), ui.wifiAddress ?: none)
            Fact(stringResource(R.string.riders_signal), ui.signalDbm?.let { stringResource(R.string.riders_dbm, it) } ?: none)
            Fact(stringResource(R.string.riders_battery), ui.battery?.let { stringResource(R.string.percent, it) } ?: none)
        }
        Card(title = stringResource(R.string.diag_hub)) {
            Fact(stringResource(R.string.diag_hub_host), ui.hubName ?: none)
            Fact(stringResource(R.string.diag_role), ui.role?.let { stringResource(it.word()) } ?: none)
        }
        ui.host?.let { host ->
            Card(title = stringResource(R.string.host_on)) {
                Fact(stringResource(R.string.host_dj), stringResource(if (host.djOnline) R.string.host_dj_on else R.string.host_dj_off))
                Fact(stringResource(R.string.host_web_listeners), host.listeners.toString())
                Fact(stringResource(R.string.host_songs), host.songs.toString())
                Fact(stringResource(R.string.host_bitrate), stringResource(R.string.host_kbit, (host.musicBitrate / 1000u).toInt()))
                Fact(stringResource(R.string.host_limit), stringResource(R.string.host_kbit, (host.serverLimit / 1000u).toInt()))
                Fact(stringResource(R.string.host_missed), host.missedFrames.toString())
                Fact(stringResource(R.string.host_load), stringResource(R.string.percent, host.loadPercent.toInt()))
            }
        }
        Card(title = stringResource(R.string.diag_log)) {
            if (ui.log.isEmpty()) Text(none)
            ui.log.take(LOG_LINES).forEach { Text(it, style = Type.hint.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp)) }
        }
        GloveButton(stringResource(R.string.diag_save), R.drawable.ic_download, onSave, Modifier.fillMaxWidth(), height = Sizes.indoorTouch)
    }
}

@Composable
private fun Link.text(): String = when (this) {
    Link.Offline -> stringResource(R.string.status_offline)
    Link.Connecting -> stringResource(R.string.status_connecting)
    Link.Connected -> stringResource(R.string.status_connected)
    Link.Waiting -> stringResource(R.string.status_lost)
    is Link.Failed -> problem.title()
}

private fun Role.word(): Int = when (this) {
    Role.GUEST -> R.string.diag_role_guest
    Role.MEMBER -> R.string.diag_role_member
    Role.HOST -> R.string.diag_role_host
}

private const val LOG_LINES = 40
private const val FILE_NAME = "wifivc-diagnostics.txt"
