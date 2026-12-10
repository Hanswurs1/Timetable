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
)

@Serializable
data class BellTimeDto(
    val shift: String = "FIRST",
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
)

@Serializable
data class BackupWeekdayDto(
    val dayOfWeek: Int,
    val isDayOff: Boolean,
)

@Serializable
data class BackupHolidayDto(
    val id: String,
    val title: String,
    val startEpochDay: Long,
    val endEpochDay: Long,
)

@Serializable
data class BackupOverrideDto(
    val dateEpochDay: Long,
    val kind: String,
    val note: String = "",
    val canceledLessonIds: List<String> = emptyList(),
    val customLessons: List<LessonDto> = emptyList(),
)

@Serializable
data class BackupMetaDto(
    val activeShift: String = "FIRST",
    val alternatingWeeksEnabled: Boolean = false,
    val weekAAnchorEpochDay: Long,
)

@Serializable
data class BackupTemplateDto(
    val id: String,
    val name: String,
    val isDayOff: Boolean,
    val lessons: List<LessonDto>,
    val createdAtEpochMillis: Long,
)

@Serializable
data class ScheduleBackup(
    /** 2 — время звонков вынесено в bellTimes; 1 — старый формат. */
    val schemaVersion: Int = 2,
    val exportedAtEpochMillis: Long,
    val weekdays: List<BackupWeekdayDto> = emptyList(),
    val lessons: List<BackupLessonDto> = emptyList(),
    val bellTimes: List<BellTimeDto> = emptyList(),
    val holidays: List<BackupHolidayDto> = emptyList(),
    val overrides: List<BackupOverrideDto> = emptyList(),
    val meta: BackupMetaDto,
    val templates: List<BackupTemplateDto> = emptyList(),
)

object ScheduleCodec {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(backup: ScheduleBackup): String = json.encodeToString(ScheduleBackup.serializer(), backup)

    fun decode(raw: String): ScheduleBackup {
        val value = json.decodeFromString(ScheduleBackup.serializer(), raw)
        require(value.schemaVersion in 1..2) { "Unsupported backup schema version: ${value.schemaVersion}" }
        require(value.meta.weekAAnchorEpochDay != Long.MIN_VALUE) { "Invalid metadata" }
        require(
            value.bellTimes.all {
                it.number in 1..20 &&
                    it.startMinute in 0..1439 &&
                    it.endMinute in 1..1440 &&
                    it.endMinute > it.startMinute &&
                    it.shift in setOf("FIRST", "SECOND")
            },
        ) { "Invalid bell time in backup" }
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
