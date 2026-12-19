package dev.wifivc.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Speaks short notes with the voices that are installed on the phone. */
@Singleton
class Speech @Inject constructor(@ApplicationContext private val context: Context, private val router: AudioRouter) {
    private val _available = MutableStateFlow<Boolean?>(null)
    private var engine: TextToSpeech? = null
    private var language = Locale.getDefault()

    /** False when there is no offline voice for the language. Null while it is not known yet. */
    val available: StateFlow<Boolean?> = _available

    fun start(language: Locale) {
        // Without a voice, try again: the rider may have installed one by now.
        if (engine != null && language == this.language && _available.value != false) return
        stop()
        this.language = language
        engine = TextToSpeech(context) { status -> if (status == TextToSpeech.SUCCESS) chooseVoice() else _available.value = false }
    }

    private fun chooseVoice() {
        val engine = engine ?: return
        val voice = engine.voices.orEmpty()
            .filter { it.locale.language == language.language && !it.isNetworkConnectionRequired }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .maxByOrNull { it.quality }
        if (voice != null) engine.voice = voice
        _available.value = voice != null
    }

    /**
     * Goes to the same ears as music. But the voice belongs to another app, and as
     * music the whole group would hear it while the DJ records the other apps.
     */
    private val guidance = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Returns false when the rider will not hear it. */
    fun say(text: String): Boolean {
        val engine = engine.takeIf { _available.value == true } ?: return false
        val path = router.view.value.path
        engine.setAudioAttributes(if (path == SoundPath.Music) guidance else path.attributes)
        return engine.speak(text, TextToSpeech.QUEUE_ADD, null, text) == TextToSpeech.SUCCESS
    }

    fun stop() {
        engine?.shutdown()
        engine = null
        _available.value = null
    }
}
