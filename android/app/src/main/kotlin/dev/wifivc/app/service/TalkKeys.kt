package dev.wifivc.app.service

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.TalkChoice
import dev.wifivc.app.settings.TalkKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Talk keys that work without looking: a volume key, also while the screen is
 * off, and the button of the earwear.
 */
@Singleton
class TalkKeys @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val router: AudioRouter,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var session: MediaSession? = null
    private var choice = TalkChoice()
    private var volumeKeyDown = false

    /** The phone reports +1 or -1 while a volume key is down, and 0 when it is up again. */
    private val volume = object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 1, 0) {
        override fun onAdjustVolume(direction: Int) {
            if (direction == 0) {
                if (volumeKeyDown) room.engine.talkKey(false)
                volumeKeyDown = false
            } else if (direction == choice.key.direction) {
                if (!volumeKeyDown) room.engine.talkKey(true)
                volumeKeyDown = true
            } else {
                changeVolume(direction)
            }
        }
    }

    private val button = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(intent: Intent): Boolean {
            if (!choice.earwearButton) return super.onMediaButtonEvent(intent)
            val event = intent.keyEvent() ?: return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) room.engine.talkButton()
            return true
        }
    }

    /** From joining to leaving. Outside of that, the keys do what they always do. */
    fun open() {
        val state = PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE)
            .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build()
        session = MediaSession(context, "WiFiVC").apply {
            setCallback(button)
            setPlaybackState(state)
            isActive = true
        }
        set(choice)
    }

    fun close() {
        session?.release()
        session = null
    }

    fun set(choice: TalkChoice) {
        this.choice = choice
        val session = session ?: return
        if (choice.key == TalkKey.None) session.setPlaybackToLocal(SoundPath.Music.attributes) else session.setPlaybackToRemote(volume)
    }

    /** For the keys that reach the app while it is on the screen. Returns true when it was the talk key. */
    fun onKey(event: KeyEvent): Boolean {
        if (session == null || event.keyCode != choice.key.code) return false
        if (event.repeatCount == 0) room.engine.talkKey(event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    private fun changeVolume(direction: Int) {
        val stream = if (router.view.value.path == SoundPath.Call) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        audio.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun Intent.keyEvent(): KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(Intent.EXTRA_KEY_EVENT)
    }
}

private val TalkKey.code: Int?
    get() = when (this) {
        TalkKey.None -> null
        TalkKey.VolumeUp -> KeyEvent.KEYCODE_VOLUME_UP
        TalkKey.VolumeDown -> KeyEvent.KEYCODE_VOLUME_DOWN
    }

private val TalkKey.direction: Int
    get() = when (this) {
        TalkKey.None -> 0
        TalkKey.VolumeUp -> AudioManager.ADJUST_RAISE
        TalkKey.VolumeDown -> AudioManager.ADJUST_LOWER
    }
