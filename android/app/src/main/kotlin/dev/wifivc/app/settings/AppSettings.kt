package dev.wifivc.app.settings

import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.ChatKeep
import kotlinx.serialization.Serializable

enum class Language(val tag: String?) { System(null), English("en"), Korean("ko") }

enum class ThemeChoice { Auto, Snow, Night }

/** Which microphone and which sound quality to use. */
enum class AudioMode {
    /** Microphone and sound of the earwear, in call quality. */
    Earwear,

    /** Microphone of the phone, earwear in music quality. */
    PhoneMic,

    /** Music quality, and call quality only while talking. */
    Auto,
}

enum class TalkKey { None, VolumeUp, VolumeDown }

@Serializable
data class TalkChoice(
    val mode: TalkMode = TalkMode.HOLD,
    val thresholdDb: Int = NORMAL_DB,
    /** The microphone stays open this long after the last word. */
    val holdMs: Int = NORMAL_HOLD_MS,
    val tapLimitS: Int = 60,
    val bitrate: Int = 32_000,
    val key: TalkKey = TalkKey.VolumeUp,
    val earwearButton: Boolean = true,
) {
    companion object {
        const val NORMAL_DB = -42
        const val NORMAL_HOLD_MS = 400

        /** For riding: wind must not open the microphone. */
        const val WIND_DB = -30
        const val WIND_HOLD_MS = 200
    }
}

@Serializable
data class Server(
    /** [SLOPE], [HOME] or a random id. */
    val id: String,
    /** Empty: the presets then have a translated name. */
    val label: String = "",
    val host: String,
    val port: Int = DEFAULT_PORT,
    /** The certificate that this phone has seen first. */
    val fingerprint: String? = null,
    /** The name of the Wi-Fi where this server has answered the last time. */
    val wifi: String? = null,
) {
    companion object {
        const val SLOPE = "slope"
        const val HOME = "home"
        const val DEFAULT_PORT = 64738
    }
}

@Serializable
data class Alerts(
    val speech: Boolean = true,
    val mySignal: Boolean = true,
    val connection: Boolean = true,
    val riders: Boolean = true,
    val weakDbm: Int = -75,
    val edgeDbm: Int = -82,
)

/** For wet screens, sleeves and pockets. */
@Serializable
data class TouchGuard(
    val shortestTouchMs: Int = 40,
    val edgeDp: Int = 12,
    /** 0 never locks by itself. */
    val autoLockS: Int = 20,
)

@Serializable
data class HostChoice(
    val pin: String = "",
    val folders: List<String> = emptyList(),
    val musicBitrate: Int = 96_000,
    val duck: Boolean = true,
    val duckPercent: Int = 25,
    val maxUploadMb: Int = 30,
    val maxUploadsTotalMb: Int = 2048,
    val maxListeners: Int = 3,
    /** Members may use the player like the host, except for the volume. */
    val ridersControl: Boolean = true,
    val offerApp: Boolean = true,
    val chatKeep: ChatKeep = ChatKeep.ALWAYS,
    /** The length of the race course in metres. 0 when it is not known. */
    val courseM: Int = 0,
    /** The router sends everybody who opens slope.lan to this phone. */
    val shortAddress: Boolean = false,
)

@Serializable
data class RouterChoice(
    /** Empty for the router of the Wi-Fi that the phone is on. */
    val address: String = "",
    /** The key that this phone has seen first. */
    val key: String = "",
)

@Serializable
data class AppSettings(
    val setupDone: Boolean = false,
    val riderName: String = "",
    val language: Language = Language.System,
    val theme: ThemeChoice = ThemeChoice.Auto,
    val brightSnow: Boolean = true,
    val keepScreenOn: Boolean = true,
    val overLockScreen: Boolean = true,
    val servers: List<Server> = listOf(
        Server(Server.SLOPE, host = "192.168.8.1"),
        Server(Server.HOME, host = ""),
    ),
    val serverId: String = Server.SLOPE,
    val audioMode: AudioMode = AudioMode.Earwear,
    val talk: TalkChoice = TalkChoice(),
    val alerts: Alerts = Alerts(),
    val touch: TouchGuard = TouchGuard(),
    val musicOn: Boolean = true,
    /** 0 to 10, where 5 is the normal level. */
    val musicLevel: Int = NORMAL_LEVEL,
    /** The same for riders, by name. Only those who differ from normal. */
    val riderLevels: Map<String, Int> = emptyMap(),
    val host: HostChoice = HostChoice(),
    val router: RouterChoice = RouterChoice(),
) {
    val server: Server get() = servers.first { it.id == serverId }

    companion object {
        const val NORMAL_LEVEL = 5
        const val MAX_LEVEL = 10
    }
}

/** From silent over normal to twice as loud. */
fun levelToGain(level: Int): Float = level.toFloat() / AppSettings.NORMAL_LEVEL
