package dev.wifivc.app

import dev.wifivc.app.room.EMPTY_ROOM
import dev.wifivc.engine.HubView
import dev.wifivc.engine.Link
import dev.wifivc.engine.RoomState
import dev.wifivc.engine.model.AppSong
import dev.wifivc.engine.model.Channel
import dev.wifivc.engine.model.Member
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.Player
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.QueueItem
import dev.wifivc.engine.model.Race
import dev.wifivc.engine.model.RaceResult
import dev.wifivc.engine.model.RaceTry
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role
import dev.wifivc.engine.model.RunState
import dev.wifivc.engine.model.Track

internal fun member(
    name: String,
    id: String = "m:$name",
    kind: MemberKind = MemberKind.APP,
    channelId: UInt? = 1u,
    talking: Boolean = false,
    muted: Boolean = false,
    battery: UByte? = null,
    signalDbm: Int? = null,
    run: RunState = RunState.NONE,
    runSince: ULong? = null,
) = Member(id, kind, name, channelId, talking, muted, false, false, false, battery, signalDbm, false, run, runSince)

internal fun channel(id: UInt, name: String) = Channel(id, null, name)

internal fun track(id: String, title: String = "Song $id", artist: String? = "Band", durationMs: ULong = 180_000UL) =
    Track(id, title, artist, durationMs, false)

internal fun queueItem(id: ULong, title: String = "Song $id", addedBy: String = "Joon") = QueueItem(id, track("t$id", title), addedBy, "w:$addedBy")

internal fun player(
    status: PlayerStatus = PlayerStatus.PLAYING,
    item: QueueItem? = queueItem(1UL),
    positionMs: ULong = 0UL,
    volume: UByte = 50u,
    shuffle: Boolean = false,
    repeat: Repeat = Repeat.OFF,
    votes: UInt = 0u,
    needed: UInt = 2u,
) = Player(status, item, positionMs, volume, shuffle, repeat, votes, needed)

internal fun hub(isMine: Boolean = false, role: Role? = Role.MEMBER, hostName: String = "Mina", ridersControl: Boolean = true) =
    HubView(hostName, "http://192.168.8.2:8080", null, isMine, role, "w:1", ridersControl)

internal fun otherApp(name: String? = "Test Player", canSeek: Boolean = true, songs: Int = 3, current: String? = "1") =
    OtherApp(name, canSeek, List(songs) { AppSong("$it", "App song $it", "Band") }, current)

internal fun race(slope: String? = "Powder", courseM: UInt? = 800u, ranking: List<RaceResult> = emptyList(), tries: List<RaceTry> = emptyList(), id: ULong = 1_000UL) =
    Race(id, slope, courseM, ranking, tries)

/** A room where this phone is connected. */
internal fun connected(change: RoomState.() -> RoomState = { this }): RoomState =
    EMPTY_ROOM.copy(link = Link.Connected, myId = "m:me", channelId = 1u, channels = listOf(channel(1u, "Slope"))).change()
