package dev.wifivc.app

import dev.wifivc.app.ui.ride.ZoneActions

/** Remembers what the talk zone did. */
internal class FakeZoneActions {
    val calls = mutableListOf<String>()

    val actions = ZoneActions(
        join = { calls += "join" },
        explain = { calls += "explain" },
        allowMic = { calls += "allowMic" },
        unmute = { calls += "unmute" },
        mute = { calls += "mute" },
        talk = { calls += "talk:$it" },
        toggleTalk = { calls += "toggle" },
    )
}
