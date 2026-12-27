package com.zetilace.gallery.data

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** [tag] is null to follow the system. */
enum class Language(val tag: String?) {
    System(null),
    English("en"),
    Indonesian("id"),
}

/** Android 13 and later keep the language themselves, and also offer it in the system settings. */
fun currentLanguage(context: Context, settings: Settings): Language {
    if (Build.VERSION.SDK_INT < 33) return settings.language
    val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
    return languageOf(if (locales.isEmpty) null else locales[0])
}

/** The activity starts again if its language is another one now. */
fun changeLanguage(context: Context, store: SettingsStore, language: Language) {
    if (Build.VERSION.SDK_INT < 33) {
        store.change { it.copy(language = language) }
    } else {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            language.tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
    }
}

/** Compares locales, because older versions of Java call Indonesian "in". */
internal fun languageOf(locale: Locale?): Language =
    Language.entries.find { it.tag != null && Locale.forLanguageTag(it.tag).language == locale?.language }
        ?: Language.System

/** What has to change for [language] before Android 13. Null if nothing does. */
internal fun languageOverride(language: Language): Configuration? {
    if (Build.VERSION.SDK_INT >= 33 || language.tag == null) return null
    return Configuration().apply {
        // Otherwise the default of 1 would replace the size chosen in the system settings.
        fontScale = 0f
        setLocale(Locale.forLanguageTag(language.tag))
    }
}
