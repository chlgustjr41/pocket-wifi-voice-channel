package dev.wifivc.app.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import dev.wifivc.engine.Engine
import kotlin.concurrent.thread

/** Since Android 10 an app can hear what others play. */
val canCapture: Boolean
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

/** Sends what another app plays to the DJ. Never our own voices. Needs the microphone permission. */
@RequiresApi(Build.VERSION_CODES.Q)
@SuppressLint("MissingPermission") // The screen asks for it first.
class CapturePump(
    private val engine: Engine,
    private val projection: MediaProjection,
    /** The only app whose sound the group gets, or null for all apps. */
    private val uid: Int?,
    private val onStart: () -> Unit,
    private val onEnd: () -> Unit,
) : AutoCloseable {
    @Volatile
    private var running = true

    private val callback = object : MediaProjection.Callback() {
        /** The host ended it in the status bar. */
        override fun onStop() = onEnd()
    }

    private val worker = thread(name = "capture") {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        projection.registerCallback(callback, Handler(Looper.getMainLooper()))
        try {
            carry()
        } catch (e: Exception) {
            // Android has refused, or the host mode has ended and there is nobody to send to.
            Log.w("Capture", "ended", e)
        }
        if (running) onEnd()
    }

    private fun carry() {
        val others = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            // Android takes only one of the two.
            .apply { if (uid != null) addMatchingUid(uid) else excludeUid(Process.myUid()) }
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val record = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(others)
            .setAudioFormat(format)
            .setBufferSizeInBytes(BUFFER_MS * BYTES_PER_10_MS / 10)
            .build()
        try {
            record.startRecording()
            engine.setCapture(true)
            onStart()
            val sound = ByteArray(2 * BYTES_PER_10_MS)
            while (running && record.read(sound, 0, sound.size) == sound.size) engine.pushCapture(sound)
            engine.setCapture(false)
        } finally {
            record.release()
        }
    }

    override fun close() {
        running = false
        worker.join(STOP_MS)
        projection.unregisterCallback(callback)
        projection.stop()
    }

    private companion object {
        const val BUFFER_MS = 200
        const val STOP_MS = 500L
    }
}
