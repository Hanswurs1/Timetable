package ru.school.timetable.data.prefs

import ru.school.timetable.core.EnergyContract
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.domain.model.SignalRule

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class AccentChoice { BLUE, TEAL, PURPLE, ORANGE, ROSE }

enum class SignalMode { SOUND_AND_VIBRATION, VIBRATION_ONLY, SILENT }

data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledBlack: Boolean = false,
    val accent: AccentChoice = AccentChoice.BLUE,
    val minuteStepFive: Boolean = true,
    val useMinuteFallback: Boolean = false,
    val windowPaddingMinutes: Int = 15,
    val lessonEndOffsets: Set<Int> = setOf(1),
    val lessonStartOffsets: Set<Int> = setOf(1),
    val breakStartOffsets: Set<Int> = emptySet(),
    val breakEndOffsets: Set<Int> = emptySet(),
    val signalMode: SignalMode = SignalMode.SOUND_AND_VIBRATION,
    val ringtoneUri: String? = null,
    val vibrationEnabled: Boolean = true,
    val rampVolume: Boolean = false,
    val ignoreDnd: Boolean = false,
    /** Жёсткий потолок 10 секунд: wakelock не может жить дольше §0. */
    val signalDurationSeconds: Int = 8,
    /** Ежедневное напоминание о несделанных домашних заданиях. */
    val homeworkRemindersEnabled: Boolean = true,
    /** Время напоминания в минутах от полуночи. */
    val homeworkReminderMinutes: Int = 18 * 60,
    /** Включать задания отмеченных дополнительных расписаний в то же напоминание. */
    val parallelHomeworkRemindersEnabled: Boolean = true,
    /**
     * За сколько минут до первого урока показывать крупный отсчёт.
     * 0 — показывать всегда (sentinel, чтобы не добавлять отдельный флаг).
     */
    val timerPreviewMinutes: Int = 60,
    /**
     * Профили, которые дополнительно показываются на главном экране вместе с
     * активным. Пустое множество — обычный режим с одним расписанием.
     */
    val parallelProfileIds: Set<String> = emptySet(),
    /**
     * Пользователь уже открывал системные настройки батареи и подтвердил исключение.
     * Часть прошивок (ColorOS/MIUI) не обновляет системный флаг
     * isIgnoringBatteryOptimizations даже при выданном разрешении фоновой работы,
     * поэтому одного системного статуса для UX недостаточно: флаг останавливает
     * бесконечное предупреждение в настройках, а диагностика по-прежнему
     * показывает реальный системный статус.
     */
    val batteryOptimizationConfirmed: Boolean = false,
) {
    /**
     * Один PendingIntent на правило. Ограничение 16 правил не даёт разрастись
     * числу точных alarm'ов и остаться в бюджете §0.
     */
    val signalRules: List<SignalRule>
        get() = buildList {
            lessonEndOffsets.forEach { add(SignalRule(SignalKind.LESSON_END, it)) }
            lessonStartOffsets.forEach { add(SignalRule(SignalKind.LESSON_START, it)) }
            breakStartOffsets.forEach { add(SignalRule(SignalKind.BREAK_START, it)) }
            breakEndOffsets.forEach { add(SignalRule(SignalKind.BREAK_END, it)) }
        }
            .filter { it.offsetMinutes in 1..59 }
            .distinct()
            .sortedWith(compareBy({ it.kind.ordinal }, { it.offsetMinutes }))
            .take(EnergyContract.MAX_SIGNAL_RULES)

    /**
     * FGS обязан стартовать не позже первого предупреждения. Окно расширяется
     * максимумом оффсетов; это НЕ будит процесс, просто задаёт границу alarm'а.
     */
    val effectiveWindowPaddingMinutes: Int
        get() {
            val maxOffset = signalRules.maxOfOrNull { it.offsetMinutes } ?: 0
            return maxOf(windowPaddingMinutes, maxOffset + 2).coerceIn(1, 180)
        }

    val effectiveSignalDurationSeconds: Int
        get() = signalDurationSeconds.coerceIn(1, EnergyContract.MAX_SIGNAL_DURATION_SECONDS)

    val signalsFullyDisabled: Boolean
        get() = signalMode == SignalMode.SILENT ||
            (signalMode == SignalMode.VIBRATION_ONLY && !vibrationEnabled)

    /** 0 — отсчёт показывается всегда, без порога. */
    val timerPreviewAlways: Boolean
        get() = timerPreviewMinutes <= 0

    val timerPreviewThresholdMinutes: Int
        get() = timerPreviewMinutes.coerceAtLeast(0)
}
