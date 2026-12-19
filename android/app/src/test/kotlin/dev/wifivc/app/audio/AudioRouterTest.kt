package dev.wifivc.app.audio

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AudioRouterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val router = AudioRouter(context)

    @Test
    fun `the sound check does not end the sound of a channel that was joined meanwhile`() {
        router.start()
        router.start()
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)

        router.stop()
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, audio.mode)

        router.stop()
        assertEquals(AudioManager.MODE_NORMAL, audio.mode)
    }
}
