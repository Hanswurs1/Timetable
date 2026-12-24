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
import ru.school.timetable.service.TimetableService
import java.time.Instant
import java.time.ZoneId

/**
 * BOOT_COMPLETED только пересоздаёт alarm'ы. FGS не запускается отсюда напрямую:
 * если сейчас идёт урок, scheduleAll(immediateIfActive = true) ставит точный
 * alarm через 2 секунды, и уже он стартует сервис — так соблюдается и системное
 * ограничение, и требование «FGS только по alarm».
 *
 * POWER_CONNECTED/QUICKBOOT_POWERON восстанавливают alarm'ы, если агрессивная
 * прошивка убила процесс или очистила AlarmManager в глубоком сне: подключение
 * зарядки — момент, когда система гарантированно снимает Doze. USER_PRESENT
 * манифестный receiver на Android 8+ не получает, поэтому ветка оставлена для
 * полноты, а основной путь разблокировки — динамический receiver в TimetableApp.
 */
class SystemEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // Явно проверяем action: receiver не должен реагировать на посторонний
        // explicit broadcast, даже если фильтр в manifest когда-то расширят.
        if (intent.action !in HANDLED_ACTIONS) return
        val pendingResult = goAsync()
        val app = context.applicationContext as TimetableApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                app.container.timetableRepository.ensureInitialized()
                app.container.alarmScheduler.scheduleAll(immediateIfActive = true)
                app.container.homeworkReminderScheduler.schedule()

                val snapshot = app.container.snapshotRepository.load()
                val now = Instant.now()
                val window = snapshot.combinedEngine().nextActiveWindow(
                    after = now,
                    zone = ZoneId.systemDefault(),
                    paddingMinutes = snapshot.settings.effectiveWindowPaddingMinutes,
                )
                if (window?.contains(now) != true) {
                    // Время/пояс изменились так, что окно уже закрыто. Гасим
                    // возможный старый FGS и его уведомление, не дожидаясь alarm.
                    context.stopService(Intent(context, TimetableService::class.java))
                    app.container.notificationPublisher.cancelLive()
                }
            } catch (error: Throwable) {
                // Boot receiver не должен падать: следующий запуск приложения
                // или AlarmManager повторит планирование.
                AppLog.w(TAG, "System event reschedule failed", error)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "SystemEventReceiver"

        const val ACTION_EXACT_ALARM_PERMISSION_CHANGED =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        const val ACTION_QUICKBOOT_POWERON = "android.intent.action.QUICKBOOT_POWERON"

        val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_POWER_CONNECTED,
            ACTION_QUICKBOOT_POWERON,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED,
        )
    }
}
