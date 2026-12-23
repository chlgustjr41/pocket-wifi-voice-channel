package dev.wifivc.app.ui.music

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.wifivc.app.InBothLanguages
import dev.wifivc.app.PHONE
import dev.wifivc.app.R
import dev.wifivc.app.assertMissing
import dev.wifivc.app.assertShows
import dev.wifivc.app.otherApp
import dev.wifivc.app.settings.Language
import dev.wifivc.app.press
import dev.wifivc.app.showApp
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.PlayerStatus
import dev.wifivc.engine.model.Repeat
import dev.wifivc.engine.model.Role
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = PHONE)
internal class MusicContentTest(language: Language) : InBothLanguages(language) {
    @get:Rule
    val rule = createComposeRule()

    private val player = mutableListOf<PlayerAction>()
    private val calls = mutableListOf<String>()

    private val actions = MusicActions(
        hostDj = { calls += "host" },
        openApp = { calls += "open" },
        player = { player += it },
        skipVote = { calls += "skip" },
        addSongs = { calls += "add" },
        askForPin = { calls += "pin" },
        move = { id, to -> calls += "move:$id:$to" },
        remove = { calls += "remove:$it" },
        clear = { calls += "clear" },
        startCapture = { calls += "capture" + it?.name.orEmpty() },
        stopCapture = { calls += "stopCapture" },
        allowApp = { calls += "allow" },
        setMusicOn = { calls += "on:$it" },
        setMusicVolume = { calls += "volume:$it" },
    )

    private fun ui(
        available: Boolean = true,
        isHost: Boolean = false,
        role: Role? = Role.MEMBER,
        status: PlayerStatus = PlayerStatus.PLAYING,
        now: NowPlaying? = NowPlaying("Wind", "Band", "Joon", 180_000),
        voted: Boolean = false,
        queue: List<MusicRow> = emptyList(),
        musicOn: Boolean = true,
        mayControl: Boolean = isHost,
        app: OtherApp? = null,
        appAllowed: Boolean = true,
        connected: Boolean = true,
    ) = MusicUi(available, isHost, role, status, now, 65_000, false, Repeat.OFF, 1, 3, voted, queue, musicOn, 5, mayControl, app, canCapture = true, appAllowed, connected)

    private fun show(ui: MusicUi) = rule.showApp(language = language) { MusicContent(ui, actions) { Text("Settings") } }

    @Test
    fun `without a DJ one button makes this phone the DJ`() {
        show(ui(available = false, role = null, now = null))
        rule.assertMissing(text(R.string.music_add_songs))
        rule.assertMissing(text(R.string.music_my_volume))
        rule.press(text(R.string.music_host_dj))
        assertEquals(listOf("host"), calls)
    }

    @Test
    fun `without the voice channel nobody can become the DJ`() {
        show(ui(available = false, role = null, now = null, connected = false))
        rule.assertShows(text(R.string.music_not_connected))
        rule.onNodeWithText(text(R.string.music_host_dj)).assertIsNotEnabled()
    }

    @Test
    fun `as soon as this phone is the DJ the same place plays another app`() {
        show(ui(isHost = true, role = Role.HOST, status = PlayerStatus.IDLE, now = null))
        rule.assertMissing(text(R.string.music_host_dj))
        rule.press(text(R.string.music_capture))
        assertEquals(listOf("capture"), calls)
        rule.assertShows("Settings")
    }

    @Test
    fun `the DJ opens the music app from here`() {
        show(ui(isHost = true, role = Role.HOST, status = PlayerStatus.IDLE, now = null, app = otherApp(name = null, songs = 0)))
        rule.press(text(R.string.music_open_app))
        assertEquals(listOf("open"), calls)
    }

    @Test
    fun `riders do not see the settings of the DJ`() {
        show(ui())
        rule.assertMissing("Settings")
        rule.assertShows(text(R.string.music_my_volume))
    }

    @Test
    fun `a long playlist is short until somebody wants all of it`() {
        show(ui(app = otherApp(songs = 12, current = "3")))
        rule.assertMissing("App song 2")
        rule.assertShows("App song 7")
        rule.assertMissing("App song 9")
        rule.press(text(R.string.music_show_all, 12))
        rule.assertShows("App song 11")
    }

    @Test
    fun `the song, who added it and the time are shown`() {
        show(ui())
        rule.assertShows("Wind")
        rule.assertShows(text(R.string.music_added_by, "Joon"))
        rule.assertShows("1:05")
        rule.assertShows("3:00")
        rule.assertMissing(text(R.string.action_pause))
    }

    @Test
    fun `the host pauses a playing song for everybody`() {
        show(ui(isHost = true, role = Role.HOST))
        rule.press(text(R.string.action_pause))
        assertEquals(listOf<PlayerAction>(PlayerAction.Pause), player)
    }

    @Test
    fun `the host plays a paused song`() {
        show(ui(isHost = true, role = Role.HOST, status = PlayerStatus.PAUSED))
        rule.press(text(R.string.action_play))
        assertEquals(listOf<PlayerAction>(PlayerAction.Play), player)
    }

    @Test
    fun `the host seeks in steps and has no volume`() {
        show(ui(isHost = true, role = Role.HOST))
        rule.press(text(R.string.music_forward_15))
        rule.assertMissing(text(R.string.music_my_volume))
        assertEquals(PlayerAction.Seek(80_000UL), player[0])
    }

    @Test
    fun `a member who is not the host votes to skip`() {
        show(ui())
        rule.press(text(R.string.music_skip, 1, 3))
        assertEquals(listOf("skip"), calls)
    }

    @Test
    fun `a rider who has voted sees it`() {
        show(ui(voted = true))
        rule.assertShows(text(R.string.music_skip_voted, 1, 3))
    }

    @Test
    fun `the host has no skip vote`() {
        show(ui(isHost = true, role = Role.HOST))
        rule.assertMissing(text(R.string.music_skip, 1, 3))
    }

    @Test
    fun `a guest is told about the group PIN`() {
        show(ui(role = Role.GUEST))
        rule.assertShows(text(R.string.music_need_pin))
        rule.assertMissing(text(R.string.music_add_songs))
        rule.press(text(R.string.pin_enter))
        assertEquals(listOf("pin"), calls)
    }

    @Test
    fun `a member opens the song list`() {
        show(ui())
        rule.press(text(R.string.music_add_songs))
        assertEquals(listOf("add"), calls)
    }

    @Test
    fun `the queue is shown and only the host can change it`() {
        val queue = listOf(MusicRow(7UL, "Snow", "Band", "Ari", mine = false), MusicRow(8UL, "Rain", null, "Mina", mine = false))
        show(ui(queue = queue))
        rule.assertShows("Snow")
        rule.assertShows("Rain")
        rule.assertMissing(text(R.string.music_clear))
    }

    @Test
    fun `a member removes only the songs that they have added`() {
        show(ui(queue = listOf(MusicRow(7UL, "Snow", null, "Ari", mine = false), MusicRow(8UL, "Rain", null, "Mina", mine = true))))
        rule.onNodeWithContentDescription(text(R.string.music_remove, "Snow")).assertDoesNotExist()
        rule.press("Rain")
        rule.press(text(R.string.music_remove, "Rain"))
        assertEquals(listOf("remove:8"), calls)
    }

    private val queue = listOf(MusicRow(7UL, "Snow", "Band", "Ari", mine = false), MusicRow(8UL, "Rain", null, "Mina", mine = false))

    @Test
    fun `the host clears the queue only after the question`() {
        show(ui(isHost = true, role = Role.HOST, queue = queue))
        rule.press(text(R.string.music_clear))
        rule.assertShows(text(R.string.music_clear_ask))
        assertEquals(emptyList<String>(), calls)
        rule.press(text(R.string.music_clear))
        assertEquals(listOf("clear"), calls)
    }

    @Test
    fun `the host can say no to clearing`() {
        show(ui(isHost = true, role = Role.HOST, queue = queue))
        rule.press(text(R.string.music_clear))
        rule.press(text(R.string.cancel))
        rule.assertMissing(text(R.string.music_clear_ask))
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `the host removes and moves a row`() {
        show(ui(isHost = true, role = Role.HOST, queue = queue))
        rule.assertMissing(text(R.string.music_remove, "Rain"))
        rule.press("Rain")
        rule.press(text(R.string.music_remove, "Rain"))
        rule.press(text(R.string.music_move_up, "Rain"))
        rule.press("Snow")
        rule.press(text(R.string.music_move_down, "Snow"))
        assertEquals(listOf("remove:8", "move:8:0", "move:7:1"), calls)
    }

    @Test
    fun `my ears can be switched off`() {
        show(ui(musicOn = true))
        rule.press(text(R.string.music_for_me))
        assertEquals(listOf("on:false"), calls)
    }

    @Test
    fun `nothing playing is told`() {
        show(ui(status = PlayerStatus.IDLE, now = null))
        rule.assertShows(text(R.string.music_idle))
    }

    @Test
    fun `a member with the right to it controls the player, but not the volume`() {
        show(ui(mayControl = true))
        rule.press(text(R.string.action_next))
        assertEquals(listOf<PlayerAction>(PlayerAction.Next), player)
        rule.assertMissing(text(R.string.music_skip, 1, 3))
    }

    // Another app

    @Test
    fun `the host starts another app`() {
        show(ui(isHost = true, role = Role.HOST))
        rule.press(text(R.string.music_capture))
        assertEquals(listOf("capture"), calls)
    }

    @Test
    fun `the playlist of the app is there instead of the queue`() {
        show(ui(isHost = true, role = Role.HOST, app = otherApp()))
        rule.assertShows("Test Player")
        rule.press(text(R.string.music_play_song, "App song 2"))
        assertEquals(listOf<PlayerAction>(PlayerAction.Jump("2")), player)
        rule.onNodeWithContentDescription(text(R.string.music_play_song, "App song 1")).assertDoesNotExist()
        rule.assertMissing(text(R.string.music_add_songs))
        rule.assertMissing(text(R.string.music_shuffle_off))
        rule.press(text(R.string.music_capture_stop))
        assertEquals(listOf("stopCapture"), calls)
    }

    @Test
    fun `a member without the right to it only sees the playlist`() {
        show(ui(app = otherApp()))
        rule.assertShows("App song 2")
        rule.onNodeWithContentDescription(text(R.string.music_play_song, "App song 2")).assertDoesNotExist()
        rule.assertMissing(text(R.string.action_next))
    }

    @Test
    fun `a guest does not hear that the app has no playlist`() {
        show(ui(role = Role.GUEST, app = otherApp(songs = 0)))
        rule.assertShows("Test Player")
        rule.assertMissing(text(R.string.music_no_playlist, "Test Player"))
        rule.assertShows(text(R.string.music_need_pin))
    }

    @Test
    fun `an app that cannot seek has no buttons for it`() {
        show(ui(mayControl = true, app = otherApp(canSeek = false)))
        rule.assertShows(text(R.string.action_next))
        rule.assertMissing(text(R.string.music_forward_15))
    }

    @Test
    fun `an app may keep its playlist to itself`() {
        show(ui(app = otherApp(songs = 0)))
        rule.assertShows(text(R.string.music_no_playlist, "Test Player"))
    }

    @Test
    fun `without the access the host hears why it is needed`() {
        show(ui(isHost = true, role = Role.HOST, now = null, app = otherApp(name = null, songs = 0), appAllowed = false))
        rule.assertShows(text(R.string.music_state_capture))
        rule.assertShows(text(R.string.music_access_short))
        rule.assertMissing(text(R.string.action_next))
        rule.press(text(R.string.music_access))
        assertEquals(listOf("allow"), calls)
    }

    @Test
    fun `the known music apps are behind another app`() {
        show(ui(isHost = true, role = Role.HOST, status = PlayerStatus.IDLE, now = null).copy(apps = MusicLook.entries))
        rule.assertMissing("Spotify")
        fun choose(app: String) {
            rule.press(text(R.string.music_capture))
            rule.press(app)
        }
        choose("YouTube Music")
        choose("Spotify")
        choose(text(R.string.music_other))
        assertEquals(listOf("captureYouTubeMusic", "captureSpotify", "capture"), calls)
    }

    @Test
    fun `the next song folds the old one away`() {
        var app by mutableStateOf(otherApp(songs = 12, current = "3"))
        rule.showApp(language = language) { MusicContent(ui(app = app, now = NowPlaying("App song ${app.current}", "Band", "", 1)), actions) {} }
        rule.assertMissing("App song 8")
        app = otherApp(songs = 12, current = "4")
        rule.waitForIdle()
        rule.assertMissing("App song 3")
        rule.assertShows("App song 8")
    }
}
