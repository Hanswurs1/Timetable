package ru.school.timetable.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Точка входа системных broadcast'ов AppWidget. Вся логика — в [TimetableWidget];
 * периодических обновлений нет (`updatePeriodMillis="0"`), поэтому система не
 * будит приложение по расписанию.
 *
 * Ближайший alarm (полночь или открытие окна таймера перед первым уроком)
 * перепланируется при каждой отрисовке виджета внутри [TimetableWidget] и
 * после обновлений из [TimetableWidgetUpdater.updateAll]. Здесь только
 * освобождается alarm, когда виджетов не осталось.
 */
class TimetableWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimetableWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetMidnightScheduler.cancelIfUnused(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetMidnightScheduler.cancel(context)
    }
}
