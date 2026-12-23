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
    /** Riders whose volume differs from normal, by name. */
    val volumes: Map<String, Int>,
    val musicOn: Boolean,
    val musicVolume: Int,
    val racing: Boolean = false,
) {
    fun find(id: String): Member? = (groups.flatMap { it.members } + web).firstOrNull { it.id == id }
}

internal fun ridersUi(room: RoomState, settings: AppSettings): RidersUi {
    val voice = room.members.filter { it.kind != MemberKind.WEB }
    val inChannels = room.channels.map { channel -> RiderGroup(channel.name, voice.filter { it.channelId == channel.id }) }
    val elsewhere = voice.filter { member -> room.channels.none { it.id == member.channelId } }
    return RidersUi(
        tiles = channelTiles(room),
        groups = (inChannels + RiderGroup(null, elsewhere)).filter { it.members.isNotEmpty() },
        web = room.members.filter { it.kind == MemberKind.WEB },
        myId = room.myId,
        iAmHost = room.hub?.isMine == true,
        volumes = settings.riderVolumes,
        musicOn = settings.musicOn,
        musicVolume = settings.musicVolume,
        racing = room.race != null,
    )
}

/** Every voice channel, and how many people are in it. The DJ is nobody to talk to. */
internal fun channelTiles(room: RoomState): List<ChannelTile> = room.channels.map { channel ->
    val people = room.members.count { it.kind != MemberKind.WEB && it.kind != MemberKind.DJ && it.channelId == channel.id }
    ChannelTile(channel.id, channel.name, people, channel.id == room.channelId)
}

/** Normal is the same as nothing set, so it is not stored. */
internal fun withRiderVolume(volumes: Map<String, Int>, name: String, volume: Int): Map<String, Int> {
    val kept = volume.coerceIn(0, AppSettings.MAX_VOLUME)
    return if (kept == AppSettings.NORMAL_VOLUME) volumes - name else volumes + (name to kept)
}
