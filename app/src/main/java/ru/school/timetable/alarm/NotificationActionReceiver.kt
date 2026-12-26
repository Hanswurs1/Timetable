package ru.school.timetable.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school.timetable.TimetableApp
import ru.school.timetable.core.AppLog
import ru.school.timetable.notifications.NotificationContract
import ru.school.timetable.widget.TimetableWidgetUpdater
import java.time.LocalDate

/**
 * Действия прямо из уведомления. Это пользовательское взаимодействие, поэтому
 * запуск FGS разрешён, но мы всё равно стартуем его только внутри активного
 * окна, чтобы не нарушать энергетический контракт.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            NotificationContract.ACTION_MARK_DAY_OFF -> handle(context) { app ->
                val epochDay = intent.getLongExtra(NotificationContract.EXTRA_EPOCH_DAY, Long.MIN_VALUE)
                if (epochDay == Long.MIN_VALUE) return@handle false
                app.container.timetableRepository.markDateOff(
                    date = LocalDate.ofEpochDay(epochDay),
                    profileId = intent.getStringExtra(NotificationContract.EXTRA_PROFILE_ID),
                )
                true
            }

            NotificationContract.ACTION_CANCEL_LESSON -> handle(context) { app ->
                val epochDay = intent.getLongExtra(NotificationContract.EXTRA_EPOCH_DAY, Long.MIN_VALUE)
                val lessonId = intent.getStringExtra(NotificationContract.EXTRA_LESSON_ID)
                if (epochDay == Long.MIN_VALUE || lessonId.isNullOrBlank()) return@handle false
                app.container.timetableRepository.cancelLessonOnDate(
                    date = LocalDate.ofEpochDay(epochDay),
                    lessonId = lessonId,
                    profileId = intent.getStringExtra(NotificationContract.EXTRA_PROFILE_ID),
                )
                true
            }
        }
    }

    private fun handle(
        context: Context,
        mutation: suspend (TimetableApp) -> Boolean,
    ) {
        val pendingResult = goAsync()
        val app = context.applicationContext as TimetableApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                if (!mutation(app)) return@launch
                val timeProvider = app.container.timeProvider
                val now = timeProvider.now()
                app.container.alarmScheduler.scheduleAll(
                    now = now,
                    immediateIfActive = true,
                )
                // Действие пользователя: сервис обновляется сразу внутри окна
                // или гасится, если правка закрыла текущее окно. Виджет
                // обновляем независимо от того, запущен ли foreground-сервис.
                app.container.serviceSupervisor.reconcile(
                    now = now,
                    zone = timeProvider.zone(),
                    forceStart = true,
                )
                TimetableWidgetUpdater.updateAll(app)
            } catch (error: Throwable) {
                // Действие из уведомления best-effort: не роняем процесс, но
                // оставляем след в logcat для диагностики.
                AppLog.w(TAG, "Notification action failed", error)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "NotificationAction"
    }
}
