package dev.wifivc.app.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Process
import android.util.Log
import dev.wifivc.engine.Engine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val BUFFER_MS = 80

/** Null when another app holds the microphone. */
@SuppressLint("MissingPermission") // Callers check it first.
internal fun SoundPath.openMicrophone(): AudioRecord? {
    val smallest = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val size = maxOf(smallest, BUFFER_MS * BYTES_PER_10_MS / 10)
    val record = AudioRecord(microphone, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
    if (record.state == AudioRecord.STATE_INITIALIZED) return record
    Log.w("Microphone", "not available")
    record.release()
    return null
}

/** Carries sound from the microphone to the engine while somebody needs it. */
class MicPump(private val engine: Engine, private val path: SoundPath) {
    private val ended = CountDownLatch(1)

    private val worker = thread(name = "microphone") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        // Another app can take the microphone at any time, and gives it back some day.
        do carry() while (!ended.await(RETRY_MS, TimeUnit.MILLISECONDS))
    }

    private fun carry() {
        val record = path.openMicrophone() ?: return
        try {
            record.startRecording()
            val sound = ByteArray(BYTES_PER_10_MS)
            while (ended.count > 0 && record.read(sound, 0, sound.size) == sound.size) engine.pushMic(sound)
        } finally {
            record.release()
        }
    }

    fun end() = ended.countDown()

    /** Returns when the thread has ended, so that the next pump can open the same device. */
    suspend fun stop() {
        end()
        withContext(Dispatchers.IO) { worker.join(STOP_MS) }
    }

    private companion object {
        const val RETRY_MS = 1_000L
        const val STOP_MS = 500L
    }
}
