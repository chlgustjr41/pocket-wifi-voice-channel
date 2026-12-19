package dev.wifivc.app.audio

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Makes the sound of other apps on this phone quieter while the channel has something to say. */
@Singleton
class OtherApps @Inject constructor(@ApplicationContext context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    // Nobody listens for a loss of it: the voices go on whatever another app wants.
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(SoundPath.Call.attributes)
        .build()

    /** True while the whole group hears another app of this phone. The DJ lowers that one by itself. */
    @Volatile
    var onAir = false

    fun lower() {
        if (!onAir) audio.requestAudioFocus(request)
    }

    fun restore() {
        audio.abandonAudioFocusRequest(request)
    }
}
