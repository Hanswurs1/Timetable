package ru.school.timetable.alarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class HomeworkReminderScheduleTest {

    private val utc = ZoneId.of("UTC")
    private val reminderMinutes = 18 * 60

    @Test
    fun `before reminder time schedules the same local day`() {
        val now = Instant.parse("2026-12-14T09:00:00Z")

        val target = nextHomeworkReminderAt(now, utc, reminderMinutes)

        assertEquals(Instant.parse("2026-12-14T18:00:00Z"), target)
    }

    @Test
    fun `after reminder time schedules the next local day`() {
        val now = Instant.parse("2026-12-14T19:00:00Z")

        val target = nextHomeworkReminderAt(now, utc, reminderMinutes)

        assertEquals(Instant.parse("2026-12-15T18:00:00Z"), target)
    }

    @Test
    fun `exactly at reminder time schedules the next local day`() {
        val now = Instant.parse("2026-12-14T18:00:00Z")

        val target = nextHomeworkReminderAt(now, utc, reminderMinutes)

        assertEquals(Instant.parse("2026-12-15T18:00:00Z"), target)
    }

    @Test
    fun `reminder date follows the injected timezone rather than utc date`() {
        val zone = ZoneId.of("Asia/Vladivostok")
        val now = Instant.parse("2026-12-14T15:30:00Z")

        val target = nextHomeworkReminderAt(now, zone, reminderMinutes)

        assertEquals(Instant.parse("2026-12-15T08:00:00Z"), target)
    }

    @Test
    fun `reminder already passed in local timezone moves to tomorrow local day`() {
        val zone = ZoneId.of("Asia/Vladivostok")
        // 2026-12-15 18:30 local (UTC+10) — today's 18:00 reminder has passed.
        val now = Instant.parse("2026-12-15T08:30:00Z")

        val target = nextHomeworkReminderAt(now, zone, reminderMinutes)

        assertEquals(Instant.parse("2026-12-16T08:00:00Z"), target)
    }
}
