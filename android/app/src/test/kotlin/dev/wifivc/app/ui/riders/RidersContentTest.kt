package dev.wifivc.app.ui.riders

import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.channel
import dev.wifivc.app.member
import dev.wifivc.app.press
import dev.wifivc.app.settings.Language
import dev.wifivc.app.showApp
import dev.wifivc.engine.model.MemberKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class RidersContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val calls = mutableListOf<String>()

    private val actions = RidersActions(
        join = { calls += "join:$it" },
        setVolume = { name, volume -> calls += "volume:$name:$volume" },
        setMusicOn = { calls += "on:$it" },
        setMusicVolume = { calls += "music:$it" },
        remove = { calls += "remove:$it" },
        mark = { id, mark -> calls += "$mark:$id" },
    )

    private val members = listOf(
        member("me", id = "m:me"),
        member("Mina", battery = 80u, signalDbm = -60),
        member("DJ_Host", kind = MemberKind.DJ),
        member("Visitor", id = "w:9", kind = MemberKind.WEB, channelId = null),
    )

    private fun ui(iAmHost: Boolean = false, volumes: Map<String, Int> = emptyMap()) = RidersUi(
        tiles = listOf(ChannelTile(1u, "Slope", 2, mine = true), ChannelTile(2u, "Lift", 0, mine = false)),
        groups = listOf(RiderGroup("Slope", members.take(3))),
        web = members.drop(3),
        myId = "m:me",
        iAmHost = iAmHost,
        volumes = volumes,
        musicOn = true,
        musicVolume = 25,
    )

    private fun show(ui: RidersUi) = rule.showApp(language = language) { RidersContent(ui, actions, {}) }

    @Test
    fun `channels, riders and web visitors are listed`() {
        show(ui())
        rule.assertShows("Slope")
        rule.assertShows("Lift")
        rule.assertShows("Mina")
        rule.assertShows(text(R.string.riders_web))
        rule.assertShows("Visitor")
    }

    @Test
    fun `a rider joins another channel with one touch`() {
        show(ui())
        rule.press("Lift")
        assertEquals(listOf("join:2"), calls)
    }

    @Test
    fun `a rider opens to show facts and mute`() {
        show(ui())
        rule.press("Mina")
        rule.assertShows(text(R.string.riders_kind_app))
        rule.assertShows(text(R.string.riders_dbm, -60))
        rule.press(text(R.string.riders_mute))
        assertEquals(listOf("volume:Mina:0"), calls)
    }

    @Test
    fun `a muted rider can be heard again`() {
        show(ui(volumes = mapOf("Mina" to 0)))
        rule.press("Mina")
        rule.press(text(R.string.riders_unmute))
        assertEquals(listOf("volume:Mina:25"), calls)
    }

    @Test
    fun `the volume of a rider moves by one`() {
        show(ui())
        rule.press("Mina")
        rule.press(text(R.string.more))
        rule.press(text(R.string.less))
        assertEquals(listOf("volume:Mina:26", "volume:Mina:24"), calls)
    }

    @Test
    fun `only the host can remove somebody and only after a question`() {
        show(ui(iAmHost = false))
        rule.press("Mina")
        rule.assertMissing(text(R.string.riders_remove))
    }

    @Test
    fun `the host removes a rider after the question`() {
        show(ui(iAmHost = true))
        rule.press("Mina")
        rule.press(text(R.string.riders_remove))
        rule.assertShows(text(R.string.riders_remove_ask, "Mina"))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.riders_remove))
        assertEquals(listOf("remove:m:Mina"), calls)
    }

    @Test
    fun `the DJ has ears for the music and cannot be removed`() {
        show(ui(iAmHost = false))
        rule.press("DJ_Host")
        rule.assertMissing(text(R.string.riders_remove))
        rule.press(text(R.string.music_for_me))
        assertEquals(listOf("on:false"), calls)
    }

    @Test
    fun `the host has the volume in the music app and not here`() {
        show(ui(iAmHost = true))
        rule.press("DJ_Host")
        rule.assertMissing(text(R.string.music_my_volume))
        rule.assertMissing(text(R.string.riders_remove))
    }
}
