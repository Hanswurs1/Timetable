package ru.school.timetable.domain.import

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ImportDateResolverTest {

    private val monday = LocalDate.of(2026, 12, 28) // понедельник

    @Test
    fun `tuesday from monday resolves to tomorrow`() {
        assertEquals(
            LocalDate.of(2026, 12, 29),
            resolveDate(DayOfWeek.TUESDAY, monday),
        )
    }

    @Test
    fun `same weekday resolves to today`() {
        assertEquals(monday, resolveDate(DayOfWeek.MONDAY, monday))
    }

    @Test
    fun `sunday from monday resolves across the year boundary`() {
        assertEquals(
            LocalDate.of(2027, 1, 3),
            resolveDate(DayOfWeek.SUNDAY, monday),
        )
    }

    @Test
    fun `several weekdays resolve independently and keep order`() {
        val weekdays = listOf(
            DayOfWeek.TUESDAY,
            DayOfWeek.SUNDAY,
            DayOfWeek.MONDAY,
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 29),
                LocalDate.of(2027, 1, 3),
                LocalDate.of(2026, 12, 28),
            ),
            weekdays.map { resolveDate(it, monday) },
        )
    }

    @Test
    fun `full week resolves to the next seven days in order`() {
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 28),
                LocalDate.of(2026, 12, 29),
                LocalDate.of(2026, 12, 30),
                LocalDate.of(2026, 12, 31),
                LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 2),
                LocalDate.of(2027, 1, 3),
            ),
            DayOfWeek.values().map { resolveDate(it, monday) },
        )
    }

    @Test
    fun `explicit date wins over weekday`() {
        val explicit = LocalDate.of(2027, 1, 5)

        assertEquals(
            explicit,
            resolveDate(DayOfWeek.MONDAY, monday, explicitDate = explicit),
        )
    }
}
