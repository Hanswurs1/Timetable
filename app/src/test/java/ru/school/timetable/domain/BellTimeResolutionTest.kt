package ru.school.timetable.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.resolveBellTime
import java.time.DayOfWeek

class BellTimeResolutionTest {

    private val defaultBell = BellTime(
        number = 1,
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
    )
    private val mondayBell = defaultBell.copy(endMinute = 8 * 60 + 30, dayOfWeek = DayOfWeek.MONDAY.value)

    @Test
    fun `specific day wins over default`() {
        val bells = listOf(defaultBell, mondayBell)
        assertEquals(mondayBell, resolveBellTime(bells, Shift.FIRST, 1, DayOfWeek.MONDAY.value))
    }

    @Test
    fun `other days fall back to default`() {
        val bells = listOf(defaultBell, mondayBell)
        assertEquals(defaultBell, resolveBellTime(bells, Shift.FIRST, 1, DayOfWeek.TUESDAY.value))
    }

    @Test
    fun `without default only exact day is resolved`() {
        val bells = listOf(mondayBell)
        assertEquals(mondayBell, resolveBellTime(bells, Shift.FIRST, 1, DayOfWeek.MONDAY.value))
        assertNull(resolveBellTime(bells, Shift.FIRST, 1, DayOfWeek.TUESDAY.value))
    }

    @Test
    fun `timetable lookup falls back from day to all days`() {
        val timetable = Timetable(
            days = emptyMap(),
            bellTimes = listOf(defaultBell, mondayBell),
        )
        assertEquals(mondayBell, timetable.bellTime(Shift.FIRST, 1, DayOfWeek.MONDAY))
        assertEquals(defaultBell, timetable.bellTime(Shift.FIRST, 1, DayOfWeek.TUESDAY))
        assertEquals(defaultBell, timetable.bellTime(Shift.FIRST, 1))
    }

    @Test
    fun `bell validity accepts all days and real weekdays only`() {
        assertEquals(true, defaultBell.isValid)
        assertEquals(true, mondayBell.isValid)
        assertEquals(false, defaultBell.copy(dayOfWeek = 0).isValid)
        assertEquals(false, defaultBell.copy(dayOfWeek = 8).isValid)
    }
}
