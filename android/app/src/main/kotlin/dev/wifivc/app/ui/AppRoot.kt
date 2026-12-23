package dev.wifivc.app.ui

import android.app.Activity
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.wifivc.app.core.inLanguage
import dev.wifivc.app.settings.Language
import dev.wifivc.app.ui.chat.ChatScreen
import dev.wifivc.app.ui.components.LocalCues
import dev.wifivc.app.ui.components.LocalTouchGuard
import dev.wifivc.app.ui.diagnostics.DiagnosticsScreen
import dev.wifivc.app.ui.host.HostScreen
import dev.wifivc.app.ui.music.MusicScreen
import dev.wifivc.app.ui.music.SongsScreen
import dev.wifivc.app.ui.prompts.MessageBar
import dev.wifivc.app.ui.prompts.PromptScreen
import dev.wifivc.app.ui.prompts.TroubleScreen
import dev.wifivc.app.ui.race.RaceScreen
import dev.wifivc.app.ui.race.SavedBoardsScreen
import dev.wifivc.app.ui.ride.RideScreen
import dev.wifivc.app.ui.riders.RidersScreen
import dev.wifivc.app.ui.router.RouterScreen
import dev.wifivc.app.ui.settings.MeScreen
import dev.wifivc.app.ui.settings.ServerScreen
import dev.wifivc.app.ui.setup.SetupScreen
import dev.wifivc.app.ui.sound.SoundScreen
import dev.wifivc.app.ui.theme.LocalPalette
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.WiFiVcTheme
import dev.wifivc.app.ui.theme.palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot(app: AppViewModel = hiltViewModel()) {
    val ui by app.ui.collectAsStateWithLifecycle()
    val now = ui ?: return
    val palette = now.settings.theme.palette()
    val navigator = rememberNavigator(if (now.settings.setupDone) Place.Ride else Place.Setup)
    var locked by rememberSaveable { mutableStateOf(false) }

    WindowRules(now, palette, navigator.place)
    InLanguage(now.settings.language) {
        WiFiVcTheme(palette, now.settings.sizePercent) {
            CompositionLocalProvider(LocalCues provides app::play, LocalTouchGuard provides now.settings.touch) {
                val mayLock = now.connected && navigator.place.riding && now.prompt == null
                AutoLock(active = mayLock && !locked && !now.talking, seconds = now.settings.touch.autoLockS, onLock = {
                    navigator.ride()
                    locked = true
                }) {
                    BackHandler(enabled = navigator.canGoBack || locked) { if (!locked) navigator.back() }
                    val shut = locked && now.connected
                    val withBar = !shut && navigator.place != Place.Setup && !WindowInsets.isImeVisible
                    Column {
                        val below = if (withBar) WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) else WindowInsets(0)
                        Box(Modifier.weight(1f).consumeWindowInsets(below)) { Places(navigator, shut, onLock = { locked = it }) }
                        if (withBar) BottomBar(navigator.tab, now.isHost, now.unread, navigator::switchTo)
                    }
                    now.prompt?.let { PromptScreen(it, app) }
                    now.message?.let { MessageBar(it, app::closeMessage, Modifier.align(Alignment.TopCenter)) }
                }
            }
        }
    }
}

@Composable
private fun Places(navigator: Navigator, locked: Boolean, onLock: (Boolean) -> Unit) {
    val back = navigator::back
    AnimatedContent(
        navigator.place,
        Modifier.fillMaxSize().background(LocalPalette.current.screen.area),
        transitionSpec = {
            // The next page comes from the side where its tab is.
            val side = if (targetState.position > initialState.position) 1 else -1
            slideInHorizontally(tween(PAGE_MS)) { side * it / 5 } + fadeIn(tween(PAGE_MS)) togetherWith
                slideOutHorizontally(tween(PAGE_MS)) { -side * it / 5 } + fadeOut(tween(PAGE_MS / 2))
        },
        label = "page",
    ) { place -> Page(place, navigator, back, locked, onLock) }
}

/** The tabs from left to right, and behind them what opens from a tab. */
private val Place.position: Int
    get() = when (this) {
        Place.Ride -> 0
        Place.Chat -> 1
        Place.Music -> 2
        Place.Me -> 3
        Place.Host -> 4
        else -> 5
    }

private const val PAGE_MS = 260

@Composable
private fun Page(place: Place, navigator: Navigator, back: () -> Unit, locked: Boolean, onLock: (Boolean) -> Unit) {
    when (place) {
        Place.Ride -> RideScreen(locked, onLock, navigator::go)
        Place.Me -> MeScreen(navigator::go, onLeave = navigator::ride)
        Place.Music -> MusicScreen(navigator::go)
        Place.Riders -> RidersScreen(back)
        Place.Sound -> SoundScreen(navigator::go, back)
        Place.Trouble -> TroubleScreen(navigator::go, back)
        Place.Songs -> SongsScreen(back)
        Place.Chat -> ChatScreen()
        Place.Host -> HostScreen(navigator::go)
        Place.Race -> RaceScreen(back)
        Place.Boards -> SavedBoardsScreen(back)
        Place.Router -> RouterScreen(back)
        Place.Server -> ServerScreen(back)
        Place.Diagnostics -> DiagnosticsScreen(back)
        Place.Setup -> SetupScreen(navigator::go, onDone = navigator::ride)
    }
}

/** Shows everything inside in the chosen language. */
@Composable
private fun InLanguage(language: Language, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val registry = checkNotNull(LocalActivityResultRegistryOwner.current)
    val texts = remember(context, language) { context.inLanguage(language) }
    CompositionLocalProvider(
        LocalContext provides texts,
        LocalConfiguration provides texts.resources.configuration,
        LocalActivityResultRegistryOwner provides registry,
        content = content,
    )
}

/** Locks after some time without a finger on the screen. */
@Composable
internal fun AutoLock(active: Boolean, seconds: Int, onLock: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var touched by remember { mutableStateOf(false) }
    if (active && seconds > 0 && !touched) {
        LaunchedEffect(seconds) {
            do {
                delay(seconds * 1000L)
                // Android asks something on top of the app. Locking now would lose the answer.
                val covered = lifecycle.currentState == Lifecycle.State.STARTED
                lifecycle.currentStateFlow.first { it != Lifecycle.State.STARTED }
            } while (covered)
            onLock()
        }
    }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) touched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        },
        content = content,
    )
}

/** Screen on, brightness, and the app above the lock screen. */
@Composable
private fun WindowRules(ui: AppUi, palette: Palette, place: Place) {
    val activity = LocalActivity.current ?: return
    val settings = ui.settings
    val riding = ui.connected && place.riding
    SideEffect {
        val window = activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = !palette.isDark
        bars.isAppearanceLightNavigationBars = !palette.isDark
        window.setFlag(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, riding && settings.keepScreenOn)
        val brightness = if (riding && !palette.isDark && settings.brightSnow) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window.attributes.screenBrightness != brightness) {
            window.attributes = window.attributes.apply { screenBrightness = brightness }
        }
        activity.showAboveLockScreen(riding && settings.overLockScreen)
    }
}

private fun Window.setFlag(flag: Int, on: Boolean) = if (on) addFlags(flag) else clearFlags(flag)

private fun Activity.showAboveLockScreen(on: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(on)
    } else {
        @Suppress("DEPRECATION")
        window.setFlag(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED, on)
    }
}
