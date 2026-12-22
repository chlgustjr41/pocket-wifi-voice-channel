package dev.wifivc.app.ui.ride

import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.room.canChat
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
import dev.wifivc.engine.model.RunState

/** The one word at the top. The first that fits, from bad to good. */
enum class RideStatus { Offline, Connecting, Lost, Failed, SignalEdge, SignalWeak, Silent, Muted, Connected }

/** What the talk zone is right now. */
sealed interface Zone {
    /** Not connected: the zone is the button to join. */
    data class Join(val server: Server) : Zone
    data object Joining : Zone

    /** Nothing helps before the phone is on the Wi-Fi of the group. */
    data class WrongWifi(val problem: WifiProblem) : Zone
    data class Trouble(val problem: LinkProblem) : Zone

    /** Android does not let us use the microphone yet. */
    data object AllowMic : Zone
    data class Muted(val deafened: Boolean) : Zone
    data class Talk(val mode: TalkMode, val onAir: Boolean) : Zone
}

/** The music on the home screen: what plays, the buttons for everybody, and the volume for these ears. */
sealed interface MusicBar {
    data object NoDj : MusicBar

    data class Music(
        /** Null when nothing plays, or when it is not known. */
        val title: String?,
        val buttons: MusicButtons,
        val playing: Boolean,
        val on: Boolean,
        val level: Int,
    ) : MusicBar
}

enum class MusicButtons {
    /** Play, pause and next, for everybody. */
    Player,

    /** The queue is empty, and this is the host. */
    Choose,

    /** This rider may not control the music, or nobody can. Then there is an on and off for these ears. */
    Mine,
}

/** My own way down. [since] is the time of the start on the clock of this phone. */
data class RunUi(val racing: Boolean, val state: RunState, val since: Long? = null)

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
    val muted: Boolean,
    val deafened: Boolean,
    /** Null while the chat, which carries the words, is not there. */
    val run: RunUi?,
) {
    val isConnected: Boolean get() = status >= RideStatus.SignalEdge
}

/** Values of the phone that do not come from the voice channel. */
data class PhoneView(val signalDbm: Int? = null, val battery: Int? = null, val mayRecord: Boolean = true, val wifi: WifiProblem? = null)

internal fun rideUi(room: RoomState, settings: AppSettings, audio: AudioView, phone: PhoneView, unread: Int) = RideUi(
    status = status(room),
    hostName = room.hub?.hostName,
    signalDbm = phone.signalDbm,
    battery = phone.battery,
    audioMode = settings.audioMode,
    audio = audio,
    riders = room.members.filter { it.kind != MemberKind.DJ && it.id != room.myId && it.channelId != null && it.channelId == room.channelId },
    zone = zone(room, settings, phone),
    music = music(room, settings),
    unread = unread,
    muted = room.muted,
    deafened = room.deafened,
    run = run(room),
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

private fun zone(room: RoomState, settings: AppSettings, phone: PhoneView): Zone = when (val link = room.link) {
    Link.Offline -> Zone.Join(settings.server)
    Link.Connecting, Link.Waiting -> phone.wifi?.let(Zone::WrongWifi) ?: Zone.Joining
    is Link.Failed -> phone.wifi?.takeIf { link.problem == LinkProblem.NoAnswer }?.let(Zone::WrongWifi) ?: Zone.Trouble(link.problem)
    Link.Connected -> when {
        !phone.mayRecord -> Zone.AllowMic
        room.muted || room.deafened -> Zone.Muted(room.deafened)
        else -> Zone.Talk(settings.talk.mode, room.talking)
    }
}

private fun run(room: RoomState): RunUi? {
    if (!room.hub?.role.canChat || room.link != Link.Connected) return null
    val me = room.members.firstOrNull { it.id == room.myId } ?: return null
    return RunUi(racing = room.race != null, state = me.run)
}

private fun music(room: RoomState, settings: AppSettings): MusicBar {
    val hub = room.hub
    if (hub?.isMine != true && room.members.none { it.kind == MemberKind.DJ }) return MusicBar.NoDj
    val title = room.player?.item?.track?.title
    val mayControl = hub != null && (hub.isMine || hub.ridersControl && hub.role.canChat) && room.app.hasButtons
    val buttons = when {
        !mayControl -> MusicButtons.Mine
        title != null -> MusicButtons.Player
        hub.isMine && room.app == null -> MusicButtons.Choose
        else -> MusicButtons.Mine
    }
    return MusicBar.Music(title, buttons, room.player?.status == PlayerStatus.PLAYING, settings.musicOn, settings.musicLevel)
}
