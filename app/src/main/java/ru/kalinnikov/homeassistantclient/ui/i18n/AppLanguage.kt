package ru.kalinnikov.homeassistantclient.ui.i18n

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Язык интерфейса. [SYSTEM] — язык устройства (по умолчанию при первом запуске).
 * Остальные значения — явный выбор пользователя в настройках.
 */
enum class AppLanguage(val tag: String, val endonym: String) {
    SYSTEM("", ""),
    ENGLISH("en", "English"),
    RUSSIAN("ru", "Русский"),
    GERMAN("de", "Deutsch"),
    UKRAINIAN("uk", "Українська"),
    FRENCH("fr", "Français"),
    SPANISH("es", "Español"),
    KAZAKH("kk", "Қазақша"),
}

/**
 * Хранение выбранного языка и применение его к контекстам.
 * Значение лежит в SharedPreferences и читается при создании каждого контекста,
 * поэтому активности и виджеты используют один и тот же язык.
 */
object AppLanguageSettings {
    private const val PREFS = "app_settings"
    private const val KEY_LANGUAGE = "language"

    fun load(context: Context): AppLanguage {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null)
        return AppLanguage.entries.firstOrNull { it.name == name } ?: AppLanguage.SYSTEM
    }

    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language.name)
            .apply()
    }

    /** Контекст с выбранным языком. Для [AppLanguage.SYSTEM] возвращает исходный контекст. */
    fun wrap(base: Context): Context {
        val language = load(base)
        if (language == AppLanguage.SYSTEM) return base
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(language.tag))
        return base.createConfigurationContext(config)
    }
}

/** Контекст для строк приложения (виджеты, тосты, фоновые задачи) с учётом выбранного языка. */
fun Context.localized(): Context = AppLanguageSettings.wrap(this)
