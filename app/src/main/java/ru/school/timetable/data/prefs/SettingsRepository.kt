package ru.school.timetable.data.prefs

import android.annotation.SuppressLint
import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private const val BATTERY_PREFS = "battery_prefs"
private const val KEY_BATTERY_CONFIRMED = "battery_optimization_confirmed"

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { _: CorruptionException -> emptyPreferences() },
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val onboarding = booleanPreferencesKey("onboarding_completed")
        val language = stringPreferencesKey("app_language")
        val theme = stringPreferencesKey("theme_mode")
        val amoled = booleanPreferencesKey("amoled")
        val accent = stringPreferencesKey("accent")
        val minuteStepFive = booleanPreferencesKey("minute_step_five")
        val minuteFallback = booleanPreferencesKey("minute_fallback")
        val windowPadding = intPreferencesKey("window_padding")
        val lessonEndOffsets = stringPreferencesKey("lesson_end_offsets")
        val lessonStartOffsets = stringPreferencesKey("lesson_start_offsets")
        val breakStartOffsets = stringPreferencesKey("break_start_offsets")
        val breakEndOffsets = stringPreferencesKey("break_end_offsets")
        val signalMode = stringPreferencesKey("signal_mode")
        val ringtoneUri = stringPreferencesKey("ringtone_uri")
        val vibration = booleanPreferencesKey("vibration")
        val rampVolume = booleanPreferencesKey("ramp_volume")
        val ignoreDnd = booleanPreferencesKey("ignore_dnd")
        val duration = intPreferencesKey("signal_duration")
        val homeworkReminders = booleanPreferencesKey("homework_reminders")
        val homeworkReminderMinute = intPreferencesKey("homework_reminder_minute")
        val parallelHomeworkReminders = booleanPreferencesKey("homework_parallel_reminders")
        val timerPreview = intPreferencesKey("timer_preview_minutes")
        val parallelProfiles = stringPreferencesKey("parallel_profile_ids")
        val batteryConfirmed = booleanPreferencesKey("battery_optimization_confirmed")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { throwable ->
            if (throwable is IOException) emit(emptyPreferences()) else throw throwable
        }
        .map(::toSettings)

    suspend fun snapshot(): AppSettings = settings.first()

    suspend fun setOnboardingCompleted(value: Boolean) = edit(Keys.onboarding, value)

    suspend fun setLanguage(value: AppLanguage) {
        edit(Keys.language, value.name)
        AppLocale.persist(context, value)
    }

    suspend fun setThemeMode(value: ThemeMode) = edit(Keys.theme, value.name)

    suspend fun setAmoled(value: Boolean) = edit(Keys.amoled, value)

    suspend fun setAccent(value: AccentChoice) = edit(Keys.accent, value.name)

    suspend fun setMinuteStepFive(value: Boolean) = edit(Keys.minuteStepFive, value)

    suspend fun setMinuteFallback(value: Boolean) = edit(Keys.minuteFallback, value)

    suspend fun setWindowPadding(minutes: Int) =
        edit(Keys.windowPadding, minutes.coerceIn(1, 120))

    suspend fun setLessonEndOffsets(values: Set<Int>) = setOffsets(Keys.lessonEndOffsets, values)

    suspend fun setLessonStartOffsets(values: Set<Int>) = setOffsets(Keys.lessonStartOffsets, values)

    suspend fun setBreakStartOffsets(values: Set<Int>) = setOffsets(Keys.breakStartOffsets, values)

    suspend fun setBreakEndOffsets(values: Set<Int>) = setOffsets(Keys.breakEndOffsets, values)

    suspend fun setSignalMode(value: SignalMode) = edit(Keys.signalMode, value.name)

    suspend fun setRingtoneUri(value: String?) {
        context.settingsDataStore.edit { prefs ->
            if (value.isNullOrBlank()) prefs.remove(Keys.ringtoneUri) else prefs[Keys.ringtoneUri] = value
        }
    }

    suspend fun setVibrationEnabled(value: Boolean) = edit(Keys.vibration, value)

    suspend fun setRampVolume(value: Boolean) = edit(Keys.rampVolume, value)

    suspend fun setIgnoreDnd(value: Boolean) = edit(Keys.ignoreDnd, value)

    suspend fun setSignalDurationSeconds(value: Int) =
        edit(Keys.duration, value.coerceIn(1, 10))

    suspend fun setHomeworkRemindersEnabled(value: Boolean) =
        edit(Keys.homeworkReminders, value)

    suspend fun setHomeworkReminderMinutes(value: Int) =
        edit(Keys.homeworkReminderMinute, value.coerceIn(0, 23 * 60 + 59))

    suspend fun setParallelHomeworkRemindersEnabled(value: Boolean) =
        edit(Keys.parallelHomeworkReminders, value)

    /** 0 — показывать отсчёт всегда; остальные значения задают порог в минутах. */
    suspend fun setTimerPreviewMinutes(value: Int) =
        edit(Keys.timerPreview, value.coerceIn(0, 180))

    /** Профили, показываемые вместе с активным на главном экране. */
    suspend fun setParallelProfileIds(values: Set<String>) {
        val normalized = values
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .sorted()
            .joinToString(",")
        edit(Keys.parallelProfiles, normalized)
    }

    /** Убирает удалённый профиль из списка показываемых вместе. */
    suspend fun removeParallelProfileId(profileId: String) {
        context.settingsDataStore.edit { prefs ->
            val raw = prefs[Keys.parallelProfiles] ?: return@edit
            val remaining = raw.split(',')
                .map(String::trim)
                .filter { it.isNotEmpty() && it != profileId }
                .distinct()
                .sorted()
                .joinToString(",")
            prefs[Keys.parallelProfiles] = remaining
        }
    }

    /**
     * Пользователь подтвердил исключение из оптимизации в системных настройках.
     * Синхронная запись в SharedPreferences нужна до открытия системного экрана:
     * ColorOS/MIUI/HyperOS могут убить процесс до завершения асинхронного edit().
     */
    suspend fun setBatteryOptimizationConfirmed(value: Boolean) {
        persistBatteryOptimizationConfirmedSync(value)
        edit(Keys.batteryConfirmed, value)
    }

    /** Синхронно дублирует флаг батареи вне DataStore (commit до startActivity). */
    @SuppressLint("ApplySharedPref")
    fun persistBatteryOptimizationConfirmedSync(value: Boolean) {
        context.applicationContext
            .getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_BATTERY_CONFIRMED, value)
            .commit()
    }

    private fun readBatteryOptimizationConfirmedSync(): Boolean =
        context.applicationContext
            .getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BATTERY_CONFIRMED, false)

    private suspend fun <T> edit(key: Preferences.Key<T>, value: T) {
        context.settingsDataStore.edit { it[key] = value }
    }

    private suspend fun setOffsets(key: Preferences.Key<String>, values: Set<Int>) {
        val normalized = values.filter { it in 1..59 }.distinct().sorted().joinToString(",")
        context.settingsDataStore.edit { it[key] = normalized }
    }

    private fun toSettings(prefs: Preferences): AppSettings {
        fun offsets(key: Preferences.Key<String>, defaults: Set<Int>): Set<Int> {
            val raw = prefs[key] ?: return defaults
            if (raw.isBlank()) return emptySet()
            return raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..59 }.toSet()
        }

        return AppSettings(
            onboardingCompleted = prefs[Keys.onboarding] ?: false,
            language = enumValue(prefs[Keys.language], AppLanguage.SYSTEM),
            themeMode = enumValue(prefs[Keys.theme], ThemeMode.SYSTEM),
            amoledBlack = prefs[Keys.amoled] ?: false,
            accent = enumValue(prefs[Keys.accent], AccentChoice.BLUE),
            minuteStepFive = prefs[Keys.minuteStepFive] ?: true,
            useMinuteFallback = prefs[Keys.minuteFallback] ?: false,
            windowPaddingMinutes = (prefs[Keys.windowPadding] ?: 15).coerceIn(1, 120),
            lessonEndOffsets = offsets(Keys.lessonEndOffsets, setOf(1)),
            lessonStartOffsets = offsets(Keys.lessonStartOffsets, setOf(1)),
            breakStartOffsets = offsets(Keys.breakStartOffsets, emptySet()),
            breakEndOffsets = offsets(Keys.breakEndOffsets, emptySet()),
            signalMode = enumValue(prefs[Keys.signalMode], SignalMode.SOUND_AND_VIBRATION),
            ringtoneUri = prefs[Keys.ringtoneUri],
            vibrationEnabled = prefs[Keys.vibration] ?: true,
            rampVolume = prefs[Keys.rampVolume] ?: false,
            ignoreDnd = prefs[Keys.ignoreDnd] ?: false,
            signalDurationSeconds = (prefs[Keys.duration] ?: 8).coerceIn(1, 10),
            homeworkRemindersEnabled = prefs[Keys.homeworkReminders] ?: true,
            homeworkReminderMinutes = (prefs[Keys.homeworkReminderMinute] ?: 18 * 60)
                .coerceIn(0, 23 * 60 + 59),
            parallelHomeworkRemindersEnabled = prefs[Keys.parallelHomeworkReminders] ?: true,
            timerPreviewMinutes = (prefs[Keys.timerPreview] ?: 60)
                .let { if (it < 0) 60 else it.coerceAtMost(180) },
            parallelProfileIds = (prefs[Keys.parallelProfiles] ?: "")
                .split(',')
                .map(String::trim)
                .filter(String::isNotEmpty)
                .toSet(),
            batteryOptimizationConfirmed = (prefs[Keys.batteryConfirmed] ?: false) ||
                readBatteryOptimizationConfirmedSync(),
        )
    }

    private inline fun <reified T : Enum<T>> enumValue(raw: String?, fallback: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: fallback
}
