package ru.school.timetable.data.prefs

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage { SYSTEM, RUSSIAN, ENGLISH }

/**
 * Язык интерфейса хранится в DataStore, но для корректной локализации Activity
 * до запуска Compose нужен синхронный источник. Поэтому выбор дублируется в
 * SharedPreferences: Activity читает его в attachBaseContext и не показывает
 * кадр на языке системы.
 */
object AppLocale {
    private const val PREFS_NAME = "app_locale"
    private const val KEY_LANGUAGE = "language"

    @Volatile
    private var cached: AppLanguage? = null

    fun invalidateCache() {
        cached = null
    }

    fun read(context: Context): AppLanguage {
        cached?.let { return it }
        val stored = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        val language = stored
            ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
            ?: AppLanguage.SYSTEM
        cached = language
        return language
    }

    fun persist(context: Context, language: AppLanguage) {
        cached = language
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language.name)
            .apply()
        Locale.setDefault(localeOf(context, language))
    }

    fun applyDefault(context: Context) {
        Locale.setDefault(localeOf(context, read(context)))
    }

    /**
     * SYSTEM намеренно оставляет контекст как есть: так учитывается системный
     * per-app language, выбранный в настройках Android 13+.
     */
    fun wrap(context: Context, language: AppLanguage): Context {
        if (language == AppLanguage.SYSTEM) return context
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(localeOf(context, language))
        return context.createConfigurationContext(configuration)
    }

    fun localized(context: Context): Context = wrap(context, read(context))

    fun localeOf(context: Context, language: AppLanguage): Locale = when (language) {
        AppLanguage.SYSTEM -> context.resources.configuration.locales[0]
        AppLanguage.RUSSIAN -> Locale.forLanguageTag("ru-RU")
        AppLanguage.ENGLISH -> Locale.ENGLISH
    }
}

fun Context.localized(): Context = AppLocale.localized(this)
