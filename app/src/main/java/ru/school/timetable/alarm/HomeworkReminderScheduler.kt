package ru.school.timetable.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import ru.school.timetable.core.SnapshotRepository
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Один небудильниковый alarm в сутки для напоминания о домашних заданиях.
 * Используется setAndAllowWhileIdle: точность не нужна, а расход пробуждений
 * остаётся в бюджете (не более одного раза в день).
 */
class HomeworkReminderScheduler(
    private val context: Context,
    private val snapshotRepository: SnapshotRepository,
) {
    fun cancel() {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.cancel(pendingIntent(PendingIntent.FLAG_NO_CREATE))
        }
    }

    suspend fun schedule() {
        val snapshot = snapshotRepository.load()
        val today = LocalDate.now()
        val active = snapshot.timetable.homework.filter {
            !it.done && !it.dueDate.isAfter(today.plusDays(1)) && !it.dueDate.isBefore(today.minusDays(1))
        }
        if (!snapshot.settings.homeworkRemindersEnabled || active.isEmpty()) {
            cancel()
            return
        }
        val minutes = snapshot.settings.homeworkReminderMinutes
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var target = now.toLocalDate()
            .atTime(minutes / 60, minutes % 60)
            .atZone(zone)
        if (!target.isAfter(now)) target = target.plusDays(1)

        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                target.toInstant().toEpochMilli(),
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
