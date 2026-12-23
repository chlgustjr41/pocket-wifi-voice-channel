package dev.wifivc.app.router

import android.os.SystemClock
import dev.wifivc.app.core.AppResult
import dev.wifivc.app.core.AppScope
import dev.wifivc.app.core.Problem
import dev.wifivc.app.host.HostControl
import dev.wifivc.app.host.HubPage
import dev.wifivc.app.network.WifiLink
import dev.wifivc.app.room.VoiceRoom
import dev.wifivc.app.settings.SecretStore
import dev.wifivc.app.settings.Server
import dev.wifivc.app.settings.SettingsStore
import dev.wifivc.engine.router.PromptMode
import dev.wifivc.engine.router.PromptSettings
import dev.wifivc.engine.router.Router
import dev.wifivc.engine.router.RouterException
import dev.wifivc.engine.router.RouterStatus
import dev.wifivc.engine.router.SetupStep
import dev.wifivc.engine.router.VoiceSettings
import dev.wifivc.engine.router.WebPage
import dev.wifivc.engine.router.WifiSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

sealed interface RouterLink {
    /** This phone does not know the password. [problem] is why the last one did not work. */
    data class SignedOut(val problem: Problem? = null) : RouterLink
    data object Connecting : RouterLink
    data class Failed(val problem: Problem) : RouterLink
    data class Open(val status: RouterStatus) : RouterLink
}

/** New Wi-Fi settings count only when this phone comes back through them. */
sealed interface WifiChange {
    /** [endsAt] in the time of [SystemClock.elapsedRealtime]. [isNewNetwork]: this phone has to learn a new name or password. */
    data class Waiting(val endsAt: Long, val wifi: WifiSettings, val isNewNetwork: Boolean) : WifiChange
    data object Kept : WifiChange
    data object Undone : WifiChange
}

/** Talks to the Wi-Fi router. Only the host needs it. */
@Singleton
class RouterControl @Inject constructor(
    private val room: VoiceRoom,
    private val settings: SettingsStore,
    private val secrets: SecretStore,
    private val wifi: WifiLink,
    private val host: HostControl,
    @param:AppScope private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private var router: Router? = null
    private var onScreen = false

    /** Typed, but not sent yet: the host has to look at the new key of the router first. */
    private class Waiting(val address: String, val password: String, val key: String)
    private var waiting: Waiting? = null
    private val _link = MutableStateFlow<RouterLink>(RouterLink.SignedOut())
    private val _change = MutableStateFlow<WifiChange?>(null)
    private val _webPage = MutableStateFlow<WebPage?>(null)

    /** Counts what makes it worth telling the router about the host again. */
    private val news = MutableStateFlow(0)

    val link: StateFlow<RouterLink> = _link
    val change: StateFlow<WifiChange?> = _change

    /** The router's own page. Null again as soon as its connection ends. */
    val webPage: StateFlow<WebPage?> = _webPage

    suspend fun address(): String = settings.now().router.address.ifEmpty { wifi.state.value?.router ?: DEFAULT_ADDRESS }

    /** Runs something on the router, after signing in with the saved password. */
    suspend fun <T> ask(work: suspend Router.() -> T): AppResult<T> {
        return lock.withLock {
            // Read in here, so that nothing signs in again behind a sign-out.
            val password = secrets.get(SecretStore.ROUTER)
            if (password.isEmpty()) AppResult.Failed(Problem.RouterPassword) else attempt { connection(password).work() }
        }
    }

    /** Keeps the password after it has worked once. */
    suspend fun signIn(address: String, password: String) {
        _link.value = RouterLink.Connecting
        waiting = null
        settings.change { it.copy(router = it.router.copy(address = address.trim())) }
        val opened = lock.withLock {
            close()
            attempt { connection(password) }
        }
        when (opened) {
            is AppResult.Done -> {
                secrets.set(SecretStore.ROUTER, password)
                news.update { it + 1 }
                refresh()
            }
            is AppResult.Failed -> {
                val problem = opened.problem
                if (problem is Problem.RouterKey) {
                    waiting = Waiting(address, password, problem.seen)
                    _link.value = RouterLink.Failed(problem)
                } else {
                    _link.value = RouterLink.SignedOut(problem)
                }
            }
        }
    }

    /** The key stays, so another router is noticed next time. */
    suspend fun signOut() {
        waiting = null
        // Afterwards nobody could take back that the join page shows the voice password.
        val page = host.page.value
        if (page?.open == true) withTimeoutOrNull(GOODBYE_MS) { ask { setHub(page.url, false) } }
        secrets.set(SecretStore.ROUTER, "")
        lock.withLock { close() }
        _link.value = RouterLink.SignedOut()
    }

    /** The host has looked at the warning and says that the router with this key is theirs. */
    suspend fun trust(key: String) {
        settings.change { it.copy(router = it.router.copy(key = key)) }
        val typed = waiting?.takeIf { it.key == key }
        if (typed == null) refresh() else signIn(typed.address, typed.password)
    }

    /** Asks the router how it is, for the screen. */
    suspend fun refresh() {
        // Without a password, the host is typing one or reads why the last one did not work.
        if (secrets.get(SecretStore.ROUTER).isEmpty()) return
        if (_link.value is RouterLink.SignedOut) _link.value = RouterLink.Connecting
        when (val answer = ask { status() }) {
            is AppResult.Done -> _link.value = RouterLink.Open(answer.value)
            is AppResult.Failed -> if (answer.problem == Problem.RouterPassword) {
                // Somebody has changed it on the router. Sending the old one again does not help.
                secrets.set(SecretStore.ROUTER, "")
                _link.value = RouterLink.SignedOut(answer.problem)
            } else {
                _link.value = RouterLink.Failed(answer.problem)
            }
        }
    }

    /** Keeps the router screen fresh until it closes. */
    suspend fun watch(): Nothing = wifi.use {
        onScreen = true
        try {
            while (true) {
                if (_change.value !is WifiChange.Waiting) refresh()
                delay(REFRESH_MS)
            }
            @Suppress("UNREACHABLE_CODE") // The loop has no other end than a cancel.
            error("never")
        } finally {
            onScreen = false
            scope.launch { closeWhenUnused() }
        }
    }

    suspend fun openWebPage(): AppResult<Unit> = ask { _webPage.value = openWebPage() }

    suspend fun closeWebPage() {
        _webPage.value = null
        lock.withLock { router?.closeWebPage() }
    }

    suspend fun changeWifi(new: WifiSettings): AppResult<Unit> {
        val answer = ask { wifi() to setWifi(new) }
        if (answer is AppResult.Failed) return answer
        val (old, undoS) = (answer as AppResult.Done).value
        val endsAt = SystemClock.elapsedRealtime() + undoS.toLong() * 1000
        _change.value = WifiChange.Waiting(endsAt, new, isNewNetwork = new.ssid != old.ssid || new.password != old.password)
        lock.withLock { close() }
        // Goes on when the rider leaves the screen, for example to join the new Wi-Fi.
        scope.launch { wifi.use { _change.value = if (comeBack(endsAt)) WifiChange.Kept else WifiChange.Undone } }
        return AppResult.Done(Unit)
    }

    /** True when this phone has reached the router through the new Wi-Fi in time. */
    private suspend fun comeBack(endsAt: Long): Boolean {
        delay(SETTLE_MS)
        while (SystemClock.elapsedRealtime() < endsAt + AFTER_UNDO_MS) {
            val kept = ask { keepWifi() }
            if (kept is AppResult.Done) return kept.value
            lock.withLock { close() }
            delay(RETRY_MS)
        }
        return false
    }

    fun forgetChange() {
        _change.value = null
    }

    suspend fun setVoice(voice: VoiceSettings): AppResult<Unit> = ask { setVoice(voice) }.alsoRemember(voice)

    suspend fun setUpVoice(voice: VoiceSettings): AppResult<Unit> = ask { setUp(SetupStep.Voice(voice)) }.alsoRemember(voice)

    suspend fun setUpPrompt(): AppResult<Unit> {
        val answer = ask {
            // A second run keeps what the host has chosen.
            val prompt = if (status().hasPrompt) prompt() else PromptSettings(PromptMode.ONCE, note = "")
            setUp(SetupStep.Prompt(prompt))
        }
        if (answer is AppResult.Done) news.update { it + 1 }
        return answer
    }

    /** This phone joins the voice server on the router, so it needs the new passwords too. */
    private suspend fun AppResult<Unit>.alsoRemember(voice: VoiceSettings): AppResult<Unit> {
        if (this is AppResult.Done) {
            secrets.set(SecretStore.voice(Server.SLOPE), voice.password)
            secrets.set(SecretStore.admin(Server.SLOPE), voice.adminPassword)
            host.applySettings()
        }
        return this
    }

    /** Tells the router where the web page of the group is, whenever that changes. */
    fun followHost() {
        scope.launch {
            host.page.filterNotNull().collectLatest { page ->
                if (page.url == null) {
                    tellPage(page)
                } else {
                    // A router that was off has forgotten it. And the host may sign in to it after the start.
                    combine(wifi.state.map { it?.router }.distinctUntilChanged(), news) { router, _ -> router }
                        .collectLatest { if (it != null) tellPage(page) }
                }
            }
        }
    }

    private suspend fun tellPage(page: HubPage) {
        val isTold = secrets.get(SecretStore.ROUTER).isNotEmpty() && sendPage(page)
        // Never show riders a short address that leads nowhere.
        if (page.url != null) host.useShortAddress(isTold)
    }

    /** True when the router now sends everybody to [page]. */
    private suspend fun sendPage(page: HubPage): Boolean {
        repeat(TRIES) {
            val told = wifi.use {
                ask { status().hasPrompt.also { if (it) setHub(page.url, page.open) } }
            }
            closeWhenUnused()
            if (told is AppResult.Done) return told.value
            // Only time helps against a router that does not answer.
            if (told != AppResult.Failed(Problem.NoRouter)) return false
            delay(RETRY_PAGE_MS)
        }
        return false
    }

    private suspend fun connection(password: String): Router {
        router?.takeUnless { it.isClosed() }?.let { return it }
        close()
        val known = settings.now().router.key.ifEmpty { null }
        val opened = room.engine.openRouter(address(), password, known)
        if (known == null) settings.change { it.copy(router = it.router.copy(key = opened.key())) }
        router = opened
        return opened
    }

    private suspend fun closeWhenUnused() = lock.withLock { if (!onScreen) close() }

    private fun close() {
        _webPage.value = null
        router?.close()
        router = null
    }

    private inline fun <T> attempt(work: () -> T): AppResult<T> = try {
        AppResult.Done(work())
    } catch (e: RouterException) {
        AppResult.Failed(e.toProblem())
    }

    private fun RouterException.toProblem(): Problem = when (this) {
        is RouterException.Unreachable -> Problem.NoRouter
        is RouterException.WrongPassword -> Problem.RouterPassword
        is RouterException.KeyChanged -> Problem.RouterKey(seen)
        is RouterException.BadValue -> Problem.RouterValue(field)
        is RouterException.Failed -> Problem.Other(reason)
    }

    private companion object {
        const val DEFAULT_ADDRESS = "192.168.8.1"
        const val REFRESH_MS = 4_000L
        const val RETRY_MS = 2_000L
        const val GOODBYE_MS = 5_000L

        /** The router does not believe a phone that comes back earlier. */
        const val SETTLE_MS = 16_000L

        /** Time for this phone to find the old Wi-Fi again. */
        const val AFTER_UNDO_MS = 90_000L
        const val RETRY_PAGE_MS = 15_000L
        const val TRIES = 20
    }
}
