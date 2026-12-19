package dev.wifivc.app.core

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import dev.wifivc.app.settings.Language
import java.util.Locale

/** The same context with the texts in the language that the rider has chosen. */
fun Context.inLanguage(language: Language): Context {
    val tag = language.tag ?: return this
    val onlyLanguage = Configuration().apply {
        fontScale = 0f // Zero means "as before".
        setLocale(Locale.forLanguageTag(tag))
    }
    return ContextThemeWrapper(this, 0).apply { applyOverrideConfiguration(onlyLanguage) }
}

/** The language of the texts, which is English when the phone speaks a third one. */
val Context.textLocale: Locale
    get() = if (resources.configuration.locales[0].language == Locale.KOREAN.language) Locale.KOREAN else Locale.ENGLISH
