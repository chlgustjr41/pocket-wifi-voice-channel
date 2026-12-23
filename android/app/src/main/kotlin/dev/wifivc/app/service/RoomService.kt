package dev.wifivc.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.wifivc.app.audio.Announcer
import dev.wifivc.app.audio.AudioRouter
import dev.wifivc.app.audio.CapturePump
import dev.wifivc.app.audio.CuePlayer
import dev.wifivc.app.audio.MicPump
import dev.wifivc.app.audio.MusicApp
import dev.wifivc.app.audio.OtherApps
import dev.wifivc.app.audio.SoundPath
import dev.wifivc.app.audio.SpeakerPump
import dev.wifivc.app.audio.Speech
import dev.wifivc.app.audio.canCapture
import dev.wifivc.app.core.inLanguage
import dev.wifivc.app.core.may
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.core.textLocale
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.volumeToGain
import dev.wifivc.app.slope.SlopeFinder
import dev.wifivc.engine.Link
import dev.wifivc.engine.Notice
import dev.wifivc.engine.ServerProfile
import dev.wifivc.engine.SignalLimits
import dev.wifivc.engine.TalkSettings
import dev.wifivc.engine.model.MemberKind
import dev.wifivc.engine.model.PlayerAction
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the voice channel alive while the screen is off. It runs from joining to
 * leaving, and holds everything that costs battery only for that long.
 */
@AndroidEntryPoint
class RoomService : LifecycleService() {
    @Inject lateinit var room: VoiceRoom
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var secrets: SecretStore
    @Inject lateinit var wifi: WifiLink
    @Inject lateinit var router: AudioRouter
    @Inject lateinit var others: OtherApps
    @Inject lateinit var musicApp: MusicApp
    @Inject lateinit var cues: CuePlayer
    @Inject lateinit var speech: Speech
    @Inject lateinit var host: HostControl
    @Inject lateinit var keys: TalkKeys
    @Inject lateinit var finder: SlopeFinder

    private val notification by lazy { RoomNotification(this) }
    private val wakeLock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wifivc:room") }

    /** The second kind works only with the screen on. Since Android 14 the first one is the same. */
    private val wifiLocks by lazy {
        @Suppress("DEPRECATION")
        val always = WifiManager.WIFI_MODE_FULL_HIGH_PERF
        val modes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listOf(always, WifiManager.WIFI_MODE_FULL_LOW_LATENCY) else listOf(always)
        modes.map { getSystemService(WifiManager::class.java).createWifiLock(it, "wifivc:room") }
    }
    private var texts: Context = this
    private var speaker: SpeakerPump? = null
    private var microphone: MicPump? = null
    private var capture: AutoCloseable? = null
    private var changedRiders = emptySet<String>()
    private var running = false
    private var joining: Job? = null
    private var leaving: Job? = null
    private val mayRecord = MutableStateFlow(false)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            JOIN -> join()
            LEAVE -> leave()
            MUTE -> room.engine.setSilence(muted = true, deafened = room.state.value.deafened)
            UNMUTE -> room.engine.setSilence(muted = false, deafened = false)
            PLAY -> play(PlayerAction.Play)
            PAUSE -> play(PlayerAction.Pause)
            NEXT -> play(PlayerAction.Next)
            MICROPHONE -> if (running) showInStatusBar()
            CAPTURE -> startCapture(intent)
            STOP_CAPTURE -> stopCapture()
        }
        if (!running) stopSelf()
        // Android may not start a service with a microphone by itself.
        return START_NOT_STICKY
    }

    private fun play(action: PlayerAction) {
        lifecycleScope.launch { room.ask { player(action) } }
    }

    @SuppressLint("WakelockTimeout") // The rider decides how long the trip is.
    private fun join() {
        leaving?.cancel()
        leaving = null
        showInStatusBar()
        if (!running) {
            running = true
            wakeLock.acquire()
            wifiLocks.forEach { it.acquire() }
            wifi.start()
            router.start()
            keys.open()
            watch()
        }
        joining?.cancel()
        joining = lifecycleScope.launch { connect() }
    }

    private suspend fun connect() {
        // Before that, Android would send the first try over mobile data.
        wifi.find(FIND_WIFI_MS)
        val all = settings.now()
        val server = all.server
        val profile = ServerProfile(
            host = server.host,
            port = server.port.toUShort(),
            name = all.riderName,
            password = secrets.get(SecretStore.voice(server.id)),
            adminPassword = secrets.get(SecretStore.admin(server.id)).ifEmpty { null },
            fingerprint = server.fingerprint,
        )
        room.engine.connect(profile)
    }

    private fun watch() {
        lifecycleScope.launch { settings.settings.collect(::useSettings) }
        lifecycleScope.launch { room.notices.collect(::onNotice) }
        lifecycleScope.launch {
            val dj = room.state.map { state -> state.members.firstOrNull { it.kind == MemberKind.DJ }?.name }
            val hosting = room.state.map { it.hub?.isMine == true }.distinctUntilChanged()
            combine(settings.settings, dj.distinctUntilChanged(), hosting, ::Triple).collect { (all, name, isMine) -> setVolumes(all, name, isMine) }
        }
        lifecycleScope.launch {
            // Also when the same address comes back after a break.
            wifi.state.filterNotNull().collect { room.engine.networkAvailable() }
        }
        lifecycleScope.launch {
            combine(settings.settings.map { it.audioMode }, room.state.map { it.micWanted }, ::Pair)
                .distinctUntilChanged()
                .collect { (mode, micWanted) -> router.set(mode, micWanted) }
        }
        lifecycleScope.launch {
            router.view.map { it.path }.distinctUntilChanged().collect { path ->
                speaker?.stop()
                speaker = SpeakerPump(room.engine, path, others)
            }
        }
        lifecycleScope.launch {
            combine(router.view.map { it.path }, room.state.map { it.micWanted }, mayRecord) { path, wanted, allowed -> path to (wanted && allowed) }
                .distinctUntilChanged()
                .collect { (path, wanted) -> setMicrophone(if (wanted) path else null) }
        }
        lifecycleScope.launch {
            // Only what the notification shows. The state itself changes many times a second.
            room.state.distinctUntilChanged { old, new ->
                old.link == new.link && old.signal == new.signal && old.muted == new.muted &&
                    old.hasMusicButtons == new.hasMusicButtons && old.player?.status == new.player?.status &&
                    old.player?.item?.id == new.player?.item?.id
            }.collect { notification.show(it, texts) }
        }
        lifecycleScope.launch {
            // With the screen off, Android gives places only to a service that says so.
            finder.state.map { it.on }.distinctUntilChanged().filter { it }.collect { showInStatusBar() }
        }
        lifecycleScope.launch { rememberWifi() }
        lifecycleScope.launch {
            while (true) {
                room.engine.report(wifi.batteryPercent()?.toUByte(), wifi.signal())
                delay(REPORT_EVERY_MS)
            }
        }
        host.watch(lifecycleScope)
    }

    /** Later the app can say which Wi-Fi is the right one. A lost connection shows late, so the name must stay for a while. */
    private suspend fun rememberWifi() {
        var last: String? = null
        while (true) {
            val name = wifi.name().takeIf { room.state.value.link == Link.Connected }
            val server = settings.now().server
            if (name != null && name == last && name != server.wifi) settings.changeServer(server.id) { it.copy(wifi = name) }
            last = name
            delay(WIFI_NAME_EVERY_MS)
        }
    }

    private suspend fun setMicrophone(path: SoundPath?) {
        microphone?.stop()
        microphone = path?.let { MicPump(room.engine, it) }
    }

    private fun useSettings(all: AppSettings) {
        texts = inLanguage(all.language)
        if (all.alerts.speech) speech.start(texts.textLocale) else speech.stop()
        keys.set(all.talk)
        val talk = all.talk
        room.engine.setMicVolume(volumeToGain(all.micVolume))
        room.engine.setTalk(
            TalkSettings(talk.mode, talk.thresholdDb.toFloat(), talk.holdMs.toUInt(), talk.tapLimitS.toUInt(), talk.bitrate.toUInt()),
        )
        room.engine.setSignalLimits(SignalLimits(all.alerts.weakDbm, all.alerts.edgeDbm, SIGNAL_MARGIN_DB))
    }

    /** The host has no volume for the music in this app, so nothing old may make it silent. */
    private fun setVolumes(all: AppSettings, dj: String?, hosting: Boolean) {
        // Somebody who is back to normal is no longer in the list.
        (changedRiders - all.riderVolumes.keys).forEach { room.engine.setVolume(it, volumeToGain(AppSettings.NORMAL_VOLUME)) }
        changedRiders = all.riderVolumes.keys
        all.riderVolumes.forEach { (name, volume) -> room.engine.setVolume(name, volumeToGain(volume)) }
        if (dj != null) room.engine.setVolume(dj, if (hosting) volumeToGain(AppSettings.NORMAL_VOLUME) else if (all.musicOn) volumeToGain(all.musicVolume) else 0f)
    }

    private suspend fun onNotice(notice: Notice) {
        val all = settings.now()
        if (notice is Notice.NewServer) settings.changeServer(all.serverId) { it.copy(fingerprint = notice.fingerprint) }
        Announcer(cues, speech).announce(notice, all, texts)
    }

    /**
     * Must come right after the start, or Android stops the app. And again when the
     * rider has allowed the microphone, which can happen at any time.
     */
    private fun showInStatusBar(capturing: Boolean = capture != null) {
        mayRecord.value = mayRecord()
        var kind = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            kind = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            if (capturing) kind = kind or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mayRecord.value) kind = kind or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        val shown = notification.build(room.state.value, texts)
        val locating = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && finder.state.value.on && may(Manifest.permission.ACCESS_FINE_LOCATION)
        try {
            ServiceCompat.startForeground(this, RoomNotification.ID, shown, if (locating) kind or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else kind)
        } catch (e: SecurityException) {
            if (!locating) throw e
            // Android allows the GPS only from the screen of the app. The voice must go on without it.
            Log.w(TAG, "no GPS with the screen off", e)
            ServiceCompat.startForeground(this, RoomNotification.ID, shown, kind)
        }
    }

    /** [intent] carries what Android gave us after the rider agreed to the recording. */
    private fun startCapture(intent: Intent) {
        if (!canCapture || !running) return
        val consent = IntentCompat.getParcelableExtra(intent, CONSENT, Intent::class.java) ?: return
        val app = intent.getStringExtra(ONLY_APP)
        // When it cannot be found, nothing is better than the sound of everything.
        val uid = app?.let { uidOf(it) ?: return }
        showInStatusBar(capturing = true)
        val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent) ?: return
        capture?.close()
        others.onAir = true
        capture = CapturePump(
            room.engine,
            projection,
            uid,
            onStart = { lifecycleScope.launch { if (capture != null) musicApp.start(app, room.engine::setApp) } },
            onEnd = { lifecycleScope.launch { stopCapture() } },
        )
    }

    private fun uidOf(app: String): Int? = try {
        packageManager.getPackageUid(app, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun stopCapture() {
        capture?.close() ?: return
        capture = null
        musicApp.stop()
        others.onAir = false
        if (running) showInStatusBar()
    }

    private fun leave() {
        if (!running || leaving != null) return
        joining?.cancel()
        leaving = lifecycleScope.launch {
            stopCapture()
            host.stop(movedTo = null)
            room.engine.disconnect()
            stopSelf()
        }
    }

    override fun onDestroy() {
        if (running) {
            running = false
            stopCapture()
            microphone?.end()
            speaker?.end()
            keys.close()
            router.stop()
            speech.stop()
            wifi.stop()
            wifiLocks.forEach { it.release() }
            wakeLock.release()
        }
        super.onDestroy()
        // Android removes it too, but a last change of the state could have shown it again.
        notification.remove()
    }

    companion object {
        const val JOIN = "join"
        const val LEAVE = "leave"
        const val MUTE = "mute"
        const val UNMUTE = "unmute"
        const val PLAY = "play"
        const val PAUSE = "pause"
        const val NEXT = "next"
        private const val MICROPHONE = "microphone"
        private const val CAPTURE = "capture"
        private const val STOP_CAPTURE = "stopCapture"
        private const val CONSENT = "consent"
        private const val ONLY_APP = "app"
        private const val TAG = "RoomService"
        private const val FIND_WIFI_MS = 1_000L
        private const val REPORT_EVERY_MS = 2_000L
        private const val WIFI_NAME_EVERY_MS = 15_000L
        private const val SIGNAL_MARGIN_DB = 4

        fun intent(context: Context, action: String): Intent = Intent(context, RoomService::class.java).setAction(action)

        /** Joins the voice channel, or joins again with new settings. */
        fun join(context: Context) {
            context.startForegroundService(intent(context, JOIN))
        }

        fun leave(context: Context) {
            context.startService(intent(context, LEAVE))
        }

        fun microphoneAllowed(context: Context) {
            context.startService(intent(context, MICROPHONE))
        }

        /** Only the sound of [app] goes to the group, or that of all apps when it is null. */
        fun startCapture(context: Context, consent: Intent, app: String?) {
            context.startService(intent(context, CAPTURE).putExtra(CONSENT, consent).putExtra(ONLY_APP, app))
        }

        fun stopCapture(context: Context) {
            context.startService(intent(context, STOP_CAPTURE))
        }
    }
}
