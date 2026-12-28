package ru.school.timetable.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.school.timetable.TimetableApp
import ru.school.timetable.core.AppLog
import ru.school.timetable.core.SystemTimeProvider

/**
 * Единственная точка обновления виджета. Вызывается только по событиям
 * (изменение расписания или настроек, границы сегментов, системные события,
 * полночь, открытие окна таймера); периодического обновления нет — в
 * `timetable_widget_info.xml` `updatePeriodMillis="0"`.
 *
 * Обновление идёт через [runCatching]: ошибка Glance (например, на устройстве
 * без установленного виджета или при сбое WorkManager-сессии библиотеки) не
 * должна ломать планирование будильников и работу сервиса.
 *
 * После каждой перерисовки переносится один alarm на ближайшую полночь или
 * открытие окна таймера перед первым уроком, чтобы виджет переключался без
 * участия пользователя.
 */
object TimetableWidgetUpdater {
    private const val TAG = "TimetableWidgetUpdater"
    private const val DEFAULT_THRESHOLD_MINUTES = 30

    suspend fun updateAll(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            withContext(Dispatchers.IO) {
                TimetableWidget().updateAll(appContext)
            }
        }.onFailure { error ->
            AppLog.w(TAG, "Widget update failed", error)
        }
        scheduleRefresh(appContext)
    }

    /**
     * Пересчитывает ближайший alarm виджета по актуальному снимку расписания.
     * Вызывается после перерисовки и из системного обновления виджета, когда
     * `updateAll` не выполнялся.
     */
    internal suspend fun scheduleRefresh(context: Context) {
        runCatching {
            val container = ((context.applicationContext ?: context) as? TimetableApp)?.container
            val timeProvider = container?.timeProvider ?: SystemTimeProvider
            val now = timeProvider.now()
            val zone = timeProvider.zone()
            val snapshot = container?.snapshotRepository?.load()
            WidgetMidnightScheduler.schedule(
                context = context,
                now = now,
                zone = zone,
                firstLessonStart = snapshot?.combinedEngine()?.nextSchoolLesson(now, zone)?.start,
                timerPreviewMinutes = snapshot?.settings?.timerPreviewMinutes
                    ?: DEFAULT_THRESHOLD_MINUTES,
            )
        }.onFailure { error ->
            AppLog.w(TAG, "Widget refresh alarm schedule failed", error)
        }
    }
}
