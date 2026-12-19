package dev.wifivc.app.audio

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class OtherAppsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))
    private val others = OtherApps(context)

    @Test
    fun `other apps get quieter and do not stop`() {
        others.lower()
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, audio.lastAudioFocusRequest.durationHint)
    }

    @Test
    fun `an app that plays for the whole group keeps its level`() {
        others.onAir = true
        others.lower()
        assertNull(audio.lastAudioFocusRequest)
    }
}
