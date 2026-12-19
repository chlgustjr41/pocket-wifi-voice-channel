package dev.wifivc.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.wifivc.app.R

/** The same rules as the web page and the voice server: letters, digits, spaces, - and _. */
enum class NameProblem { Empty, Long, Chars }

internal const val MAX_NAME_CHARS = 20

/** The name without extra spaces. */
internal fun cleanName(name: String): String = name.trim().split(Regex("\\s+")).joinToString(" ")

internal fun checkName(name: String): NameProblem? {
    val clean = cleanName(name)
    return when {
        clean.isEmpty() -> NameProblem.Empty
        clean.length > MAX_NAME_CHARS -> NameProblem.Long
        !clean.all { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' } -> NameProblem.Chars
        else -> null
    }
}

@Composable
internal fun NameProblem.text(): String = stringResource(
    when (this) {
        NameProblem.Empty -> R.string.settings_name_empty
        NameProblem.Long -> R.string.settings_name_long
        NameProblem.Chars -> R.string.settings_name_chars
    },
)
