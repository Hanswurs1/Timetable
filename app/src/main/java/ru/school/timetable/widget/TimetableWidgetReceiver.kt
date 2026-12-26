package ru.school.timetable.widget

import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

/**
 * Точка входа системных broadcast'ов AppWidget. Вся логика — в [TimetableWidget];
 * периодических обновлений нет (`updatePeriodMillis="0"`), поэтому система не
 * будит приложение по расписанию.
 */
class TimetableWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TimetableWidget()
}
