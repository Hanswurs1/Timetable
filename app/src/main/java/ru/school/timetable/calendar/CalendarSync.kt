package ru.school.timetable.calendar

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import ru.school.timetable.R
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.prefs.localized
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.Timetable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Локальная интеграция с календарём устройства. Сеть не используется:
 * события пишутся в выбранный пользователем календарь через CalendarContract.
 * Метка в описании позволяет при повторном экспорте заменить только свои события.
 */
object CalendarSync {
    private const val MARKER = "[timetable-export]"

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Экспортирует ближайшие [days] дней в первый доступный для записи календарь.
     * Возвращает число созданных событий; 0 означает, что календарь не найден.
     */
    fun export(
        context: Context,
        timetable: Timetable,
        days: Int = 14,
        timeProvider: TimeProvider = SystemTimeProvider,
    ): Int {
        require(hasPermission(context)) { "Calendar permission is not granted" }
        val calendarId = writableCalendarId(context) ?: return 0
        val resolver = context.contentResolver
        runCatching {
            resolver.delete(
                CalendarContract.Events.CONTENT_URI,
                "${CalendarContract.Events.CALENDAR_ID} = ? AND " +
                    "${CalendarContract.Events.DESCRIPTION} LIKE ?",
                arrayOf(calendarId.toString(), "%$MARKER%"),
            )
        }

        val engine = ScheduleEngine(timetable)
        val zone = timeProvider.zone()
        val today = timeProvider.today()
        val localized = context.localized()
        var created = 0
        for (offset in 0 until days.coerceIn(1, 60)) {
            val date = today.plusDays(offset.toLong())
            val lessons = engine.effectiveDay(date).lessons
                .filter { it.shift == timetable.activeShift }
                .filter { it.title.isNotBlank() }
            for (lesson in lessons) {
                val start = LocalDateTime.of(date, LocalTime.MIN)
                    .plusMinutes(lesson.startMinute.toLong())
                    .atZone(zone)
                val end = if (lesson.endMinute >= 1440) {
                    LocalDateTime.of(date.plusDays(1), LocalTime.MIN).atZone(zone)
                } else {
                    LocalDateTime.of(date, LocalTime.MIN)
                        .plusMinutes(lesson.endMinute.toLong())
                        .atZone(zone)
                }
                val description = buildString {
                    if (lesson.teacherName.isNotBlank()) append(lesson.teacherName)
                    if (lesson.teacherContact.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(lesson.teacherContact)
                    }
                    if (lesson.room.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(
                            localized.getString(
                                R.string.notif_lesson_details_room,
                                lesson.room,
                            ),
                        )
                    }
                    if (isNotEmpty()) append("\n")
                    append(MARKER)
                }
                val values = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calendarId)
                    put(CalendarContract.Events.TITLE, lesson.title)
                    put(CalendarContract.Events.DESCRIPTION, description)
                    put(CalendarContract.Events.DTSTART, start.toInstant().toEpochMilli())
                    put(CalendarContract.Events.DTEND, end.toInstant().toEpochMilli())
                    put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                    put(CalendarContract.Events.HAS_ALARM, 0)
                }
                if (resolver.insert(CalendarContract.Events.CONTENT_URI, values) != null) {
                    created++
                }
            }
        }
        return created
    }

    private fun writableCalendarId(context: Context): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        var firstWritable: Long? = null
        var primaryWritable: Long? = null
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val access = cursor.getInt(1)
                    val primary = cursor.getInt(2) == 1
                    if (access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) {
                        if (firstWritable == null) firstWritable = id
                        if (primary) primaryWritable = id
                    }
                }
            }
        }
        return primaryWritable ?: firstWritable
    }
}
