package dev.wifivc.app.ui.music

import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.Player
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.QueueItem
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role

internal const val SEEK_MS = 15_000L
internal const val VOLUME_STEP = 10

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
    /** 0 to 100, for everybody. */
    val volume: Int,
    val shuffle: Boolean,
    val repeat: Repeat,
    val votes: Int,
    val votesNeeded: Int,
    val voted: Boolean,
    val queue: List<MusicRow>,
    /** For these ears only. */
    val musicOn: Boolean,
    val musicLevel: Int,
    val canCapture: Boolean,
) {
    /** A member knows the group PIN. */
    val isMember: Boolean get() = role == Role.MEMBER || role == Role.HOST
}

internal fun musicUi(room: RoomState, settings: AppSettings, positionMs: Long, voted: Boolean, canCapture: Boolean): MusicUi {
    val player = room.player
    return MusicUi(
        available = room.hub != null || room.members.any { it.kind == MemberKind.DJ },
        isHost = room.hub?.isMine == true,
        role = room.hub?.role,
        status = player?.status ?: PlayerStatus.IDLE,
        now = player?.item?.toNow(),
        positionMs = positionMs,
        volume = player?.volume?.toInt() ?: 0,
        shuffle = player?.shuffle == true,
        repeat = player?.repeat ?: Repeat.OFF,
        votes = player?.skipVotes?.toInt() ?: 0,
        votesNeeded = player?.skipVotesNeeded?.toInt() ?: 0,
        voted = voted,
        queue = room.queue.map { MusicRow(it.id, it.track.title, it.track.artist, it.addedBy, mine = it.addedById == room.hub?.myId) },
        musicOn = settings.musicOn,
        musicLevel = settings.musicLevel,
        canCapture = canCapture,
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
