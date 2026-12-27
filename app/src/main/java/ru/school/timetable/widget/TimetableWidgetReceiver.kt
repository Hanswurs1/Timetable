package ru.school.timetable.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Точка входа системных broadcast'ов AppWidget. Вся логика — в [TimetableWidget];
 * периодических обновлений нет (`updatePeriodMillis="0"`), поэтому система не
 * будит приложение по расписанию. Здесь лишь поддерживается один полуночный
 * alarm для пересчёта метки ближайшего учебного дня.
 */
class TimetableWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimetableWidget()

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetMidnightScheduler.schedule(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        WidgetMidnightScheduler.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetMidnightScheduler.cancel(context)
    }
}
