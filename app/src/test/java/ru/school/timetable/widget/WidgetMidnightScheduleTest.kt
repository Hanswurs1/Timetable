package ru.school.timetable.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class WidgetMidnightScheduleTest {

    @Test
    fun `next local midnight is strictly after now in the supplied zone`() {
        val utc = ZoneOffset.UTC
        assertEquals(
            Instant.parse("2026-12-21T00:00:00Z"),
            nextLocalMidnight(Instant.parse("2026-12-20T23:59:59Z"), utc),
        )
        assertEquals(
            Instant.parse("2026-12-21T00:00:00Z"),
            nextLocalMidnight(Instant.parse("2026-12-20T00:00:00Z"), utc),
        )
    }

    @Test
    fun `next local midnight follows device timezone rather than UTC date`() {
        val moscow = ZoneId.of("Europe/Moscow")
        // 2026-12-20T22:30Z is already 2026-12-21 01:30 in Moscow.
        assertEquals(
            Instant.parse("2026-12-21T21:00:00Z"),
            nextLocalMidnight(Instant.parse("2026-12-20T22:30:00Z"), moscow),
        )
    }
}
