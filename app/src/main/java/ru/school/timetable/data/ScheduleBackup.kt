package ru.school.timetable.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class LessonDto(
    val id: String,
    val number: Int,
    val title: String = "",
    val room: String = "",
    val startMinute: Int,
    val endMinute: Int,
    val shift: String = "FIRST",
    val parity: String = "EVERY",
)

@Serializable
data class BackupLessonDto(
    val dayOfWeek: Int,
    val lesson: LessonDto,
    val profileId: String = "main",
)

@Serializable
data class BellTimeDto(
    val shift: String = "FIRST",
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
    val profileId: String = "main",
    /** -1 — общее время для всех дней, 1..7 — конкретный день. */
    val dayOfWeek: Int = -1,
)

@Serializable
data class BackupWeekdayDto(
    val dayOfWeek: Int,
    val isDayOff: Boolean,
    val profileId: String = "main",
)

@Serializable
data class BackupHolidayDto(
    val id: String,
    val title: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val profileId: String = "main",
    val applyToAll: Boolean = false,
)

@Serializable
data class BackupOverrideDto(
    val dateEpochDay: Long,
    val kind: String,
    val note: String = "",
    val canceledLessonIds: List<String> = emptyList(),
    val customLessons: List<LessonDto> = emptyList(),
    val profileId: String = "main",
)

@Serializable
data class BackupMetaDto(
    val activeShift: String = "FIRST",
    val alternatingWeeksEnabled: Boolean = false,
    val weekAAnchorEpochDay: Long,
    val activeProfileId: String = "main",
)

@Serializable
data class BackupTemplateDto(
    val id: String,
    val name: String,
    val isDayOff: Boolean,
    val lessons: List<LessonDto>,
    val createdAtEpochMillis: Long,
    val profileId: String = "main",
)

@Serializable
data class BackupProfileDto(
    val id: String,
    val name: String,
    val colorArgb: Int,
    val sortOrder: Int = 0,
)

@Serializable
data class BackupHomeworkDto(
    val id: String,
    val dateEpochDay: Long,
    val lessonNumber: Int = 0,
    val subject: String = "",
    val title: String = "",
    val dueEpochDay: Long,
    val done: Boolean = false,
    val kind: String = "TASK",
    val profileId: String = "main",
)

@Serializable
data class BackupNoteDto(
    val id: String,
    val dateEpochDay: Long,
    val subject: String = "",
    val text: String = "",
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val profileId: String = "main",
)

@Serializable
data class BackupTeacherDto(
    val subject: String,
    val name: String,
    val contact: String = "",
    val room: String = "",
    val profileId: String = "main",
)

/**
 * Содержимое шаблона недели: уроки по дням недели, звонки и выходные.
 * Профиль не сохраняется — применяется к активному профилю в момент применения.
 */
@Serializable
data class WeekTemplatePayload(
    val weekdays: List<BackupWeekdayDto> = emptyList(),
    val lessons: List<BackupLessonDto> = emptyList(),
    val bellTimes: List<BellTimeDto> = emptyList(),
)

@Serializable
data class ScheduleBackup(
    /** 5 — область применения каникул; 4 — звонки по дням недели; 3 — профили, ДЗ, заметки и преподаватели; 2 — звонки; 1 — старый формат. */
    val schemaVersion: Int = 5,
    val exportedAtEpochMillis: Long,
    val weekdays: List<BackupWeekdayDto> = emptyList(),
    val lessons: List<BackupLessonDto> = emptyList(),
    val bellTimes: List<BellTimeDto> = emptyList(),
    val holidays: List<BackupHolidayDto> = emptyList(),
    val overrides: List<BackupOverrideDto> = emptyList(),
    val meta: BackupMetaDto,
    val templates: List<BackupTemplateDto> = emptyList(),
    val profiles: List<BackupProfileDto> = emptyList(),
    val homework: List<BackupHomeworkDto> = emptyList(),
    val notes: List<BackupNoteDto> = emptyList(),
    val teachers: List<BackupTeacherDto> = emptyList(),
)

object ScheduleCodec {
    private val validEpochDayRange = -1_000_000L..1_000_000L
    private val validShifts = setOf("FIRST", "SECOND")
    private val validParities = setOf("EVERY", "A", "B")
    private val validOverrideKinds = setOf("DAY_OFF", "CANCEL_LESSONS", "CUSTOM_DAY")

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: ScheduleBackup): String = json.encodeToString(ScheduleBackup.serializer(), backup)

    fun decode(raw: String): ScheduleBackup {
        val value = json.decodeFromString(ScheduleBackup.serializer(), raw)
        require(value.schemaVersion in 1..5) { "Unsupported backup schema version: ${value.schemaVersion}" }
        require(value.meta.weekAAnchorEpochDay in validEpochDayRange) { "Invalid metadata" }
        require(value.meta.activeShift in validShifts) { "Invalid metadata" }
        require(value.weekdays.all { it.dayOfWeek in 1..7 }) { "Invalid weekday in backup" }
        require(
            value.lessons.all { it.dayOfWeek in 1..7 && it.lesson.isValid() },
        ) { "Invalid lesson in backup" }
        require(
            value.bellTimes.all { it.isValid() },
        ) { "Invalid bell time in backup" }
        require(
            value.holidays.all {
                it.startEpochDay in validEpochDayRange &&
                    it.endEpochDay in validEpochDayRange &&
                    it.endEpochDay >= it.startEpochDay
            },
        ) { "Invalid holiday in backup" }
        require(
            value.overrides.all {
                it.dateEpochDay in validEpochDayRange &&
                    it.kind in validOverrideKinds &&
                    it.customLessons.all { lesson -> lesson.isValid() }
            },
        ) { "Invalid override in backup" }
        require(
            value.homework.all {
                it.dateEpochDay in validEpochDayRange && it.dueEpochDay in validEpochDayRange
            },
        ) { "Invalid homework date in backup" }
        require(value.notes.all { it.dateEpochDay in validEpochDayRange }) {
            "Invalid note date in backup"
        }
        require(value.templates.all { template -> template.lessons.all { it.isValid() } }) {
            "Invalid template in backup"
        }
        require(value.profiles.all { it.id.isNotBlank() && it.name.isNotBlank() }) {
            "Invalid profile in backup"
        }
        return value
    }

    private fun LessonDto.isValid(): Boolean =
        id.isNotBlank() &&
            number in 1..20 &&
            startMinute in 0..1439 &&
            endMinute in 1..1440 &&
            endMinute > startMinute &&
            shift in validShifts &&
            parity in validParities

    private fun BellTimeDto.isValid(): Boolean =
        number in 1..20 &&
            startMinute in 0..1439 &&
            endMinute in 1..1440 &&
            endMinute > startMinute &&
            shift in validShifts &&
            (dayOfWeek == -1 || dayOfWeek in 1..7)

    /** JSON шаблона недели. Схема ScheduleBackup не меняется. */
    fun encodeWeekTemplate(payload: WeekTemplatePayload): String =
        json.encodeToString(WeekTemplatePayload.serializer(), payload)

    fun decodeWeekTemplate(raw: String): WeekTemplatePayload {
        val value = json.decodeFromString(WeekTemplatePayload.serializer(), raw)
        require(value.weekdays.all { it.dayOfWeek in 1..7 }) { "Invalid weekday in week template" }
        require(
            value.lessons.all { it.dayOfWeek in 1..7 && it.lesson.isValid() },
        ) { "Invalid lesson in week template" }
        require(value.bellTimes.all { it.isValid() }) { "Invalid bell time in week template" }
        return value
    }

    fun encodeLessons(lessons: List<LessonDto>): String =
        json.encodeToString(kotlinx.serialization.builtins.ListSerializer(LessonDto.serializer()), lessons)

    fun decodeLessons(raw: String): List<LessonDto> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(LessonDto.serializer()),
                raw,
            )
        }.getOrDefault(emptyList())
    }
}
