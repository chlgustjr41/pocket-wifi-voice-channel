package dev.wifivc.app.audio

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.engine.model.AppPlayer
import dev.wifivc.engine.model.AppSong
import dev.wifivc.engine.model.OtherApp
import dev.wifivc.engine.model.PlayerAction
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The music app of this phone while its sound goes to the group: what it plays,
 * and its buttons. Android tells this only to apps that the host has allowed to
 * see notifications. Without that the group still hears the music.
 *
 * Everything except [perform] runs on the main thread.
 */
@Singleton
class MusicApp @Inject constructor(@ApplicationContext private val context: Context) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val access = ComponentName(context, MusicAppAccess::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _allowed = MutableStateFlow(isAllowed())
    private var tell: ((AppPlayer?) -> Unit)? = null
    private var only: String? = null
    private var players = emptyList<MediaController>()
    private var chosen: MediaController? = null

    val allowed: StateFlow<Boolean> = _allowed

    private val _cover = MutableStateFlow<Bitmap?>(null)

    /** The cover of the song. It stays on this phone. */
    val cover: StateFlow<Bitmap?> = _cover

    private val onSessions = MediaSessionManager.OnActiveSessionsChangedListener { take(it.orEmpty()) }

    private val onChange = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = update()
        override fun onMetadataChanged(metadata: MediaMetadata?) = update()
        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = update()
    }

    /** Reports what the music app plays until [stop], or null when nobody knows. With [only] all other apps do not count. */
    fun start(only: String?, tell: (AppPlayer?) -> Unit) {
        this.only = only
        this.tell = tell
        watch()
    }

    fun stop() {
        tell = null
        sessions.removeOnActiveSessionsChangedListener(onSessions)
        take(emptyList())
    }

    /** Looks again if the host has allowed it. Android does not tell. */
    fun refreshAccess() {
        val before = _allowed.value
        _allowed.value = isAllowed()
        if (tell != null && _allowed.value != before) watch()
    }

    /** Can be called from any thread. The volume, shuffle and repeat are not for the app. */
    fun perform(action: PlayerAction) {
        main.post {
            val controls = chosen?.transportControls ?: return@post
            when (action) {
                PlayerAction.Play -> controls.play()
                PlayerAction.Pause -> controls.pause()
                PlayerAction.Next -> controls.skipToNext()
                PlayerAction.Previous -> controls.skipToPrevious()
                is PlayerAction.Seek -> controls.seekTo(action.positionMs.toLong())
                is PlayerAction.Jump -> action.song.toLongOrNull()?.let(controls::skipToQueueItem)
                is PlayerAction.Volume, is PlayerAction.Shuffle, is PlayerAction.Repeat -> Unit
            }
        }
    }

    private fun isAllowed() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    private fun watch() {
        sessions.removeOnActiveSessionsChangedListener(onSessions)
        val found = try {
            sessions.addOnActiveSessionsChangedListener(onSessions, access, main)
            sessions.getActiveSessions(access)
        } catch (e: SecurityException) {
            Log.i("MusicApp", "the host has not allowed it", e)
            emptyList()
        }
        take(found)
    }

    private fun take(found: List<MediaController>) {
        players.forEach { it.unregisterCallback(onChange) }
        players = found.filter { if (only != null) it.packageName == only else it.packageName != context.packageName }
        players.forEach { it.registerCallback(onChange, main) }
        update()
    }

    private fun update() {
        // An app that plays wins. When all are paused, it stays with the last one.
        val player = players.firstOrNull { it.playbackState.isPlaying }
            ?: players.firstOrNull { it.sessionToken == chosen?.sessionToken }
            ?: players.firstOrNull()
        chosen = player
        _cover.value = player?.metadata.cover()
        tell?.invoke(
            player?.let { appPlayer(name(it.packageName), it.metadata, it.playbackState, it.queue.orEmpty(), SystemClock.elapsedRealtime()) },
        )
    }

    private fun name(app: String): String = try {
        val packages = context.packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(app, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        app
    }
}

/** Of an app that tells nothing about itself we have only the sound. */
val OtherApp?.hasButtons: Boolean get() = this == null || name != null

private val PLAYING = setOf(
    PlaybackState.STATE_PLAYING,
    PlaybackState.STATE_BUFFERING,
    PlaybackState.STATE_SKIPPING_TO_NEXT,
    PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
)

private val PlaybackState?.isPlaying: Boolean get() = this != null && state in PLAYING

private fun PlaybackState?.can(action: Long): Boolean = this != null && actions and action != 0L

/**
 * Puts together what a music app tells Android. Every part of it can be missing.
 * [now] is the time since the phone has started.
 */
internal fun appPlayer(name: String, song: MediaMetadata?, state: PlaybackState?, queue: List<MediaSession.QueueItem>, now: Long): AppPlayer {
    val title = song.text(MediaMetadata.METADATA_KEY_TITLE) ?: song.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
    val songs = queue.distinctBy { it.queueId }
    // Some apps do not say which one it is.
    val current = songs.firstOrNull { it.queueId == state?.activeQueueItemId } ?: songs.filter { it.title == title }.singleOrNull()
    val isMoving = state != null && state.state == PlaybackState.STATE_PLAYING
    val passed = if (isMoving) ((now - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else 0L
    return AppPlayer(
        app = OtherApp(
            name = name,
            canSeek = state.can(PlaybackState.ACTION_SEEK_TO),
            // Not every app announces that it can play a song of its list, but they do it.
            playlist = songs.map { AppSong(it.queueId.toString(), it.title.orEmpty(), it.description.subtitle?.toString()) },
            current = current?.queueId?.toString(),
        ),
        playing = state.isPlaying,
        title = title,
        artist = song.text(MediaMetadata.METADATA_KEY_ARTIST) ?: song.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        durationMs = (song?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L).toULong(),
        positionMs = ((state?.position ?: 0L) + passed).coerceAtLeast(0L).toULong(),
    )
}

private fun MediaMetadata?.cover(): Bitmap? =
    listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON).firstNotNullOfOrNull { this?.getBitmap(it) }

private val MediaSession.QueueItem.title: String? get() = description.title?.toString()

private fun MediaMetadata?.text(key: String): String? = this?.getText(key)?.toString()
