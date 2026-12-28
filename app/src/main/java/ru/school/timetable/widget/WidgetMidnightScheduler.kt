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
import ru.school.timetable.data.prefs.normalizeTimerPreviewMinutes
import java.time.Instant
import java.time.ZoneId

/**
 * Один будильник на ближайший момент, когда виджет должен пересчитаться без
 * участия пользователя:
 * - локальная полночь — меняет метку «Завтра/Послезавтра/дата» или переводит
 *   будущий учебный день в сегодняшний;
 * - открытие окна таймера перед первым уроком (начало первого урока дня минус
 *   порог 10/30/60 минут) — включает крупный отсчёт после полуночи.
 *
 * Будит только лёгкий broadcast-receiver, который просит
 * [TimetableWidgetUpdater.updateAll]; foreground-сервис и wake lock не
 * запускаются. Начало и конец уроков/перемен по-прежнему обрабатывает
 * существующий boundary-alarm из [ru.school.timetable.alarm.AlarmScheduler].
 */
object WidgetMidnightScheduler {
    const val ACTION_WIDGET_MIDNIGHT = "ru.school.timetable.action.WIDGET_MIDNIGHT"

    private const val REQUEST_CODE = 3201
    private const val TAG = "WidgetMidnightScheduler"
    private const val DEFAULT_THRESHOLD_MINUTES = 30

    fun schedule(
        context: Context,
        now: Instant = SystemTimeProvider.now(),
        zone: ZoneId = SystemTimeProvider.zone(),
        firstLessonStart: Instant? = null,
        timerPreviewMinutes: Int = DEFAULT_THRESHOLD_MINUTES,
    ) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val pendingIntent = pendingIntent(appContext, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            if (!hasWidgets(appContext)) {
                alarmManager.cancel(pendingIntent)
                return
            }
            val triggerAt = nextWidgetRefreshAt(
                now = now,
                zone = zone,
                firstLessonStart = firstLessonStart,
                timerPreviewMinutes = timerPreviewMinutes,
            ).toEpochMilli()
            if (canScheduleExact(alarmManager)) {
                runCatching {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAt,
                        pendingIntent,
                    )
                }.onFailure { error ->
                    AppLog.w(TAG, "Exact widget alarm failed, using inexact", error)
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
            AppLog.w(TAG, "Widget refresh alarm schedule failed", error)
        }
    }

    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
            val pendingIntent = pendingIntent(appContext, PendingIntent.FLAG_NO_CREATE) ?: return
            alarmManager.cancel(pendingIntent)
        }.onFailure { error ->
            AppLog.w(TAG, "Widget refresh alarm cancel failed", error)
        }
    }

    /**
     * Снимает alarm только если на рабочем столе не осталось ни одного виджета.
     * При удалении одного из нескольких виджетов уже поставленный alarm
     * остаётся актуальным и перезаписывается только следующим обновлением.
     */
    fun cancelIfUnused(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            if (!hasWidgets(appContext)) cancel(appContext)
        }.onFailure { error ->
            AppLog.w(TAG, "Widget refresh alarm cleanup failed", error)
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

/**
 * Ближайший момент вне границ урока/перемены, когда виджету нужно
 * перерисоваться: открытие окна таймера перед первым уроком или ближайшая
 * полночь — что раньше.
 *
 * Окно, попавшее на предыдущий календарный день (первый урок сразу после
 * полуночи), переносится на полночь: метка «Завтра» и отсутствие таймера
 * действуют до смены календарного дня, а после полуночи день становится
 * сегодняшним и отсчёт включается. Без ближайшего урока остаётся только
 * полночь.
 */
internal fun nextWidgetRefreshAt(
    now: Instant,
    zone: ZoneId,
    firstLessonStart: Instant?,
    timerPreviewMinutes: Int,
): Instant {
    val midnight = nextLocalMidnight(now, zone)
    if (firstLessonStart == null) return midnight
    val lessonDayStart = firstLessonStart.atZone(zone)
        .toLocalDate()
        .atStartOfDay(zone)
        .toInstant()
    val threshold = normalizeTimerPreviewMinutes(timerPreviewMinutes)
    val windowOpensAt = firstLessonStart.minusSeconds(threshold * 60L)
    val windowIsUsable = !windowOpensAt.isBefore(lessonDayStart) &&
        windowOpensAt.isAfter(now) &&
        windowOpensAt.isBefore(midnight)
    return if (windowIsUsable) windowOpensAt else midnight
}
