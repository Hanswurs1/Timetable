package ru.school.timetable.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school.timetable.MainActivity
import ru.school.timetable.R
import ru.school.timetable.TimetableApp
import ru.school.timetable.core.AppLog
import ru.school.timetable.data.prefs.localized
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.notifications.NotificationChannels
import java.time.LocalDate

/**
 * Показывает одно сводное напоминание о домашних заданиях и сразу переносит
 * следующий alarm на завтра. Никаких сетевых или фоновых циклов здесь нет.
 */
class HomeworkReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != HomeworkReminderScheduler.ACTION_HOMEWORK_REMINDER) return
        val pendingResult = goAsync()
        val app = context.applicationContext as TimetableApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                val snapshot = app.container.snapshotRepository.load()
                if (snapshot.settings.homeworkRemindersEnabled) {
                    val today = LocalDate.now()
                    val upcoming = snapshot.timetable.homework.filter {
                        !it.done && !it.dueDate.isBefore(today) && !it.dueDate.isAfter(today.plusDays(1))
                    }
                    if (upcoming.isNotEmpty()) publish(context, upcoming, today)
                }
                app.container.homeworkReminderScheduler.schedule()
            } catch (error: Throwable) {
                // Напоминание не должно ронять процесс; следующий запуск повторит.
                AppLog.w(TAG, "Homework reminder failed", error)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private fun publish(context: Context, items: List<Homework>, today: LocalDate) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val dueToday = items.count { it.dueDate == today }
        val dueTomorrow = items.count { it.dueDate.isAfter(today) }
        val localized = context.localized()
        val details = items
            .sortedBy { it.dueDate }
            .take(6)
            .joinToString("\n") { item ->
                localized.getString(R.string.homework_notification_line, item.subject, item.title)
            }
        val contentIntent = PendingIntent.getActivity(
            context,
            3200,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, NotificationChannels.HOMEWORK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(localized.getString(R.string.homework_notification_title))
            .setContentText(
                localized.getString(R.string.homework_notification_text, dueToday, dueTomorrow),
            )
            .setStyle(Notification.BigTextStyle().bigText(details))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .build()
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(HOMEWORK_NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val HOMEWORK_NOTIFICATION_ID = 3101
        const val TAG = "HomeworkReminder"
    }
}
