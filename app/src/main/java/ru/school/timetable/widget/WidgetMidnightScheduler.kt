package ru.school.timetable.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import ru.school.timetable.core.AppLog
import ru.school.timetable.core.SystemTimeProvider
import java.time.Instant
import java.time.ZoneId

/**
 * Один будильник на ближайшую локальную полночь для пересчёта метки
 * ближайшего учебного дня. В полночь виджет либо переходит в обычный режим
 * «сегодня» (если новый день учебный), либо меняет «Завтра/Послезавтра/дату».
 *
 * Будит только лёгкий broadcast-receiver, который просит
 * [TimetableWidgetUpdater.updateAll]; foreground-сервис и wake lock не
 * запускаются. Начало урока и границы сегментов по-прежнему обрабатывает
 * существующий boundary-alarm из [ru.school.timetable.alarm.AlarmScheduler].
 */
object WidgetMidnightScheduler {
    const val ACTION_WIDGET_MIDNIGHT = "ru.school.timetable.action.WIDGET_MIDNIGHT"

    private const val REQUEST_CODE = 3201
    private const val TAG = "WidgetMidnightScheduler"

    fun schedule(
        context: Context,
        now: Instant = SystemTimeProvider.now(),
        zone: ZoneId = SystemTimeProvider.zone(),
    ) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val pendingIntent = pendingIntent(appContext, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            if (!hasWidgets(appContext)) {
                alarmManager.cancel(pendingIntent)
                return
            }
            val triggerAt = nextLocalMidnight(now, zone).toEpochMilli()
            if (canScheduleExact(alarmManager)) {
                runCatching {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAt,
                        pendingIntent,
                    )
                }.onFailure { error ->
                    AppLog.w(TAG, "Exact midnight alarm failed, using inexact", error)
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAt,
                        pendingIntent,
                    )
                }
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    pendingIntent,
                )
            }
        }.onFailure { error ->
            AppLog.w(TAG, "Widget midnight alarm schedule failed", error)
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val pendingIntent = pendingIntent(appContext, PendingIntent.FLAG_NO_CREATE) ?: return
            alarmManager.cancel(pendingIntent)
        }.onFailure { error ->
            AppLog.w(TAG, "Widget midnight alarm cancel failed", error)
        }
    }

    private fun canScheduleExact(alarmManager: AlarmManager): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }

    private fun hasWidgets(context: Context): Boolean = runCatching {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, TimetableWidgetReceiver::class.java)
        manager.getAppWidgetIds(component).isNotEmpty()
    }.getOrDefault(true)

    private fun pendingIntent(context: Context, flags: Int): PendingIntent? {
        val intent = Intent(context, WidgetMidnightReceiver::class.java).apply {
            action = ACTION_WIDGET_MIDNIGHT
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Ближайшая локальная полночь строго после [now] в поясе [zone]. */
internal fun nextLocalMidnight(now: Instant, zone: ZoneId): Instant =
    now.atZone(zone)
        .toLocalDate()
        .plusDays(1)
        .atStartOfDay(zone)
        .toInstant()
