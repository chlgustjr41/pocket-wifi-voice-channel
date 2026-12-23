package dev.wifivc.app.audio

import android.content.ComponentName
import android.content.Context
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import dev.wifivc.engine.model.AppPlayer
import dev.wifivc.engine.model.AppSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MusicAppTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sessions = shadowOf(context.getSystemService(MediaSessionManager::class.java))
    private val told = mutableListOf<AppPlayer?>()

    private fun state(state: Int, position: Long = 0, at: Long = 0, speed: Float = 1f, actions: Long = 0, queueId: Long = -1): PlaybackState =
        PlaybackState.Builder().setState(state, position, speed, at).setActions(actions).setActiveQueueItemId(queueId).build()

    private fun song(title: String, artist: String? = "Band", length: Long = 180_000): MediaMetadata = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, length)
        .build()

    private fun row(id: Long, title: String) =
        MediaSession.QueueItem(MediaDescription.Builder().setMediaId("m$id").setTitle(title).setSubtitle("Band").build(), id)

    private val queue = listOf(row(7, "Wind"), row(8, "Snow"))

    private fun allow(on: Boolean) {
        val listeners = if (on) ComponentName(context, MusicAppAccess::class.java).flattenToString() else ""
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", listeners)
    }

    private fun player(app: String, state: PlaybackState, title: String): MediaController {
        val controller = MediaController(context, MediaSession(context, app).sessionToken)
        shadowOf(controller).apply {
            setPackageName(app)
            setPlaybackState(state)
            setMetadata(song(title))
        }
        sessions.addController(controller)
        return controller
    }

    // What an app tells

    @Test
    fun `a playing app tells its song, its place in it and its playlist`() {
        val playing = state(PlaybackState.STATE_PLAYING, position = 10_000, at = 1_000, actions = PlaybackState.ACTION_SEEK_TO, queueId = 8)
        val player = appPlayer("Player", song("Snow"), playing, queue, now = 6_000)
        assertTrue(player.playing)
        assertEquals("Snow", player.title)
        assertEquals("Band", player.artist)
        assertEquals(180_000UL, player.durationMs)
        assertEquals(15_000UL, player.positionMs)
        assertEquals("Player", player.app.name)
        assertTrue(player.app.canSeek)
        assertEquals(listOf(AppSong("7", "Wind", "Band"), AppSong("8", "Snow", "Band")), player.app.playlist)
        assertEquals("8", player.app.current)
    }

    @Test
    fun `a paused app stays where it is`() {
        val player = appPlayer("Player", song("Snow"), state(PlaybackState.STATE_PAUSED, position = 10_000, at = 1_000), queue, now = 60_000)
        assertFalse(player.playing)
        assertEquals(10_000UL, player.positionMs)
        assertFalse(player.app.canSeek)
    }

    @Test
    fun `loading the next song is not a pause`() {
        assertTrue(appPlayer("Player", null, state(PlaybackState.STATE_BUFFERING), queue, 0).playing)
        assertTrue(appPlayer("Player", null, state(PlaybackState.STATE_SKIPPING_TO_NEXT), queue, 0).playing)
    }

    @Test
    fun `the title finds the song when the app does not say which one it is`() {
        val playing = state(PlaybackState.STATE_PLAYING)
        assertEquals("7", appPlayer("Player", song("Wind"), playing, queue, 0).app.current)
        assertNull("two songs with this title", appPlayer("Player", song("Wind"), playing, queue + row(9, "Wind"), 0).app.current)
    }

    @Test
    fun `an app that says nothing is no problem`() {
        val player = appPlayer("Player", null, null, emptyList(), 0)
        assertFalse(player.playing)
        assertNull(player.title)
        assertEquals(0UL, player.durationMs)
        assertEquals(0UL, player.positionMs)
        val odd = MediaMetadata.Builder().putLong(MediaMetadata.METADATA_KEY_DURATION, -1).build()
        assertEquals(0UL, appPlayer("Player", odd, state(PlaybackState.STATE_PAUSED, position = -1), emptyList(), 0).durationMs)
    }

    // Which app

    @Test
    fun `the app that plays is the one`() {
        allow(true)
        player("old.player", state(PlaybackState.STATE_PAUSED), "Wind")
        player("new.player", state(PlaybackState.STATE_PLAYING), "Snow")
        MusicApp(context).start(null, told::add)
        assertEquals("Snow", told.last()?.title)
        // Nobody knows its real name here.
        assertEquals("new.player", told.last()?.app?.name)
    }

    @Test
    fun `when the host has chosen an app the others do not count`() {
        allow(true)
        player("chosen.player", state(PlaybackState.STATE_PAUSED), "Wind")
        player("other.player", state(PlaybackState.STATE_PLAYING), "Snow")
        MusicApp(context).start("chosen.player", told::add)
        assertEquals("Wind", told.last()?.title)
    }

    @Test
    fun `the keys of this app are not a music app`() {
        allow(true)
        player(context.packageName, state(PlaybackState.STATE_PLAYING), "WiFiVC")
        MusicApp(context).start(null, told::add)
        assertEquals(listOf<AppPlayer?>(null), told)
    }

    @Test
    fun `a paused app stays chosen and its news are told`() {
        allow(true)
        player("first.player", state(PlaybackState.STATE_PAUSED), "Wind")
        val second = shadowOf(player("second.player", state(PlaybackState.STATE_PLAYING), "Snow"))
        MusicApp(context).start(null, told::add)
        val paused = state(PlaybackState.STATE_PAUSED)
        second.setPlaybackState(paused)
        second.executeOnPlaybackStateChanged(paused)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Snow", told.last()?.title)
        assertEquals(false, told.last()?.playing)
    }

    @Test
    fun `nothing is told after the end`() {
        allow(true)
        val playing = shadowOf(player("a.player", state(PlaybackState.STATE_PLAYING), "Wind"))
        val app = MusicApp(context)
        app.start(null, told::add)
        app.stop()
        told.clear()
        playing.executeOnMetadataChanged(song("Snow"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<AppPlayer?>(), told)
    }

    @Test
    fun `the access can be given later`() {
        allow(false)
        player("a.player", state(PlaybackState.STATE_PLAYING), "Wind")
        val app = MusicApp(context)
        app.start(null, told::add)
        assertFalse(app.allowed.value)
        told.clear()
        app.refreshAccess()
        assertEquals("no news", emptyList<AppPlayer?>(), told)
        allow(true)
        app.refreshAccess()
        assertTrue(app.allowed.value)
        assertEquals("Wind", told.single()?.title)
    }
}
