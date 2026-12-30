package ru.school.timetable.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Отдельное расписание: школа, музыкальная школа, репетитор. */
@Entity(tableName = "schedule_profiles")
data class ScheduleProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorArgb: Int,
    val sortOrder: Int,
)

@Entity(
    tableName = "weekdays",
    primaryKeys = ["profileId", "dayOfWeek"],
)
data class WeekdayEntity(
    val profileId: String,
    val dayOfWeek: Int,
    val isDayOff: Boolean,
)

@Entity(
    tableName = "lessons",
    indices = [Index(value = ["profileId", "dayOfWeek"])],
)
data class LessonEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val dayOfWeek: Int,
    val number: Int,
    val title: String,
    val room: String,
    val shift: String,
    val parity: String,
)

/**
 * Время звонков хранится отдельно от уроков. Ключ — расписание, смена, номер
 * урока и день недели. dayOfWeek = -1 означает общее время для всех дней;
 * значение 1..7 задаёт отдельное время для конкретного дня.
 */
@Entity(
    tableName = "bell_times",
    primaryKeys = ["profileId", "shift", "number", "dayOfWeek"],
)
data class BellTimeEntity(
    val profileId: String,
    val shift: String,
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
    val dayOfWeek: Int = -1,
)

@Entity(tableName = "holidays")
data class HolidayEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val title: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    @ColumnInfo(defaultValue = "0")
    val applyToAll: Boolean = false,
)

@Entity(
    tableName = "date_overrides",
    primaryKeys = ["profileId", "dateEpochDay"],
)
data class DateOverrideEntity(
    val profileId: String,
    val dateEpochDay: Long,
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
    val profileId: String,
    val name: String,
    val isDayOff: Boolean,
    val lessonsJson: String,
    val createdAtEpochMillis: Long,
)

/**
 * Шаблон недели: снимок уроков, звонков и выходных одного профиля целиком.
 * payloadJson — WeekTemplatePayload (уроки по дням + звонки + выходные).
 * Шаблон не привязан к профилю: применяется к тому профилю, который активен
 * в момент применения.
 */
@Entity(tableName = "week_templates")
data class WeekTemplateEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAtEpochMillis: Long,
    val payloadJson: String,
)

@Entity(tableName = "schedule_meta")
data class ScheduleMetaEntity(
    @PrimaryKey val id: Int = 1,
    val activeShift: String = "FIRST",
    val alternatingWeeksEnabled: Boolean = false,
    val weekAAnchorEpochDay: Long,
    val activeProfileId: String = "main",
)

/** Домашнее задание. */
@Entity(
    tableName = "homework",
    indices = [Index(value = ["profileId", "dueEpochDay"])],
)
data class HomeworkEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val dateEpochDay: Long,
    val lessonNumber: Int,
    val subject: String,
    val title: String,
    val dueEpochDay: Long,
    val done: Boolean,
    val kind: String,
    val createdAtEpochMillis: Long,
)

/** Заметка по уроку. */
@Entity(
    tableName = "notes",
    indices = [Index(value = ["profileId", "dateEpochDay"])],
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val dateEpochDay: Long,
    val subject: String,
    val text: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
)

/** Словарь преподавателей. Ключ — предмет внутри расписания. */
@Entity(
    tableName = "teachers",
    primaryKeys = ["profileId", "subject"],
)
data class TeacherEntity(
    val profileId: String,
    val subject: String,
    val name: String,
    val contact: String,
    val room: String,
    val updatedAtEpochMillis: Long,
)
