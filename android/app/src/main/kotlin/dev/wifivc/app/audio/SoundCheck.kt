package dev.wifivc.app.audio

import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.Link
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

enum class CheckPhase { Idle, Listening, Playing }

/** Tests microphone and earwear, with or without the voice channel. Needs the microphone permission. */
@Singleton
class SoundCheck @Inject constructor(private val room: VoiceRoom, private val router: AudioRouter, private val settings: SettingsStore) {
    /** How loud the microphone is, in dB, exactly as the talk mode "voice" measures it. */
    val level: Flow<Float> = flow {
        withSound { path, alone ->
            val pump = if (alone) MicPump(room.engine, path) else null
            room.engine.setMetering(true)
            try {
                while (true) {
                    emit(room.engine.micLevelDb())
                    delay(LEVEL_EVERY_MS)
                }
            } finally {
                room.engine.setMetering(false)
                pump?.stop()
            }
        }
    }.flowOn(Dispatchers.Main)

    /** Records a few seconds and plays them back, so the rider hears what the others will hear. */
    suspend fun hearMyself(onPhase: (CheckPhase) -> Unit) = withContext(Dispatchers.Main) {
        try {
            withSound { path, _ ->
                onPhase(CheckPhase.Listening)
                val sound = withContext(Dispatchers.IO) { record(path) }
                onPhase(CheckPhase.Playing)
                withContext(Dispatchers.IO) { path.playOnce(sound) }
            }
        } finally {
            onPhase(CheckPhase.Idle)
        }
    }

    /** While joined, the service has opened everything already. */
    private suspend fun withSound(block: suspend (path: SoundPath, alone: Boolean) -> Unit) {
        val alone = room.state.value.link == Link.Offline
        if (alone) {
            router.set(settings.now().audioMode, micWanted = true)
            router.start()
            // Bluetooth needs a moment to open its microphone.
            delay(SETTLE_MS)
        }
        try {
            block(router.view.value.path, alone)
        } finally {
            if (alone) router.stop()
        }
    }

    private fun record(path: SoundPath): ShortArray {
        val record = path.openMicrophone() ?: return ShortArray(0)
        val sound = ShortArray(RECORD_S * SAMPLE_RATE)
        try {
            record.startRecording()
            var filled = 0
            while (filled < sound.size) {
                val count = record.read(sound, filled, minOf(SAMPLE_RATE / 100, sound.size - filled))
                if (count <= 0) break
                filled += count
            }
            return sound.copyOf(filled)
        } finally {
            record.release()
        }
    }

    private companion object {
        const val LEVEL_EVERY_MS = 60L
        const val SETTLE_MS = 600L
        const val RECORD_S = 3
    }
}
