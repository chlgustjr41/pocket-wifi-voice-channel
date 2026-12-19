package dev.wifivc.app.ui.router

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.wifivc.app.R
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.Message
import dev.wifivc.app.core.Messages
import dev.wifivc.app.core.Problem
import dev.wifivc.app.core.orTell
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.router.RouterBackup
import dev.wifivc.app.router.RouterBackups
import dev.wifivc.app.router.RouterControl
import dev.wifivc.app.router.RouterLink
import dev.wifivc.app.router.WifiChange
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.Server
import dev.wifivc.engine.router.PromptMode
import dev.wifivc.engine.router.PromptSettings
import dev.wifivc.engine.router.RouterDevice
import dev.wifivc.engine.router.SetupStep
import dev.wifivc.engine.router.VoiceSettings
import dev.wifivc.engine.router.WebPage
import dev.wifivc.engine.router.WifiSettings
import java.security.SecureRandom
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [rider] is the name on the web page, if this device has it open. */
data class Device(val title: String, val address: String, val signalDbm: Int?, val rider: String?)

/** The first setup, in this order. */
enum class SetupStage { Backup, Files, Packages, Voice, Prompt }

data class SetupUi(val running: SetupStage? = null, val done: Set<SetupStage> = emptySet(), val failed: SetupStage? = null, val problem: Problem? = null)

/** What the pages of the router screen show. Null means that the router has not answered yet. */
data class RouterPages(
    val address: String = "",
    val busy: Boolean = false,
    val devices: List<Device>? = null,
    val wifi: WifiSettings? = null,
    val voice: VoiceSettings? = null,
    val prompt: PromptSettings? = null,
    val backups: List<RouterBackup> = emptyList(),
    val setup: SetupUi = SetupUi(),
    /** The router's own page. It works only while it is on the screen. */
    val webPage: WebPage? = null,
)

data class RouterUi(val link: RouterLink, val change: WifiChange?, val pages: RouterPages)

@HiltViewModel
class RouterViewModel @Inject constructor(
    private val router: RouterControl,
    private val backups: RouterBackups,
    private val room: VoiceRoom,
    private val secrets: SecretStore,
    private val messages: Messages,
) : ViewModel() {
    private val pages = MutableStateFlow(RouterPages())
    private var openingPage: Job? = null

    val ui: StateFlow<RouterUi?> = combine(router.link, router.change, pages, ::RouterUi)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            val address = router.address()
            val saved = backups.all()
            pages.update { it.copy(address = address, backups = saved) }
        }
    }

    /** Runs as long as the screen is visible. */
    suspend fun watch(): Nothing = router.watch()

    fun signIn(address: String, password: String) {
        viewModelScope.launch { router.signIn(address, password) }
    }

    fun signOut() {
        viewModelScope.launch { router.signOut() }
    }

    fun trust(key: String) {
        viewModelScope.launch { router.trust(key) }
    }

    fun forgetChange() = router.forgetChange()

    suspend fun watchDevices() {
        while (true) {
            val found = router.ask { devices() }
            if (found is AppResult.Done) {
                val riders = room.engine.ridersByAddress()
                val devices = found.value.map { it.toUi(riders[it.address]) }.sortedWith(compareBy({ it.rider == null }, { it.title }))
                pages.update { it.copy(devices = devices) }
            }
            delay(DEVICES_MS)
        }
    }

    fun loadWifi() = work({ router.ask { wifi() } }) { wifi -> pages.update { it.copy(wifi = wifi) } }

    fun loadPrompt() = work({ router.ask { prompt() } }) { prompt -> pages.update { it.copy(prompt = prompt) } }

    /** Before the first setup there is nothing on the router, so it starts with good values. */
    fun loadVoice() {
        val status = (router.link.value as? RouterLink.Open)?.status
        if (status?.hasVoice == true) {
            work({ router.ask { voice() } }) { voice -> pages.update { it.copy(voice = voice) } }
        } else {
            viewModelScope.launch {
                val voice = VoiceSettings(
                    password = secrets.get(SecretStore.voice(Server.SLOPE)).ifEmpty { newPassword(PASSWORD_LENGTH) },
                    adminPassword = secrets.get(SecretStore.admin(Server.SLOPE)).ifEmpty { newPassword(ADMIN_PASSWORD_LENGTH) },
                    maxUsers = 12u,
                    maxBandwidth = 128_000u,
                )
                pages.update { it.copy(voice = voice) }
            }
        }
    }

    fun changeWifi(wifi: WifiSettings) = work({ router.changeWifi(wifi) }) { pages.update { it.copy(wifi = wifi) } }

    fun changeVoice(voice: VoiceSettings) = work({ router.setVoice(voice) }) {
        pages.update { it.copy(voice = voice) }
        tell(R.string.router_voice_saved)
    }

    fun restartVoice() = work({ router.ask { restartVoice() } }) { tell(R.string.router_voice_restarted) }

    fun changePrompt(prompt: PromptSettings) = work({ router.ask { setPrompt(prompt) } }) {
        pages.update { it.copy(prompt = prompt) }
        tell(R.string.router_prompt_saved)
    }

    fun openWebPage() {
        openingPage = viewModelScope.launch {
            val page = router.ask { openWebPage() }.orTell(messages)
            if (page is AppResult.Done) pages.update { it.copy(webPage = page.value) }
        }
    }

    fun closeWebPage() {
        openingPage?.cancel()
        pages.update { it.copy(webPage = null) }
        viewModelScope.launch { router.closeWebPage() }
    }

    fun makeBackup() = work(::backUp) { tell(R.string.router_backup_saved) }

    fun restore(backup: RouterBackup) = work({
        when (val file = backups.read(backup)) {
            is AppResult.Done -> router.ask { restore(file.value) }
            is AppResult.Failed -> file
        }
    }) { tell(R.string.router_restarts) }

    fun reboot() = work({ router.ask { reboot() } }) { tell(R.string.router_restarts) }

    /** Can run again without harm, also after a step has failed. */
    fun setUp(voice: VoiceSettings) {
        if (pages.value.setup.running != null) return
        viewModelScope.launch {
            val done = mutableSetOf<SetupStage>()
            for (stage in SetupStage.entries) {
                pages.update { it.copy(setup = SetupUi(running = stage, done = done.toSet())) }
                val result = run(stage, voice)
                if (result is AppResult.Failed) {
                    pages.update { it.copy(setup = SetupUi(done = done.toSet(), failed = stage, problem = result.problem)) }
                    return@launch
                }
                done += stage
            }
            pages.update { it.copy(voice = voice, setup = SetupUi(done = done.toSet())) }
            router.refresh()
        }
    }

    private suspend fun run(stage: SetupStage, voice: VoiceSettings): AppResult<Unit> = when (stage) {
        SetupStage.Backup -> backUp()
        SetupStage.Files -> router.ask { setUp(SetupStep.Files) }
        SetupStage.Packages -> router.ask { setUp(SetupStep.Packages) }
        SetupStage.Voice -> router.setUpVoice(voice)
        SetupStage.Prompt -> router.ask {
            // A second run keeps what the host has chosen.
            val prompt = if (status().hasPrompt) prompt() else PromptSettings(PromptMode.ONCE, note = "")
            setUp(SetupStep.Prompt(prompt))
        }
    }

    private suspend fun backUp(): AppResult<Unit> {
        val saved = when (val file = router.ask { backup() }) {
            is AppResult.Done -> backups.save(file.value)
            is AppResult.Failed -> file
        }
        val all = backups.all()
        pages.update { it.copy(backups = all) }
        return saved
    }

    /** One thing at a time, with the buttons off meanwhile. */
    private fun <T> work(action: suspend () -> AppResult<T>, then: (T) -> Unit) {
        if (pages.value.busy) return
        pages.update { it.copy(busy = true) }
        viewModelScope.launch {
            val result = action().orTell(messages)
            pages.update { it.copy(busy = false) }
            if (result is AppResult.Done) then(result.value)
        }
    }

    private fun tell(@StringRes text: Int) = messages.show(Message.News(text))

    private companion object {
        const val DEVICES_MS = 5_000L
        const val PASSWORD_LENGTH = 8
        const val ADMIN_PASSWORD_LENGTH = 20

        /** Without letters that look alike. */
        const val LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"

        fun newPassword(length: Int): String {
            val random = SecureRandom()
            return String(CharArray(length) { LETTERS[random.nextInt(LETTERS.length)] })
        }
    }
}

internal fun RouterDevice.toUi(rider: String?) = Device(rider ?: name.ifEmpty { address }, address, signalDbm, rider)
