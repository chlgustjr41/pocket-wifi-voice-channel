package dev.wifivc.app

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import dev.wifivc.app.core.inLanguage
import dev.wifivc.app.settings.Language
import dev.wifivc.app.settings.TouchGuard
import dev.wifivc.app.ui.components.LocalTouchGuard
import dev.wifivc.app.ui.theme.Night
import dev.wifivc.app.ui.theme.Palette
import dev.wifivc.app.ui.theme.WiFiVcTheme

/** The size of a normal phone, for `@Config(qualifiers = ...)`. */
internal const val PHONE = "w411dp-h891dp-xxhdpi"

/** Shows [content] the way the app does: with its theme and in the chosen language. */
internal fun ComposeContentTestRule.showApp(
    palette: Palette = Night,
    language: Language = Language.English,
    touch: TouchGuard = TouchGuard(),
    fontScale: Float? = null,
    content: @Composable () -> Unit,
) {
    setContent {
        val registry = checkNotNull(LocalActivityResultRegistryOwner.current)
        val context = LocalContext.current
        val density = LocalDensity.current
        val texts = remember(context, language) { context.inLanguage(language) }
        CompositionLocalProvider(
            LocalContext provides texts,
            LocalConfiguration provides texts.resources.configuration,
            LocalActivityResultRegistryOwner provides registry,
            LocalDensity provides Density(density.density, fontScale ?: density.fontScale),
            LocalTouchGuard provides touch,
        ) {
            WiFiVcTheme(palette, content = content)
        }
    }
}

/** Both languages of the app. */
internal val LANGUAGES = listOf(Language.English, Language.Korean)

/** The words of a text resource in a language. */
internal fun words(language: Language, id: Int, vararg args: Any): String =
    androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().inLanguage(language).getString(id, *args)

/** A touch the way a finger does it. A touch that is too short would be ignored on purpose. */
internal fun SemanticsNodeInteraction.tap(): SemanticsNodeInteraction = performTouchInput {
    down(center)
    advanceEventTime(TAP_MS)
    up()
}

private const val TAP_MS = 80L

/** The rider's language, for tests that run once in English and once in Korean. */
internal abstract class InBothLanguages(protected val language: Language) {
    protected fun text(id: Int, vararg args: Any) = words(language, id, *args)

    companion object {
        @JvmStatic
        @org.robolectric.ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages(): List<Language> = LANGUAGES
    }
}

/** A word may be shown more than once. Buttons with only an icon have it as their spoken name. */
internal fun androidx.compose.ui.test.junit4.ComposeTestRule.hasText(text: String): Boolean =
    onAllNodes(androidx.compose.ui.test.hasText(text, substring = true) or androidx.compose.ui.test.hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

internal fun androidx.compose.ui.test.junit4.ComposeTestRule.assertShows(text: String) =
    org.junit.Assert.assertTrue("'$text' is not shown", hasText(text))

internal fun androidx.compose.ui.test.junit4.ComposeTestRule.assertMissing(text: String) =
    org.junit.Assert.assertFalse("'$text' should not be shown", hasText(text))

/** Scrolls to the first thing with this text (or exactly this text), if it can scroll, and touches it. */
internal fun androidx.compose.ui.test.junit4.ComposeTestRule.press(text: String, exact: Boolean = false) {
    val node = onAllNodes((androidx.compose.ui.test.hasText(text, substring = !exact) or androidx.compose.ui.test.hasContentDescription(text, substring = !exact)).and(androidx.compose.ui.test.hasClickAction())).onFirst()
    try {
        node.performScrollTo()
    } catch (_: AssertionError) {
        // Nothing to scroll: it is on the screen already.
    }
    node.tap()
}
