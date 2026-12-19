package dev.wifivc.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.R
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.Problem
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.service.RoomService
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.Server
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.Link
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ServerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val room: VoiceRoom,
    private val wifi: WifiLink,
    private val messages: Messages,
) : ViewModel() {
    private val draft = MutableStateFlow<ServerDraft?>(null)
    private val tried = MutableStateFlow(false)

    val ui: StateFlow<ServerUi?> = combine(settings.settings, draft, tried, room.state) { all, draft, tried, state ->
        draft?.let {
            val list = if (it.isNew) all.servers + Server(it.id, host = "") else all.servers
            ServerUi(list, all.serverId, it, if (tried) it.errors() else ServerErrors(), state.link != Link.Offline)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    init {
        viewModelScope.launch { open(settings.now().serverId) }
    }

    private suspend fun open(id: String) {
        val server = settings.now().servers.firstOrNull { it.id == id } ?: return
        tried.value = false
        draft.value = server.toDraft(
            hasVoicePassword = secrets.get(SecretStore.voice(id)).isNotEmpty(),
            hasAdminPassword = secrets.get(SecretStore.admin(id)).isNotEmpty(),
        )
    }

    fun choose(id: String) {
        if (draft.value?.id == id) return
        viewModelScope.launch { open(id) }
    }

    fun add() {
        tried.value = false
        draft.value = ServerDraft(UUID.randomUUID().toString(), label = "", host = "", port = Server.DEFAULT_PORT.toString(), isNew = true)
    }

    fun edit(change: (ServerDraft) -> ServerDraft) = draft.update { it?.let(change) }

    /** Takes the address of the router from the Wi-Fi. */
    fun find() {
        viewModelScope.launch {
            val router = wifi.use { wifi.state.value?.router }
            if (router == null) messages.show(Message.Trouble(Problem.NoWifi)) else edit { it.copy(host = router) }
        }
    }

    fun save() {
        val now = draft.value ?: return
        tried.value = true
        if (now.errors().any) return
        viewModelScope.launch {
            val before = settings.now()
            val server = now.toServer(before.servers.firstOrNull { it.id == now.id })
            settings.change { all ->
                val known = all.servers.any { it.id == server.id }
                all.copy(servers = if (known) all.servers.map { if (it.id == server.id) server else it } else all.servers + server, serverId = server.id)
            }
            keepPassword(SecretStore.voice(server.id), now.voicePassword, now.removeVoicePassword)
            keepPassword(SecretStore.admin(server.id), now.adminPassword, now.removeAdminPassword)
            open(server.id)
            messages.show(Message.News(R.string.server_saved))
            if (room.state.value.link != Link.Offline) RoomService.join(context)
        }
    }

    private suspend fun keepPassword(name: String, typed: String, remove: Boolean) {
        if (typed.isNotEmpty()) secrets.set(name, typed) else if (remove) secrets.set(name, "")
    }

    /** The presets stay. */
    fun delete() {
        val now = draft.value ?: return
        if (now.isPreset) return
        viewModelScope.launch {
            val before = settings.now()
            val wasActive = before.serverId == now.id
            settings.change { all -> all.copy(servers = all.servers.filter { it.id != now.id }, serverId = if (wasActive) Server.SLOPE else all.serverId) }
            secrets.set(SecretStore.voice(now.id), "")
            secrets.set(SecretStore.admin(now.id), "")
            open(settings.now().serverId)
            if (wasActive && room.state.value.link != Link.Offline) RoomService.join(context)
        }
    }

    private companion object {
        const val KEEP_MS = 5_000L
    }
}
