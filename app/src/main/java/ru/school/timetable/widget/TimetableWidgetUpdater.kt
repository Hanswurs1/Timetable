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
 * полночь); периодического обновления нет — в `timetable_widget_info.xml`
 * `updatePeriodMillis="0"`.
 *
 * Обновление идёт через [runCatching]: ошибка Glance (например, на устройстве
 * без установленного виджета или при сбое WorkManager-сессии библиотеки) не
 * должна ломать планирование будильников и работу сервиса.
 *
 * После каждой перерисовки переносится один alarm на ближайшую полночь, чтобы
 * метка «Завтра/Послезавтра/дата» сменилась без участия пользователя.
 */
object TimetableWidgetUpdater {
    private const val TAG = "TimetableWidgetUpdater"

    suspend fun updateAll(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            withContext(Dispatchers.IO) {
                TimetableWidget().updateAll(appContext)
            }
        }.onFailure { error ->
            AppLog.w(TAG, "Widget update failed", error)
        }
        scheduleMidnightRefresh(appContext)
    }

    private fun scheduleMidnightRefresh(context: Context) {
        val timeProvider = runCatching {
            (context as? TimetableApp)?.container?.timeProvider
        }.getOrNull() ?: SystemTimeProvider
        WidgetMidnightScheduler.schedule(
            context = context,
            now = timeProvider.now(),
            zone = timeProvider.zone(),
        )
    }
}
