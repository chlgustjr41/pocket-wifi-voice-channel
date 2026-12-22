package dev.wifivc.app.ui.host

import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.Problem
import dev.wifivc.app.core.orTell
import dev.wifivc.app.core.result
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.host.MusicFolders
import dev.wifivc.app.host.ScanState
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.HostChoice
import dev.wifivc.app.settings.Server
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.HostStatus
import dev.wifivc.engine.Link
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Folder(val uri: String, val name: String)

data class HostUi(
    /** On the Wi-Fi and in the voice channel, so that this phone can become the host. */
    val ready: Boolean,
    /** Null while this phone is not the host. */
    val status: HostStatus?,
    val choice: HostChoice,
    val folders: List<Folder>,
    val scan: ScanState,
    /** The voice server is on the router, so the router can also lead riders to this phone. */
    val hasRouter: Boolean = false,
)

@HiltViewModel
class HostViewModel @Inject constructor(
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val messages: Messages,
    private val host: HostControl,
    private val folders: MusicFolders,
    wifi: WifiLink,
) : ViewModel() {
    val ui: StateFlow<HostUi?> = combine(settings.settings, host.status, host.scan, room.state, wifi.state) { all, status, scan, state, address ->
        HostUi(
            ready = state.link == Link.Connected && address != null,
            status = status,
            choice = all.host,
            folders = all.host.folders.map { Folder(it, folderName(it)) },
            scan = scan,
            hasRouter = all.serverId == Server.SLOPE,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    private fun folderName(uri: String): String = try {
        folders.name(uri.toUri())
    } catch (_: IllegalArgumentException) {
        uri
    }

    fun start() {
        viewModelScope.launch { host.start().orTell(messages) }
    }

    fun stop() {
        viewModelScope.launch { host.stop(movedTo = null) }
    }

    fun newPin() = changeChoice { it.copy(pin = HostControl.newPin()) }

    fun setPin(pin: String) = changeChoice { it.copy(pin = pin) }

    /** Changes a host setting and gives it to the running host. */
    fun change(update: (HostChoice) -> HostChoice) = changeChoice(update)

    private fun changeChoice(update: (HostChoice) -> HostChoice) {
        viewModelScope.launch {
            settings.change { it.copy(host = update(it.host)) }
            host.applySettings()
        }
    }

    fun addFolder(folder: Uri) {
        try {
            folders.keep(folder)
        } catch (e: SecurityException) {
            messages.show(Message.Trouble(Problem.Other(e.message.orEmpty())))
            return
        }
        viewModelScope.launch {
            settings.change { all -> if (folder.toString() in all.host.folders) all else all.copy(host = all.host.copy(folders = all.host.folders + folder.toString())) }
            if (host.status.value != null) host.scanMusic()
        }
    }

    fun removeFolder(folder: String) {
        folders.forget(folder.toUri())
        changeChoice { it.copy(folders = it.folders - folder) }
    }

    fun scanAgain() {
        viewModelScope.launch { host.scanMusic() }
    }

    fun clearUploads() {
        result { room.engine.clearUploads() }.orTell(messages)
    }

    fun clearChat() {
        val cleared = result { room.engine.clearChat() }.orTell(messages)
        if (cleared is AppResult.Done) messages.show(Message.News(R.string.host_chat_cleared))
    }

    /** The address of the channel page with the rights of the host, or null. */
    fun pageUrl(): String? = (result { room.engine.hostPageUrl() }.orTell(messages) as? AppResult.Done)?.value

    fun noBrowser() = messages.show(Message.News(R.string.host_no_browser))

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
