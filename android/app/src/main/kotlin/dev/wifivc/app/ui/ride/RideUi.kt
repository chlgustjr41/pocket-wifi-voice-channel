package dev.wifivc.app.ui.ride

import androidx.compose.ui.semantics.role
import dev.wifivc.app.audio.AudioView
import dev.wifivc.app.audio.hasButtons
import dev.wifivc.app.network.WifiProblem
import dev.wifivc.app.network.WifiView
import dev.wifivc.app.room.canChat
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.settings.AudioMode
import dev.wifivc.app.settings.Server
import dev.wifivc.app.ui.riders.ChannelTile
import dev.wifivc.app.ui.riders.channelTiles
import dev.wifivc.engine.Link
import dev.wifivc.engine.LinkProblem
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.SignalLevel
import dev.wifivc.engine.TalkMode
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.Player
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.RunState

/** The one word at the top. The first that fits, from bad to good. */
enum class RideStatus { Offline, Connecting, Lost, Failed, SignalEdge, SignalWeak, Silent, Muted, Connected }

/** What the talk zone is right now. */
sealed interface Zone {
    /** Not connected: the zone is the button to join. */
    data class Join(val server: Server) : Zone
    data object Joining : Zone

    /** Nothing helps before the phone is on the Wi-Fi of the group. */
    data class WrongWifi(val problem: WifiProblem, val group: String?) : Zone
    data class Trouble(val problem: LinkProblem) : Zone

    /** Android does not let us use the microphone yet. */
    data object AllowMic : Zone
    data class Muted(val deafened: Boolean) : Zone
    data class Talk(val mode: TalkMode, val onAir: Boolean) : Zone
}

/** The music on the Ride screen: what plays, the buttons for everybody, and the volume for these ears. */
sealed interface MusicBar {
    data object NoDj : MusicBar

    data class Music(
        /** Null when nothing plays, or when it is not known. */
        val title: String?,
        val artist: String?,
        val buttons: MusicButtons,
        val playing: Boolean,
        /** Null when another app plays, which has its own order. */
        val order: Order?,
        /** Null for the host, who plays the music and has the volume in the music app. */
        val volume: Volume?,
        val lengthMs: Long = 0,
        /** The songs after this one. */
        val next: List<NextSong> = emptyList(),
    ) : MusicBar

    /** [jump] plays it now. Null where that is not possible. */
    data class NextSong(val title: String, val artist: String?, val jump: String?)

    data class Volume(val on: Boolean, val level: Int)

    data class Order(val shuffle: Boolean, val repeat: Repeat)
}

enum class MusicButtons {
    /** Play, pause and next, for everybody. */
    Player,

    /** Nothing plays, or this rider may not control the music, or nobody can. */
    None,
}

/** My own way down. [since] is the time of the start in milliseconds since 1970, on the clock of this phone. */
data class RunUi(val racing: Boolean, val state: RunState, val since: Long? = null)

data class RideUi(
    val status: RideStatus,
    val channels: List<ChannelTile>,
    val wifi: WifiView,
    val signalDbm: Int?,
    val audioMode: AudioMode,
    val audio: AudioView,
    /** Everybody in this channel. My own name is the first. */
    val riders: List<Member>,
    /** The music as one of the tiles. The host reaches it from every channel. */
    val dj: Member?,
    /** What the host sets for the DJ. Null for everybody else. */
    val djChoice: HostChoice?,
    val myId: String?,
    /** How loud I hear the riders whose volume differs from normal, by name. */
    val volumes: Map<String, Int>,
    val micVolume: Int,
    val zone: Zone,
    val music: MusicBar,
    val unread: Int,
    val muted: Boolean,
    val deafened: Boolean,
    /** Null while the chat, which carries the words, is not there. */
    val run: RunUi?,
    val race: Race?,
    /** The leaderboards before it, the newest first. */
    val races: List<Race>,
    val iAmHost: Boolean,
) {
    /** The DJ comes right after me, so that it is always in the same place and stays in sight above its panel. */
    val tiles: List<Member> get() = riders.take(1) + listOfNotNull(dj) + riders.drop(1)

    /** The voice channel that this rider is in. */
    val channel: String? get() = channels.firstOrNull { it.mine }?.name
    val isConnected: Boolean get() = status >= RideStatus.SignalEdge
    val rightWifi: Boolean get() = wifi.problem == null && (isConnected || wifi.name != null && wifi.name == wifi.group)
}

/** Values of the phone that do not come from the voice channel. */
data class PhoneView(val signalDbm: Int? = null, val mayRecord: Boolean = true, val wifi: WifiView = WifiView())

internal fun rideUi(room: RoomState, settings: AppSettings, audio: AudioView, phone: PhoneView, unread: Int) = RideUi(
    status = status(room),
    channels = channelTiles(room),
    // Where the voice works, the Wi-Fi is right.
    wifi = if (room.link == Link.Connected) phone.wifi.copy(problem = null) else phone.wifi,
    signalDbm = phone.signalDbm,
    audioMode = settings.audioMode,
    audio = audio,
    riders = room.members.filter { it.kind != MemberKind.DJ && it.channelId != null && it.channelId == room.channelId }.sortedBy { it.id != room.myId },
    dj = room.members.firstOrNull { it.kind == MemberKind.DJ && (room.hub?.isMine == true || it.channelId != null && it.channelId == room.channelId) },
    djChoice = settings.host.takeIf { room.hub?.isMine == true },
    myId = room.myId,
    volumes = settings.riderVolumes,
    micVolume = settings.micVolume,
    zone = zone(room, settings, phone),
    music = music(room, settings),
    unread = unread,
    muted = room.muted,
    deafened = room.deafened,
    run = run(room),
    race = room.race,
    races = room.races,
    iAmHost = room.hub?.isMine == true,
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
    Link.Connecting, Link.Waiting -> phone.wifi.zone() ?: Zone.Joining
    is Link.Failed -> phone.wifi.zone()?.takeIf { link.problem == LinkProblem.NoAnswer } ?: Zone.Trouble(link.problem)
    Link.Connected -> when {
        !phone.mayRecord -> Zone.AllowMic
        room.muted || room.deafened -> Zone.Muted(room.deafened)
        else -> Zone.Talk(settings.talk.mode, room.talking)
    }
}

private fun WifiView.zone() = problem?.let { Zone.WrongWifi(it, group) }

private fun run(room: RoomState): RunUi? {
    if (!room.hub?.role.canChat || room.link != Link.Connected) return null
    val me = room.members.firstOrNull { it.id == room.myId } ?: return null
    return RunUi(racing = room.race != null, state = me.run, since = me.runSince?.toLong())
}

private fun music(room: RoomState, settings: AppSettings): MusicBar {
    val hub = room.hub
    if (hub?.isMine != true && room.members.none { it.kind == MemberKind.DJ }) return MusicBar.NoDj
    val track = room.player?.item?.track
    val title = track?.title
    val mayControl = hub != null && (hub.isMine || hub.ridersControl && hub.role.canChat) && room.app.hasButtons
    val buttons = if (mayControl && title != null) MusicButtons.Player else MusicButtons.None
    val volume = if (hub?.isMine == true) null else MusicBar.Volume(settings.musicOn, settings.musicVolume)
    val order = room.player?.takeIf { room.app == null }?.let { MusicBar.Order(it.shuffle, it.repeat) }
    return MusicBar.Music(
        title,
        track?.artist,
        buttons,
        room.player?.status == PlayerStatus.PLAYING,
        order,
        volume,
        track?.durationMs?.toLong() ?: 0,
        nextSongs(room, mayControl),
    )
}

private const val NEXT_SONGS = 5

private fun nextSongs(room: RoomState, mayControl: Boolean): List<MusicBar.NextSong> {
    val app = room.app ?: return room.queue.take(NEXT_SONGS).map { MusicBar.NextSong(it.track.title, it.track.artist, jump = null) }
    val now = app.playlist.indexOfFirst { it.id == app.current }
    // Without the song of now nobody knows what comes next.
    if (now < 0) return emptyList()
    return app.playlist.drop(now + 1).take(NEXT_SONGS).map { MusicBar.NextSong(it.title, it.artist, it.id.takeIf { mayControl }) }
}
