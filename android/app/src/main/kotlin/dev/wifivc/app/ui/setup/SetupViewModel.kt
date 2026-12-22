package dev.wifivc.app.ui.setup

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.CheckPhase
import dev.wifivc.app.audio.SoundCheck
import dev.wifivc.app.core.may
import dev.wifivc.app.core.mayRecord
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.app.settings.TalkKey
import dev.wifivc.app.ui.settings.checkName
import dev.wifivc.app.ui.settings.cleanName
import dev.wifivc.app.ui.settings.isValidHost
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val SETUP_STEPS = 6

/** What the rider has typed so far. */
data class SetupForm(val step: Int = 1, val name: String = "", val host: String = "", val password: String = "") {
    /** Next only waits for what cannot be skipped. */
    val canGoOn: Boolean
        get() = when (step) {
            NAME_STEP -> checkName(name) == null
            SERVER_STEP -> isValidHost(host)
            else -> true
        }

    /** What another screen has changed since [before] is taken over. The rest stays as it was typed. */
    fun follow(before: SavedSetup, now: SavedSetup): SetupForm = copy(
        name = if (now.name == before.name) name else now.name,
        host = if (now.serverId == before.serverId && now.host == before.host) host else now.host,
        password = if (now.serverId == before.serverId) password else "",
    )
}

/** The part of the settings that the form shows. */
data class SavedSetup(val name: String, val serverId: String, val host: String)

data class Permissions(val microphone: Boolean, /** Null before Android 13, which asks nobody. */ val notifications: Boolean?, val battery: Boolean)

data class SetupUi(
    val form: SetupForm,
    val language: Language,
    val hasPassword: Boolean,
    val permissions: Permissions,
    val check: CheckPhase,
    /** The sound check has run at least once. */
    val tested: Boolean,
    val talkKey: TalkKey,
)

internal const val NAME_STEP = 2
internal const val SERVER_STEP = 4

@HiltViewModel
class SetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val soundCheck: SoundCheck,
) : ViewModel() {
    /** Null until the saved values are read. */
    private val form = MutableStateFlow<SetupForm?>(null)
    private val hasPassword = MutableStateFlow(false)
    private val permissions = MutableStateFlow(readPermissions())
    private val check = MutableStateFlow(CheckPhase.Idle)
    private val tested = MutableStateFlow(false)
    private var saved: SavedSetup? = null
    private var checking: Job? = null

    val ui: StateFlow<SetupUi?> = combine(form, settings.settings, hasPassword, permissions, combine(check, tested, ::Pair)) { form, all, hasPassword, permissions, (check, tested) ->
        form?.let { SetupUi(it, all.language, hasPassword, permissions, check, tested, all.talk.key) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    private fun readPermissions() = Permissions(
        microphone = context.mayRecord(),
        notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) context.may(Manifest.permission.POST_NOTIFICATIONS) else null,
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    )

    /** When the screen opens, and when the rider comes back from another screen or from the settings of the phone. */
    fun refresh() {
        permissions.value = readPermissions()
        viewModelScope.launch {
            val now = settings.now().let { SavedSetup(it.riderName, it.serverId, it.server.host.ifBlank { DEFAULT_ROUTER }) }
            hasPassword.value = secrets.get(SecretStore.voice(now.serverId)).isNotEmpty()
            val before = saved ?: now
            saved = now
            form.update { it?.follow(before, now) ?: SetupForm(name = now.name, host = now.host) }
        }
    }

    fun setLanguage(language: Language) {
        viewModelScope.launch { settings.change { it.copy(language = language) } }
    }

    fun setName(name: String) = form.update { it?.copy(name = name) }

    fun setHost(host: String) = form.update { it?.copy(host = host) }

    fun setPassword(password: String) = form.update { it?.copy(password = password) }

    fun startCheck() {
        if (check.value != CheckPhase.Idle) return
        checking = viewModelScope.launch {
            soundCheck.hearMyself { check.value = it }
            tested.value = true
        }
    }

    fun back() {
        stopCheck()
        form.update { it?.copy(step = (it.step - 1).coerceAtLeast(1)) }
    }

    /** What the rider typed is saved when the step is left. */
    fun next() {
        val now = form.value?.takeIf { it.canGoOn } ?: return
        stopCheck()
        viewModelScope.launch {
            when (now.step) {
                NAME_STEP -> settings.change { it.copy(riderName = cleanName(now.name)) }
                SERVER_STEP -> saveServer(now)
            }
            // From the step that was left, so a second tap on the button does not skip one.
            form.update { it?.copy(step = (now.step + 1).coerceAtMost(SETUP_STEPS)) }
        }
    }

    private suspend fun saveServer(now: SetupForm) {
        val host = now.host.trim()
        val id = settings.now().serverId
        settings.changeServer(id) { if (it.host == host) it else it.copy(host = host, wifi = null) }
        if (now.password.isNotEmpty()) {
            secrets.set(SecretStore.voice(id), now.password)
            hasPassword.value = true
            form.update { it?.copy(password = "") }
        }
    }

    fun finish(onDone: () -> Unit) {
        stopCheck()
        viewModelScope.launch {
            settings.change { it.copy(setupDone = true) }
            onDone()
            // Run again later, the setup starts with step 1.
            form.value = null
        }
    }

    private fun stopCheck() {
        checking?.cancel()
        checking = null
    }

    private companion object {
        const val KEEP_MS = 5_000L
        const val DEFAULT_ROUTER = "192.168.8.1"
    }
}
