package ru.school.timetable.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class WidgetMidnightScheduleTest {

    private val utc: ZoneId = ZoneOffset.UTC

    @Test
    fun `next local midnight is strictly after now in the supplied zone`() {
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

    @Test
    fun `refresh alarm opens the window before midnight for 10 30 and 60 minutes`() {
        val lessonStart = Instant.parse("2026-12-21T08:30:00Z")
        val now = Instant.parse("2026-12-21T07:00:00Z")

        assertEquals(
            Instant.parse("2026-12-21T08:20:00Z"),
            nextWidgetRefreshAt(now, utc, lessonStart, timerPreviewMinutes = 10),
        )
        assertEquals(
            Instant.parse("2026-12-21T08:00:00Z"),
            nextWidgetRefreshAt(now, utc, lessonStart, timerPreviewMinutes = 30),
        )
        assertEquals(
            Instant.parse("2026-12-21T07:30:00Z"),
            nextWidgetRefreshAt(now, utc, lessonStart, timerPreviewMinutes = 60),
        )
    }

    @Test
    fun `already open window falls back to next midnight`() {
        val lessonStart = Instant.parse("2026-12-21T08:30:00Z")
        val midnight = Instant.parse("2026-12-22T00:00:00Z")

        // Ровно на границе окно уже открыто (остаток равен порогу).
        assertEquals(
            midnight,
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T08:00:00Z"),
                utc,
                lessonStart,
                timerPreviewMinutes = 30,
            ),
        )
        assertEquals(
            midnight,
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T08:10:00Z"),
                utc,
                lessonStart,
                timerPreviewMinutes = 30,
            ),
        )
        assertEquals(
            midnight,
            nextWidgetRefreshAt(lessonStart, utc, lessonStart, timerPreviewMinutes = 30),
        )
    }

    @Test
    fun `future school day waits for midnight before the window alarm`() {
        val lessonStart = Instant.parse("2026-12-22T08:30:00Z")
        val now = Instant.parse("2026-12-21T15:00:00Z")

        // Окно завтра в 07:30, но раньше наступает полночь 22.12 00:00.
        assertEquals(
            Instant.parse("2026-12-22T00:00:00Z"),
            nextWidgetRefreshAt(now, utc, lessonStart, timerPreviewMinutes = 60),
        )
        // Переход через новый год: ближайшая полночь 01.01 00:00.
        assertEquals(
            Instant.parse("2027-01-01T00:00:00Z"),
            nextWidgetRefreshAt(
                Instant.parse("2026-12-31T23:50:00Z"),
                utc,
                Instant.parse("2027-01-01T08:30:00Z"),
                timerPreviewMinutes = 30,
            ),
        )
    }

    @Test
    fun `window crossing previous day is scheduled at midnight of the lesson day`() {
        val lessonStart = Instant.parse("2026-12-22T00:30:00Z")
        val midnight = Instant.parse("2026-12-22T00:00:00Z")

        // Порог 60 минут дал бы 21.12 23:30, но отсчёт включается после полуночи.
        assertEquals(
            midnight,
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T23:00:00Z"),
                utc,
                lessonStart,
                timerPreviewMinutes = 60,
            ),
        )
        // После полуночи окно уже открыто, следующий внеграничный момент — полночь 23.12.
        assertEquals(
            Instant.parse("2026-12-23T00:00:00Z"),
            nextWidgetRefreshAt(
                Instant.parse("2026-12-22T00:05:00Z"),
                utc,
                lessonStart,
                timerPreviewMinutes = 60,
            ),
        )
    }

    @Test
    fun `refresh alarm accounts for device timezone`() {
        val moscow = ZoneId.of("Europe/Moscow")
        // 06:30 MSK = 03:30Z, урок 08:30 MSK = 05:30Z, окно за 60 минут = 07:30 MSK = 04:30Z.
        assertEquals(
            Instant.parse("2026-12-21T04:30:00Z"),
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T03:30:00Z"),
                moscow,
                Instant.parse("2026-12-21T05:30:00Z"),
                timerPreviewMinutes = 60,
            ),
        )
    }

    @Test
    fun `no upcoming lesson keeps only midnight refresh`() {
        assertEquals(
            Instant.parse("2026-12-22T00:00:00Z"),
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T12:00:00Z"),
                utc,
                firstLessonStart = null,
                timerPreviewMinutes = 30,
            ),
        )
    }

    @Test
    fun `legacy threshold zero normalizes to thirty minutes`() {
        assertEquals(
            Instant.parse("2026-12-21T08:30:00Z"),
            nextWidgetRefreshAt(
                Instant.parse("2026-12-21T07:35:00Z"),
                utc,
                Instant.parse("2026-12-21T09:00:00Z"),
                timerPreviewMinutes = 0,
            ),
        )
    }
}
