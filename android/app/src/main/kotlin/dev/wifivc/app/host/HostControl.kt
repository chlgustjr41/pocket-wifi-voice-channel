package dev.wifivc.app.host

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Problem
import dev.wifivc.app.core.result
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.AppSettings
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.Slope
import dev.wifivc.engine.HostSettings
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.HubLimits
import dev.wifivc.engine.MusicSettings
import dev.wifivc.engine.ScanResult
import dev.wifivc.engine.model.PlayerAction
import dev.wifivc.engine.model.RunMark
import java.security.SecureRandom
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScanState {
    data object Idle : ScanState
    data object Running : ScanState
    data class Done(val result: ScanResult) : ScanState
}

/**
 * Where riders find the page of the group. [url] is null when there is no host any more.
 * [open]: the host wants no PIN.
 */
data class HubPage(val url: String?, val open: Boolean = false)

/** Turns this phone into the host: the DJ and the web page for the group. */
@Singleton
class HostControl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val wifi: WifiLink,
    private val folders: MusicFolders,
) {
    private val _status = MutableStateFlow<HostStatus?>(null)
    private val _scan = MutableStateFlow<ScanState>(ScanState.Idle)
    private val _page = MutableStateFlow<HubPage?>(null)

    /** Null while this phone is not the host. */
    val status: StateFlow<HostStatus?> = _status
    val scan: StateFlow<ScanState> = _scan

    /** Null as long as this phone has never been the host. */
    val page: StateFlow<HubPage?> = _page

    suspend fun start(): AppResult<Unit> {
        val address = wifi.state.value?.address ?: return AppResult.Failed(Problem.NoWifi)
        val all = settings.change { if (it.host.pin.isEmpty()) it.copy(host = it.host.copy(pin = newPin())) else it }
        val started = room.ask { startHost(engineSettings(all, address)) }
        _status.value = room.engine.hostStatus()
        _status.value?.let { _page.value = HubPage(it.url, open = !all.host.pinOn) }
        if (started is AppResult.Done) {
            setVolume(all.host)
            scanMusic()
        }
        return started
    }

    /** With [movedTo], the web page of another phone, everybody goes there. */
    suspend fun stop(movedTo: String?) {
        if (_status.value == null) return
        room.ask { stopHost(movedTo) }
        _page.value = HubPage(movedTo)
        _status.value = null
        _scan.value = ScanState.Idle
    }

    /** Every change of the host for the group goes this way, so that it works at once. */
    suspend fun change(update: (HostChoice) -> HostChoice) {
        settings.change { it.copy(host = update(it.host)) }
        applySettings()
    }

    /** Another host would refuse it, so only while the DJ is mine. */
    private suspend fun setVolume(host: HostChoice) {
        room.ask { player(PlayerAction.Volume(host.groupVolume.toUByte())) }
    }

    /** Takes over changed settings while the host mode runs. */
    suspend fun applySettings() {
        val address = wifi.state.value?.address ?: return
        val all = settings.now()
        val changed = engineSettings(all, address)
        result { room.engine.setHostSettings(changed) }
        if (_status.value == null) return
        _page.update { it?.copy(open = !all.host.pinOn) }
        setVolume(all.host)
    }

    /** [on]: the router sends everybody who opens [SHORT_URL] to this phone. */
    suspend fun useShortAddress(on: Boolean) {
        if (settings.now().host.shortAddress == on) return
        settings.change { it.copy(host = it.host.copy(shortAddress = on)) }
        applySettings()
    }

    /** The rules go to everybody, in the language of the host. */
    fun startRace(slope: Slope?, korean: Boolean): AppResult<Unit> = result { room.engine.startRace(slope?.name, slope?.metres?.toUInt(), korean) }

    /** For the race with this id. An answer for another one changes nothing. */
    fun setRaceSlope(raceId: ULong, slope: Slope): AppResult<Unit> = result { room.engine.setRaceSlope(raceId, slope.name, slope.metres.toUInt()) }

    fun stopRace(): AppResult<Unit> = result { room.engine.stopRace() }

    fun resetRace(): AppResult<Unit> = result { room.engine.resetRace() }

    /** Go, goal or cancel for a rider who has no hand free. */
    fun markRun(memberId: String, mark: RunMark): AppResult<Unit> = result { room.engine.markRun(memberId, mark) }

    fun deleteRace(id: ULong): AppResult<Unit> = result { room.engine.deleteRace(id) }

    suspend fun scanMusic() {
        _scan.value = ScanState.Running
        val files = folders.files(settings.now().host.folders)
        val scanned = room.ask { scanMusic(files) }
        _scan.value = if (scanned is AppResult.Done) ScanState.Done(scanned.value) else ScanState.Idle
        _status.value = room.engine.hostStatus()
    }

    /** Keeps the numbers of the host panel fresh. */
    fun watch(scope: CoroutineScope) {
        scope.launch {
            while (true) {
                _status.value = room.engine.hostStatus()
                delay(REFRESH_MS)
            }
        }
    }

    private suspend fun engineSettings(all: AppSettings, address: String): HostSettings {
        val server = all.server
        val host = all.host
        return HostSettings(
            name = all.riderName,
            pin = if (host.pinOn) host.pin else "",
            bind = address,
            voiceAddress = server.host,
            voicePort = server.port.toUShort(),
            voicePassword = secrets.get(SecretStore.voice(server.id)),
            shortUrl = SHORT_URL.takeIf { host.shortAddress },
            appFile = context.applicationInfo.sourceDir.takeIf { host.offerApp },
            limits = HubLimits(host.maxUploadMb.toUInt(), host.maxUploadsTotalMb.toUInt(), host.maxListeners.toUInt()),
            music = MusicSettings(host.musicBitrate.toUInt(), host.duck, host.duckPercent.toUByte()),
            ridersControl = host.ridersControl,
            chatKeep = host.chatKeep,
        )
    }

    companion object {
        const val SHORT_URL = "http://slope.lan"
        private const val REFRESH_MS = 2_000L

        fun newPin(): String = "%04d".format(Locale.ROOT, SecureRandom().nextInt(10_000))
    }
}
