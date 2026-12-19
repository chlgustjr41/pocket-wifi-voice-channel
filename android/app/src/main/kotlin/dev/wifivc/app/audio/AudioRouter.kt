package dev.wifivc.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.settings.AudioMode
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How sound travels right now. */
enum class SoundPath(val attributes: AudioAttributes, val microphone: Int) {
    /** Both ways at once, as in a phone call. Bluetooth sounds like a phone here. */
    Call(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build(),
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
    ),

    /** Full quality for the ears. Only the microphone of the phone can work along. */
    Music(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build(),
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
    ),
}

data class AudioView(
    val path: SoundPath = SoundPath.Call,
    /** The name of the earwear. Null when the phone itself plays the sound. */
    val earwear: String? = null,
    /** True when the microphone of the phone is used. */
    val phoneMic: Boolean = true,
)

/** Chooses microphone and speaker, and follows earwear that comes and goes. */
@Singleton
class AudioRouter @Inject constructor(@ApplicationContext context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _view = MutableStateFlow(AudioView())
    private var mode = AudioMode.Earwear
    private var micWanted = false
    private var active = false

    val view: StateFlow<AudioView> = _view

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = apply()

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = apply()
    }

    private val backToMusic = Runnable(::apply)

    @RequiresApi(Build.VERSION_CODES.S)
    private val modes = AudioManager.OnModeChangedListener { new ->
        // A phone call has ended and took our settings with it.
        if (new == AudioManager.MODE_NORMAL) apply()
    }

    /** All calls come from the main thread. */
    fun start() {
        if (active) return
        active = true
        audio.registerAudioDeviceCallback(devices, main)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.addOnModeChangedListener(main::post, modes)
        apply()
    }

    fun stop() {
        if (!active) return
        active = false
        main.removeCallbacks(backToMusic)
        audio.unregisterAudioDeviceCallback(devices)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audio.removeOnModeChangedListener(modes)
        leaveCall()
    }

    fun set(mode: AudioMode, micWanted: Boolean) {
        if (mode == this.mode && micWanted == this.micWanted) return
        val rests = mode == AudioMode.Auto && this.micWanted && !micWanted
        this.mode = mode
        this.micWanted = micWanted
        main.removeCallbacks(backToMusic)
        // Switching takes a moment, so wait a little in case the rider goes on talking.
        if (rests) main.postDelayed(backToMusic, BACK_TO_MUSIC_MS) else apply()
    }

    private fun apply() {
        if (!active) return
        val headset = headset()
        val listenOnly = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in LISTEN_ONLY }
        val call = when (mode) {
            // Headphones without a microphone can only play music quality.
            AudioMode.Earwear -> headset != null || listenOnly == null
            AudioMode.PhoneMic -> false
            AudioMode.Auto -> micWanted && headset != null
        }
        if (call) enterCall(headset) else leaveCall()
        _view.value = AudioView(
            path = if (call) SoundPath.Call else SoundPath.Music,
            earwear = (headset ?: listenOnly)?.productName?.toString(),
            phoneMic = !call || headset == null,
        )
    }

    private fun headset(): AudioDeviceInfo? {
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.availableCommunicationDevices
        } else {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        return HEADSETS.firstNotNullOfOrNull { type -> candidates.firstOrNull { it.type == type } }
    }

    private fun enterCall(headset: AudioDeviceInfo?) {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val device = headset ?: audio.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (device != null && audio.communicationDevice?.id != device.id) audio.setCommunicationDevice(device)
        } else {
            enterCallBeforeAndroid12(headset)
        }
    }

    private fun leaveCall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.clearCommunicationDevice()
        } else {
            enterCallBeforeAndroid12(null, speaker = false)
        }
        audio.mode = AudioManager.MODE_NORMAL
    }

    @Suppress("DEPRECATION")
    private fun enterCallBeforeAndroid12(headset: AudioDeviceInfo?, speaker: Boolean = headset == null) {
        val bluetooth = headset?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        if (bluetooth != audio.isBluetoothScoOn) {
            if (bluetooth) audio.startBluetoothSco() else audio.stopBluetoothSco()
            audio.isBluetoothScoOn = bluetooth
        }
        audio.isSpeakerphoneOn = speaker
    }

    private companion object {
        const val BACK_TO_MUSIC_MS = 1_500L

        /** With microphone, the best first. Phones before Android 12 never report the first kind. */
        @SuppressLint("InlinedApi")
        val HEADSETS = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        val LISTEN_ONLY = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
    }
}
