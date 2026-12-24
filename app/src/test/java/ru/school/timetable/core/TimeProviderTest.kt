package ru.school.timetable.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TimeProviderTest {

    private class FixedTimeProvider(
        var instant: Instant,
        private val fixedZone: ZoneId,
    ) : TimeProvider {
        override fun now(): Instant = instant

        override fun zone(): ZoneId = fixedZone
    }

    @Test
    fun `fixed provider computes today in its own zone`() {
        val instant = Instant.parse("2026-12-31T23:30:00Z")

        val utc = FixedTimeProvider(instant, ZoneId.of("UTC"))
        val moscow = FixedTimeProvider(instant, ZoneId.of("Europe/Moscow"))

        assertEquals(LocalDate.of(2026, 12, 31), utc.today())
        assertEquals(LocalDate.of(2027, 1, 1), moscow.today())
    }

    @Test
    fun `local date flips at local midnight not at utc midnight`() {
        val zone = ZoneId.of("Europe/Moscow")

        val beforeMidnight = Instant.parse("2026-12-31T20:59:59Z")
        val afterMidnight = Instant.parse("2026-12-31T21:00:00Z")

        assertEquals(LocalDate.of(2026, 12, 31), localDateAt(beforeMidnight, zone))
        assertEquals(LocalDate.of(2027, 1, 1), localDateAt(afterMidnight, zone))
    }

    @Test
    fun `today follows provider clock across midnight without restart`() {
        val instant = Instant.parse("2026-12-14T23:59:59Z")
        val provider = FixedTimeProvider(instant, ZoneId.of("UTC"))

        assertEquals(LocalDate.of(2026, 12, 14), provider.today())

        provider.instant = instant.plusSeconds(1)

        assertEquals(LocalDate.of(2026, 12, 15), provider.today())
    }

    @Test
    fun `provider exposes exactly the injected instant and zone`() {
        val instant = Instant.parse("2026-03-29T10:15:30Z")
        val zone = ZoneId.of("Asia/Vladivostok")
        val provider = FixedTimeProvider(instant, zone)

        assertEquals(instant, provider.now())
        assertEquals(zone, provider.zone())
    }
}
