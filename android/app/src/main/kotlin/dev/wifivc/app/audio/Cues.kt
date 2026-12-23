package dev.wifivc.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAIL_MS = 250L

/** Plays a sound and returns when it has ended. */
internal suspend fun SoundPath.playOnce(sound: ShortArray) {
    if (sound.isEmpty()) return
    val format = AudioFormat.Builder()
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .build()
    val track = AudioTrack.Builder()
        .setAudioAttributes(attributes)
        .setAudioFormat(format)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(sound.size * Short.SIZE_BYTES)
        .build()
    try {
        track.write(sound, 0, sound.size)
        track.play()
        delay(sound.size * 1000L / SAMPLE_RATE + TAIL_MS)
    } finally {
        track.release()
    }
}

/**
 * Short signals for riders who are not looking. Each one has its own melody and
 * its own vibration: notes in Hz, and pause and buzz times in ms.
 */
enum class Cue(internal val notes: List<Int>, internal val noteMs: Int, internal val buzz: LongArray) {
    Press(listOf(660), 45, longArrayOf(0, 25)),
    Refused(listOf(220, 220), 90, longArrayOf(0, 60, 60, 60)),
    TalkStart(listOf(660, 990), 55, longArrayOf(0, 40)),
    TalkStop(listOf(990, 660), 55, longArrayOf(0, 20, 60, 20)),
    Muted(listOf(520, 350), 90, longArrayOf(0, 120)),
    Unmuted(listOf(350, 520), 90, longArrayOf(0, 40, 60, 40)),
    Connected(listOf(523, 659, 784), 90, longArrayOf(0, 60, 80, 60)),
    Lost(listOf(440, 330, 220), 160, longArrayOf(0, 250, 120, 250)),
    Warning(listOf(880, 0, 880), 110, longArrayOf(0, 150, 100, 150)),
    Note(listOf(784), 120, longArrayOf(0, 50)),
}

@Singleton
class CuePlayer @Inject constructor(
    @ApplicationContext context: Context,
    @AppScope private val scope: CoroutineScope,
    private val router: AudioRouter,
) {
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }
    private val sounds = Cue.entries.associateWith { render(it.notes, it.noteMs) }

    /** Goes to the same ears as the voices. Without [sound] the phone only buzzes. */
    fun play(cue: Cue, sound: Boolean = true) {
        vibrator.vibrate(VibrationEffect.createWaveform(cue.buzz, -1))
        if (!sound) return
        val path = router.view.value.path
        scope.launch { path.playOnce(sounds.getValue(cue)) }
    }

    internal companion object {
        private const val LOUDNESS = 0.35
        private const val FADE_MS = 8

        /** Soft edges, so that nothing clicks. */
        fun render(notes: List<Int>, noteMs: Int): ShortArray {
            val length = noteMs * SAMPLE_RATE / 1000
            val fade = FADE_MS * SAMPLE_RATE / 1000
            return ShortArray(notes.size * length) { i ->
                val inNote = i % length
                val edge = min(inNote, length - 1 - inNote).toDouble() / fade
                val wave = sin(2 * PI * notes[i / length] * inNote / SAMPLE_RATE)
                (wave * LOUDNESS * min(edge, 1.0) * Short.MAX_VALUE).toInt().toShort()
            }
        }
    }
}
