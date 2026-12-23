package dev.wifivc.app.ui.music

import androidx.compose.ui.graphics.ImageBitmap
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.Player
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.QueueItem
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role
import kotlinx.coroutines.flow.map

internal const val SEEK_MS = 15_000L

data class NowPlaying(val title: String, val artist: String?, val addedBy: String, val durationMs: Long)

/** [mine]: this rider has added it and may remove it. */
data class MusicRow(val id: ULong, val title: String, val artist: String?, val addedBy: String, val mine: Boolean)

data class MusicUi(
    /** False when nobody can play music: there is no host and no DJ. */
    val available: Boolean,
    val isHost: Boolean,
    val role: Role?,
    val status: PlayerStatus,
    val now: NowPlaying?,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: Repeat,
    val votes: Int,
    val votesNeeded: Int,
    val voted: Boolean,
    val queue: List<MusicRow>,
    /** For these ears only. */
    val musicOn: Boolean,
    val musicVolume: Int,
    /** May press play, pause and so on for everybody. */
    val mayControl: Boolean,
    /** The app on the host phone that plays instead of the queue. */
    val app: OtherApp?,
    val canCapture: Boolean,
    /** Only for the host: Android tells us what the other app plays. */
    val appAllowed: Boolean,
    /** In the voice channel. Without it nobody can become the DJ. */
    val connected: Boolean = true,
    /** The known app that plays, or that the host has just chosen. */
    val look: MusicLook? = null,
    /** The known apps on this phone. */
    val apps: List<MusicLook> = emptyList(),
    /** The cover of the song. Only the phone that plays has it. */
    val art: ImageBitmap? = null,
) {
    /** A member knows the group PIN. */
    val isMember: Boolean get() = role == Role.MEMBER || role == Role.HOST
}

internal fun musicUi(room: RoomState, settings: AppSettings, positionMs: Long, voted: Boolean, canCapture: Boolean, appAllowed: Boolean, opened: MusicLook? = null): MusicUi {
    val player = room.player
    val hub = room.hub
    return MusicUi(
        available = hub != null || room.members.any { it.kind == MemberKind.DJ },
        isHost = hub?.isMine == true,
        role = hub?.role,
        status = player?.status ?: PlayerStatus.IDLE,
        now = player?.item?.toNow(),
        positionMs = positionMs,
        shuffle = player?.shuffle == true,
        repeat = player?.repeat ?: Repeat.OFF,
        votes = player?.skipVotes?.toInt() ?: 0,
        votesNeeded = player?.skipVotesNeeded?.toInt() ?: 0,
        voted = voted,
        queue = room.queue.map { MusicRow(it.id, it.track.title, it.track.artist, it.addedBy, mine = it.addedById == hub?.myId) },
        musicOn = settings.musicOn,
        musicVolume = settings.musicVolume,
        mayControl = hub != null && (hub.isMine || (hub.ridersControl && hub.role == Role.MEMBER)),
        app = room.app,
        canCapture = canCapture,
        appAllowed = appAllowed,
        connected = room.link == Link.Connected,
        // Until the app plays something, only the host knows which one it will be.
        look = room.app?.let { app -> if (app.name == null) opened else musicLook(app.name) },
    )
}

private fun QueueItem.toNow() = NowPlaying(track.title, track.artist, addedBy, track.durationMs.toLong())

/** Where the song is: the position of the last update plus the time since then, while it plays. */
internal fun countedPosition(player: Player?, arrivedAt: Long, now: Long): Long {
    val item = player?.item ?: return 0
    val length = item.track.durationMs.toLong()
    val passed = if (player.status == PlayerStatus.PLAYING) now - arrivedAt else 0L
    val position = (player.positionMs.toLong() + passed).coerceAtLeast(0L)
    return if (length > 0) position.coerceAtMost(length) else position
}

/** Takes the moment when a changed player arrives, on a clock that never jumps. */
internal class ProgressClock(private val now: () -> Long) {
    private var player: Player? = null
    private var arrivedAt = 0L

    fun positionMs(current: Player?): Long {
        if (current != player) {
            player = current
            arrivedAt = now()
        }
        return countedPosition(player, arrivedAt, now())
    }
}

internal fun seekTarget(positionMs: Long, by: Long, lengthMs: Long): Long {
    val target = (positionMs + by).coerceAtLeast(0L)
    return if (lengthMs > 0) target.coerceAtMost(lengthMs) else target
}

/** The new place of a row in the queue, or null when it cannot move that way. */
internal fun moveTarget(index: Int, by: Int, size: Int): UInt? = (index + by).takeIf { it in 0 until size }?.toUInt()

/** For example "3:05". */
internal fun clockText(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
}
