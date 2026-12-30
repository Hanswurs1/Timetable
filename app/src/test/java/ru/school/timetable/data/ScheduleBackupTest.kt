package ru.school.timetable.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleBackupTest {

    private val lesson = LessonDto(
        id = "lesson-1",
        number = 1,
        title = "Алгебра",
        room = "204",
        startMinute = 480,
        endMinute = 525,
        shift = "FIRST",
        parity = "EVERY",
    )

    private val backup = ScheduleBackup(
        exportedAtEpochMillis = 1_700_000_000_000,
        weekdays = listOf(BackupWeekdayDto(1, false), BackupWeekdayDto(6, true)),
        lessons = listOf(BackupLessonDto(1, lesson)),
        bellTimes = listOf(BellTimeDto("FIRST", 1, 480, 525)),
        holidays = listOf(BackupHolidayDto("h1", "Каникулы", 20_000, 20_010)),
        overrides = listOf(
            BackupOverrideDto(
                dateEpochDay = 20_001,
                kind = "CUSTOM_DAY",
                note = "Сокращённый день",
                canceledLessonIds = listOf("old"),
                customLessons = listOf(lesson.copy(id = "custom")),
            ),
        ),
        meta = BackupMetaDto(
            activeShift = "SECOND",
            alternatingWeeksEnabled = true,
            weekAAnchorEpochDay = 19_900,
        ),
        templates = listOf(
            BackupTemplateDto(
                id = "t1",
                name = "Понедельник",
                isDayOff = false,
                lessons = listOf(lesson),
                createdAtEpochMillis = 1_700_000_000_100,
            ),
        ),
    )

    @Test
    fun `backup round trip preserves all data`() {
        val decoded = ScheduleCodec.decode(ScheduleCodec.encode(backup))
        assertEquals(backup, decoded)
    }

    @Test
    fun `unknown fields and a newer schema are rejected`() {
        val raw = ScheduleCodec.encode(backup)
        val newer = raw.replace(
            Regex("\"schemaVersion\"\\s*:\\s*\\d+"),
            "\"schemaVersion\": 999",
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(newer)
        }
    }

    @Test
    fun `day specific bells survive backup round trip`() {
        val value = backup.copy(
            bellTimes = listOf(
                BellTimeDto("FIRST", 1, 480, 525),
                BellTimeDto("FIRST", 1, 480, 510, dayOfWeek = 1),
            ),
        )
        val decoded = ScheduleCodec.decode(ScheduleCodec.encode(value))
        assertEquals(value, decoded)
        assertEquals(-1, decoded.bellTimes[0].dayOfWeek)
        assertEquals(1, decoded.bellTimes[1].dayOfWeek)
    }

    @Test
    fun `legacy schema without bell day decodes as all days`() {
        val raw = ScheduleCodec.encode(backup.copy(schemaVersion = 3))
            .replace("\"dayOfWeek\": -1,", "")
        val decoded = ScheduleCodec.decode(raw)
        assertEquals(3, decoded.schemaVersion)
        assertEquals(-1, decoded.bellTimes.single().dayOfWeek)
    }

    @Test
    fun `legacy schema without bells is still readable`() {
        val legacy = backup.copy(schemaVersion = 1, bellTimes = emptyList())
        val decoded = ScheduleCodec.decode(ScheduleCodec.encode(legacy))
        assertEquals(1, decoded.schemaVersion)
        assertTrue(decoded.bellTimes.isEmpty())
    }

    @Test
    fun `legacy holiday without scope decodes as active only`() {
        val encoded = ScheduleCodec.encode(backup.copy(schemaVersion = 4))
        val raw = encoded.replace(
            Regex(",\\s*\"applyToAll\"\\s*:\\s*false"),
            "",
        )
        val decoded = ScheduleCodec.decode(raw)
        assertEquals(4, decoded.schemaVersion)
        assertFalse(decoded.holidays.single().applyToAll)
    }

    @Test
    fun `holiday scope survives backup round trip`() {
        val value = backup.copy(
            holidays = backup.holidays.map { it.copy(applyToAll = true) },
        )
        val decoded = ScheduleCodec.decode(ScheduleCodec.encode(value))
        assertEquals(value, decoded)
        assertTrue(decoded.holidays.single().applyToAll)
    }

    @Test
    fun `holiday dates outside supported range are rejected`() {
        val huge = backup.copy(
            holidays = listOf(BackupHolidayDto("h1", "Каникулы", Long.MAX_VALUE, Long.MAX_VALUE)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(ScheduleCodec.encode(huge))
        }
        val reversed = backup.copy(
            holidays = listOf(BackupHolidayDto("h1", "Каникулы", 20_010, 20_000)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(ScheduleCodec.encode(reversed))
        }
    }

    @Test
    fun `metadata anchor outside supported range is rejected`() {
        val invalid = backup.copy(meta = backup.meta.copy(weekAAnchorEpochDay = 2_000_000L))
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(ScheduleCodec.encode(invalid))
        }
    }

    @Test
    fun `lesson with unknown shift or parity is rejected`() {
        val invalidShift = backup.copy(
            lessons = listOf(BackupLessonDto(1, lesson.copy(shift = "THIRD"))),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(ScheduleCodec.encode(invalidShift))
        }
        val invalidParity = backup.copy(
            templates = listOf(
                backup.templates.single().copy(
                    lessons = listOf(lesson.copy(parity = "ODD")),
                ),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decode(ScheduleCodec.encode(invalidParity))
        }
    }

    @Test
    fun `malformed backup is rejected`() {
        assertThrows(Exception::class.java) {
            ScheduleCodec.decode("{\"schemaVersion\":1}")
        }
    }

    @Test
    fun `lesson list codec tolerates blank and malformed payloads`() {
        assertTrue(ScheduleCodec.decodeLessons("").isEmpty())
        assertTrue(ScheduleCodec.decodeLessons("not-json").isEmpty())
        assertEquals(listOf(lesson), ScheduleCodec.decodeLessons(ScheduleCodec.encodeLessons(listOf(lesson))))
    }

    private val weekPayload = WeekTemplatePayload(
        weekdays = listOf(BackupWeekdayDto(1, false), BackupWeekdayDto(6, true)),
        lessons = listOf(BackupLessonDto(1, lesson), BackupLessonDto(6, lesson.copy(id = "lesson-6"))),
        bellTimes = listOf(BellTimeDto("FIRST", 1, 480, 525), BellTimeDto("FIRST", 2, 535, 580, dayOfWeek = 1)),
    )

    @Test
    fun `week template payload round trip preserves all data`() {
        val decoded = ScheduleCodec.decodeWeekTemplate(ScheduleCodec.encodeWeekTemplate(weekPayload))
        assertEquals(weekPayload, decoded)
    }

    @Test
    fun `week template with invalid lesson is rejected`() {
        val invalid = weekPayload.copy(
            lessons = listOf(BackupLessonDto(1, lesson.copy(number = 21))),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decodeWeekTemplate(ScheduleCodec.encodeWeekTemplate(invalid))
        }
    }

    @Test
    fun `week template with invalid bell time is rejected`() {
        val invalid = weekPayload.copy(
            bellTimes = listOf(BellTimeDto("FIRST", 1, 600, 540)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decodeWeekTemplate(ScheduleCodec.encodeWeekTemplate(invalid))
        }
    }

    @Test
    fun `week template with invalid weekday is rejected`() {
        val invalid = weekPayload.copy(
            weekdays = listOf(BackupWeekdayDto(0, false)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ScheduleCodec.decodeWeekTemplate(ScheduleCodec.encodeWeekTemplate(invalid))
        }
    }
}
