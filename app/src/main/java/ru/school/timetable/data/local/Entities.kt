package ru.school.timetable.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "weekdays")
data class WeekdayEntity(
    @PrimaryKey val dayOfWeek: Int,
    val isDayOff: Boolean,
)

@Entity(
    tableName = "lessons",
    indices = [Index("dayOfWeek")],
)
data class LessonEntity(
    @PrimaryKey val id: String,
    val dayOfWeek: Int,
    val number: Int,
    val title: String,
    val room: String,
    val shift: String,
    val parity: String,
)

/**
 * Время звонков хранится отдельно от уроков. Ключ — смена и номер урока;
 * поэтому один и тот же номер во всех днях недели имеет одинаковое время.
 */
@Entity(
    tableName = "bell_times",
    primaryKeys = ["shift", "number"],
)
data class BellTimeEntity(
    val shift: String,
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
)

@Entity(tableName = "holidays")
data class HolidayEntity(
    @PrimaryKey val id: String,
    val title: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
)

@Entity(tableName = "date_overrides")
data class DateOverrideEntity(
    @PrimaryKey val dateEpochDay: Long,
    val kind: String,
    val note: String,
    /** CSV идентификаторов отменённых уроков. */
    val canceledLessonIds: String,
    /** JSON списка уроков для CUSTOM_DAY. */
    val customLessonsJson: String,
)

@Entity(tableName = "templates")
data class TemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val isDayOff: Boolean,
    val lessonsJson: String,
    val createdAtEpochMillis: Long,
)

@Entity(tableName = "schedule_meta")
data class ScheduleMetaEntity(
    @PrimaryKey val id: Int = 1,
    val activeShift: String = "FIRST",
    val alternatingWeeksEnabled: Boolean = false,
    val weekAAnchorEpochDay: Long,
)
