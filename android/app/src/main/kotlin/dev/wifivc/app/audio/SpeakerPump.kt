package dev.wifivc.app.audio

import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import dev.wifivc.engine.Engine
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val SAMPLE_RATE = 48_000
internal const val BYTES_PER_10_MS = SAMPLE_RATE / 100 * 2

/** Carries sound from the engine to the ears. Rests while nobody sends any. */
class SpeakerPump(private val engine: Engine, private val path: SoundPath, private val others: OtherApps) {
    @Volatile
    private var running = true

    private val worker = thread(name = "speaker") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val track = openTrack()
        try {
            while (running) {
                if (!engine.waitForSound(REST_MS)) continue
                others.lower()
                track.play()
                playUntilQuiet(track)
                track.pause()
                track.flush()
                others.restore()
            }
        } finally {
            others.restore()
            track.release()
        }
    }

    private fun playUntilQuiet(track: AudioTrack) {
        var interruptions = track.underrunCount
        while (running) {
            val sound = engine.pullSpeaker()
            if (sound.isEmpty()) return
            if (track.write(sound, 0, sound.size) < 0) return
            // The smallest buffer that works gives the shortest delay.
            val now = track.underrunCount
            if (now > interruptions) {
                interruptions = now
                track.bufferSizeInFrames += BUFFER_STEP
            }
        }
    }

    private fun openTrack(): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val smallest = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(path.attributes)
            .setAudioFormat(format)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(smallest, LARGEST_BUFFER_MS * BYTES_PER_10_MS / 10))
            .build()
        track.bufferSizeInFrames = FIRST_BUFFER_MS * SAMPLE_RATE / 1000
        return track
    }

    fun end() {
        running = false
    }

    /** Returns when the thread has ended, so that the next pump can open the same device. */
    suspend fun stop() {
        end()
        withContext(Dispatchers.IO) { worker.join(STOP_MS) }
    }

    private companion object {
        const val REST_MS = 200uL
        const val FIRST_BUFFER_MS = 30
        const val LARGEST_BUFFER_MS = 200
        const val BUFFER_STEP = SAMPLE_RATE / 100
        const val STOP_MS = 500L
    }
}
