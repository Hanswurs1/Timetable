package ru.school.timetable.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.prefs.SettingsRepository
import java.time.Instant
import java.time.ZoneId

/**
 * Один небудильниковый alarm в сутки для напоминания о домашних заданиях.
 * Используется setAndAllowWhileIdle: точность не нужна, а расход пробуждений
 * остаётся в бюджете (не более одного раза в день). Дополнительные расписания
 * не создают отдельных alarm'ов — их задания входят в то же уведомление.
 * Alarm ставится только когда есть что показать: несданные задания на сегодня
 * или завтра у активного либо выбранных дополнительных профилей.
 */
class HomeworkReminderScheduler(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val timetableRepository: TimetableRepository,
    private val timeProvider: TimeProvider = SystemTimeProvider,
) {
    fun cancel() {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.cancel(pendingIntent(PendingIntent.FLAG_NO_CREATE))
        }
    }

    suspend fun schedule() {
        val settings = settingsRepository.snapshot()
        val today = timeProvider.today()
        val profiles = timetableRepository.reminderProfiles(settings.parallelProfileIds)
        val hasUpcoming = orderedReminderProfiles(
            profiles = profiles,
            includeParallel = settings.parallelHomeworkRemindersEnabled,
        ).any { profile ->
            profile.homework.any {
                !it.done && (it.dueDate == today || it.dueDate == today.plusDays(1))
            }
        }
        if (!settings.homeworkRemindersEnabled || !hasUpcoming) {
            cancel()
            return
        }
        val target = nextHomeworkReminderAt(
            now = timeProvider.now(),
            zone = timeProvider.zone(),
            reminderMinutes = settings.homeworkReminderMinutes,
        )

        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                target.toEpochMilli(),
                pendingIntent(PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
    }

    private fun pendingIntent(flags: Int): PendingIntent {
        val intent = Intent(context, HomeworkReminderReceiver::class.java).apply {
            action = ACTION_HOMEWORK_REMINDER
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val ACTION_HOMEWORK_REMINDER = "ru.school.timetable.action.HOMEWORK_REMINDER"
        private const val REQUEST_CODE = 3102
    }
}

/**
 * Ближайший момент ежедневного напоминания (в минутах от полуночи) строго
 * после [now]. Если сегодняшнее время уже прошло или совпало с [now], берётся
 * завтрашний день; расчёт идёт в поясе [zone] из TimeProvider.
 */
internal fun nextHomeworkReminderAt(
    now: Instant,
    zone: ZoneId,
    reminderMinutes: Int,
): Instant {
    val localNow = now.atZone(zone)
    val candidate = localNow.toLocalDate()
        .atTime(reminderMinutes / 60, reminderMinutes % 60)
        .atZone(zone)
    return (if (candidate.isAfter(localNow)) candidate else candidate.plusDays(1)).toInstant()
}
