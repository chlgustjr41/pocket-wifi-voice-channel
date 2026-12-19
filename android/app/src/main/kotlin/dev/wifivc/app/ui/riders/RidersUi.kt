package dev.wifivc.app.ui.riders

import dev.wifivc.app.settings.AppSettings
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind

data class ChannelTile(val id: UInt, val name: String, val people: Int, val mine: Boolean)

/** [name] is null for people who are in no channel. */
data class RiderGroup(val name: String?, val members: List<Member>)

data class RidersUi(
    val tiles: List<ChannelTile>,
    val groups: List<RiderGroup>,
    /** Visitors who only have the web page open. */
    val web: List<Member>,
    val myId: String?,
    val iAmHost: Boolean,
    /** Riders whose level differs from normal, by name. */
    val levels: Map<String, Int>,
    val musicOn: Boolean,
    val musicLevel: Int,
) {
    fun find(id: String): Member? = (groups.flatMap { it.members } + web).firstOrNull { it.id == id }
}

internal fun ridersUi(room: RoomState, settings: AppSettings): RidersUi {
    val voice = room.members.filter { it.kind != MemberKind.WEB }
    val tiles = room.channels.map { channel ->
        ChannelTile(channel.id, channel.name, voice.count { it.kind != MemberKind.DJ && it.channelId == channel.id }, channel.id == room.channelId)
    }
    val inChannels = room.channels.map { channel -> RiderGroup(channel.name, voice.filter { it.channelId == channel.id }) }
    val elsewhere = voice.filter { member -> room.channels.none { it.id == member.channelId } }
    return RidersUi(
        tiles = tiles,
        groups = (inChannels + RiderGroup(null, elsewhere)).filter { it.members.isNotEmpty() },
        web = room.members.filter { it.kind == MemberKind.WEB },
        myId = room.myId,
        iAmHost = room.hub?.isMine == true,
        levels = settings.riderLevels,
        musicOn = settings.musicOn,
        musicLevel = settings.musicLevel,
    )
}

/** Normal is the same as nothing set, so it is not stored. */
internal fun withRiderLevel(levels: Map<String, Int>, name: String, level: Int): Map<String, Int> {
    val kept = level.coerceIn(0, AppSettings.MAX_LEVEL)
    return if (kept == AppSettings.NORMAL_LEVEL) levels - name else levels + (name to kept)
}
