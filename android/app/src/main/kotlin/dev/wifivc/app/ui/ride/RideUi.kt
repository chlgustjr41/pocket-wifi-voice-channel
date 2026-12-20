package dev.wifivc.app.ui.ride

import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.Server
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerStatus

/** The one word at the top. The first that fits, from bad to good. */
enum class RideStatus { Offline, Connecting, Lost, Failed, SignalEdge, SignalWeak, Silent, Muted, Connected }

/** What the talk zone is right now. */
sealed interface Zone {
    /** Not connected: the zone is the button to join. */
    data class Join(val server: Server) : Zone
    data object Joining : Zone
    data class Trouble(val problem: LinkProblem) : Zone

    /** Android does not let us use the microphone yet. */
    data object AllowMic : Zone
    data class Muted(val deafened: Boolean) : Zone
    data class Talk(val mode: TalkMode, val onAir: Boolean) : Zone
}

/** The bar with the music between the riders and the talk zone. */
sealed interface MusicBar {
    data object NoDj : MusicBar

    /** For the host: an app plays that cannot be controlled from here. */
    data object OtherSound : MusicBar

    /** For the host: play and pause for everybody. */
    data class Host(val title: String?, val playing: Boolean) : MusicBar

    /** For riders: on and off for these ears only. */
    data class Rider(val title: String?, val on: Boolean) : MusicBar
}

data class RideUi(
    val status: RideStatus,
    val hostName: String?,
    val signalDbm: Int?,
    val battery: Int?,
    val audioMode: AudioMode,
    val audio: AudioView,
    val riders: List<Member>,
    val zone: Zone,
    val music: MusicBar,
    val unread: Int,
) {
    val isConnected: Boolean get() = status >= RideStatus.SignalEdge
}

/** Values of the phone that do not come from the voice channel. */
data class PhoneView(val signalDbm: Int? = null, val battery: Int? = null, val mayRecord: Boolean = true)

internal fun rideUi(room: RoomState, settings: AppSettings, audio: AudioView, phone: PhoneView, unread: Int) = RideUi(
    status = status(room),
    hostName = room.hub?.hostName,
    signalDbm = phone.signalDbm,
    battery = phone.battery,
    audioMode = settings.audioMode,
    audio = audio,
    riders = room.members.filter { it.kind != MemberKind.DJ && it.id != room.myId && it.channelId != null && it.channelId == room.channelId },
    zone = zone(room, settings, phone.mayRecord),
    music = music(room, settings),
    unread = unread,
)

private fun status(room: RoomState): RideStatus = when (room.link) {
    Link.Offline -> RideStatus.Offline
    Link.Connecting -> RideStatus.Connecting
    Link.Waiting -> RideStatus.Lost
    is Link.Failed -> RideStatus.Failed
    Link.Connected -> when {
        room.signal == SignalLevel.EDGE -> RideStatus.SignalEdge
        room.signal == SignalLevel.WEAK -> RideStatus.SignalWeak
        room.deafened -> RideStatus.Silent
        room.muted -> RideStatus.Muted
        else -> RideStatus.Connected
    }
}

private fun zone(room: RoomState, settings: AppSettings, mayRecord: Boolean): Zone = when (val link = room.link) {
    Link.Offline -> Zone.Join(settings.server)
    Link.Connecting, Link.Waiting -> Zone.Joining
    is Link.Failed -> Zone.Trouble(link.problem)
    Link.Connected -> when {
        !mayRecord -> Zone.AllowMic
        room.muted || room.deafened -> Zone.Muted(room.deafened)
        else -> Zone.Talk(settings.talk.mode, room.talking)
    }
}

private fun music(room: RoomState, settings: AppSettings): MusicBar {
    val song = room.player?.item?.track?.title
    return when {
        room.hub?.isMine == true && !room.app.hasButtons -> MusicBar.OtherSound
        room.hub?.isMine == true -> MusicBar.Host(song, room.player?.status == PlayerStatus.PLAYING)
        room.members.any { it.kind == MemberKind.DJ } -> MusicBar.Rider(song, settings.musicOn)
        else -> MusicBar.NoDj
    }
}
