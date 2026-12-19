package dev.wifivc.app.ui.setup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wifivc.app.audio.CheckPhase
import dev.wifivc.app.audio.SoundCheck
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
}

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
    private var checking: Job? = null

    val ui: StateFlow<SetupUi?> = combine(form, settings.settings, hasPassword, permissions, combine(check, tested, ::Pair)) { form, all, hasPassword, permissions, (check, tested) ->
        form?.let { SetupUi(it, all.language, hasPassword, permissions, check, tested, all.talk.key) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_MS), null)

    init {
        // Run again later, the form starts with what is saved.
        viewModelScope.launch {
            val all = settings.now()
            hasPassword.value = secrets.get(SecretStore.voice(all.serverId)).isNotEmpty()
            form.value = SetupForm(name = all.riderName, host = all.server.host.ifBlank { DEFAULT_ROUTER })
        }
    }

    private fun readPermissions() = Permissions(
        microphone = granted(Manifest.permission.RECORD_AUDIO),
        notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) granted(Manifest.permission.POST_NOTIFICATIONS) else null,
        battery = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    )

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** After Android has answered, or when the rider comes back from the settings of the phone. */
    fun refresh() {
        permissions.value = readPermissions()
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
            form.update { it?.copy(step = (it.step + 1).coerceAtMost(SETUP_STEPS)) }
        }
    }

    private suspend fun saveServer(now: SetupForm) {
        val host = now.host.trim()
        val id = settings.now().serverId
        // Another address may belong to another server, so its old certificate does not count.
        settings.changeServer(id) { it.copy(host = host, fingerprint = it.fingerprint.takeIf { _ -> it.host == host }) }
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
