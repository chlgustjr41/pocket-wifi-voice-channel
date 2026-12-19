package dev.wifivc.app.ui.diagnostics

import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.network.WifiState
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.ConnectionStats
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.Role

/** Only numbers and names. No password, no PIN and no token is ever in here. */
data class DiagnosticsUi(
    val link: Link,
    val server: String,
    val certificate: String?,
    val stats: ConnectionStats?,
    val path: SoundPath,
    val earwear: String?,
    val phoneMic: Boolean,
    val wifiAddress: String?,
    val signalDbm: Int?,
    val battery: Int?,
    val hubName: String?,
    val role: Role?,
    val host: HostStatus?,
    /** The newest line first. */
    val log: List<String>,
)

internal fun diagnosticsUi(
    room: RoomState,
    settings: AppSettings,
    audio: AudioView,
    wifi: WifiState?,
    signalDbm: Int?,
    battery: Int?,
    stats: ConnectionStats?,
    host: HostStatus?,
    log: List<String>,
) = DiagnosticsUi(
    link = room.link,
    server = "${settings.server.host}:${settings.server.port}",
    certificate = room.fingerprint ?: settings.server.fingerprint,
    stats = stats,
    path = audio.path,
    earwear = audio.earwear,
    phoneMic = audio.phoneMic,
    wifiAddress = wifi?.address,
    signalDbm = signalDbm,
    battery = battery,
    hubName = room.hub?.hostName,
    role = room.hub?.role,
    host = host,
    log = log.asReversed(),
)

/** What "Save as a file" writes. It is for people who help, so it is plain English. */
internal fun DiagnosticsUi.fileText(): String = buildString {
    appendLine("WiFiVC diagnostics")
    appendLine("link: ${link::class.simpleName}")
    appendLine("server: $server")
    appendLine("certificate: ${certificate?.take(CERTIFICATE_CHARS) ?: "-"}")
    stats?.let { appendLine("transport: ${if (it.udp) "UDP" else "TCP"}, delay ${it.pingMs} ms, received ${it.received}, late ${it.late}, lost ${it.lost}") }
    appendLine("sound path: $path, device: ${earwear ?: "phone"}, microphone: ${if (phoneMic) "phone" else "earwear"}")
    appendLine("wifi: ${wifiAddress ?: "-"}, signal ${signalDbm ?: "-"} dBm, battery ${battery ?: "-"} %")
    appendLine("hub: ${hubName ?: "-"}, role: ${role ?: "-"}")
    host?.let {
        appendLine("host: songs ${it.songs}, listeners ${it.listeners}, dj online ${it.djOnline}, music ${it.musicBitrate} bit/s, server limit ${it.serverLimit} bit/s, missed ${it.missedFrames}, load ${it.loadPercent} %")
    }
    appendLine()
    appendLine("log, newest first:")
    log.forEach(::appendLine)
}

private const val CERTIFICATE_CHARS = 16
