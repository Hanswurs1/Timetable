package ru.school.timetable.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.Timetable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class CombinedScheduleEngineTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val monday: LocalDate = LocalDate.of(2026, 12, 7)

    private fun lesson(id: String, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) =
        Lesson(
            id = id,
            number = 1,
            title = id,
            startMinute = startHour * 60 + startMinute,
            endMinute = endHour * 60 + endMinute,
        )

    private fun timetable(profileId: String, lessons: List<Lesson>): Timetable = Timetable(
        days = DayOfWeek.values().associateWith { day ->
            DaySchedule(
                dayOfWeek = day,
                isDayOff = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
                lessons = lessons,
            )
        },
        profileId = profileId,
    )

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = monday): Instant =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).toInstant(ZoneOffset.UTC)

    @Test
    fun `overlapping profiles share one window ending with the latest lesson`() {
        val primary = timetable("main", listOf(lesson("school", 8, 0, 9, 45)))
        val parallel = timetable("music", listOf(lesson("violin", 8, 30, 11, 0)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        val window = engine.nextActiveWindow(at(7, 50), zone, paddingMinutes = 15)
        assertNotNull(window)
        assertEquals(monday, window?.date)
        assertEquals(at(7, 45), window?.start)
        assertEquals(at(11, 0), window?.end)

        val late = engine.nextActiveWindow(at(10, 30), zone, paddingMinutes = 15)
        assertEquals(monday, late?.date)
        assertTrue(late?.contains(at(10, 30)) == true)
    }

    @Test
    fun `gap between profiles closes the window after main lessons`() {
        val primary = timetable("main", listOf(lesson("school", 8, 0, 9, 45)))
        val parallel = timetable("music", listOf(lesson("violin", 15, 0, 16, 0)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        val morning = engine.nextActiveWindow(at(8, 30), zone, paddingMinutes = 15)
        assertEquals(at(7, 45), morning?.start)
        assertEquals(at(9, 45), morning?.end)
        assertFalse(morning?.contains(at(9, 45)) == true)

        val afternoon = engine.nextActiveWindow(at(10, 0), zone, paddingMinutes = 15)
        assertEquals(monday, afternoon?.date)
        assertEquals(at(14, 45), afternoon?.start)
        assertEquals(at(16, 0), afternoon?.end)

        val tomorrow = engine.nextActiveWindow(at(16, 0), zone, paddingMinutes = 15)
        assertEquals(monday.plusDays(1), tomorrow?.date)
        assertEquals(at(7, 45, monday.plusDays(1)), tomorrow?.start)
    }

    @Test
    fun `display state prefers primary lesson then falls back to parallel`() {
        val primary = timetable("main", listOf(lesson("school", 8, 0, 9, 45)))
        val parallel = timetable("music", listOf(lesson("violin", 10, 30, 11, 30)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        val duringPrimary = engine.stateAt(at(8, 10), zone)
        assertEquals("main", duringPrimary.profileId)
        assertEquals(Phase.LESSON, duringPrimary.state.phase)
        assertEquals("school", duringPrimary.state.lesson?.id)

        val between = engine.stateAt(at(10, 0), zone)
        assertEquals("music", between.profileId)
        assertEquals(Phase.BEFORE_SCHOOL, between.state.phase)
        assertEquals(at(10, 30), between.state.segmentEnd)
        assertEquals("violin", between.state.nextLesson?.id)
    }

    @Test
    fun `parallel schedule keeps live window when primary is day off`() {
        val primary = timetable("main", emptyList())
        val parallel = timetable("music", listOf(lesson("violin", 8, 0, 9, 45)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        val window = engine.nextActiveWindow(at(7, 50), zone, paddingMinutes = 15)
        assertEquals(monday, window?.date)
        assertEquals(at(7, 45), window?.start)
        assertEquals(at(9, 45), window?.end)

        val before = engine.stateAt(at(7, 50), zone)
        assertEquals("music", before.profileId)
        assertEquals(Phase.BEFORE_SCHOOL, before.state.phase)

        val during = engine.stateAt(at(8, 10), zone)
        assertEquals("music", during.profileId)
        assertEquals(Phase.LESSON, during.state.phase)

        val nextDay = engine.nextActiveWindow(at(9, 45), zone, paddingMinutes = 15)
        assertEquals(monday.plusDays(1), nextDay?.date)
    }

    @Test
    fun `notification boundary tracks segment ends of both profiles`() {
        val primary = timetable(
            "main",
            listOf(
                lesson("first", 8, 0, 8, 45),
                lesson("second", 9, 0, 9, 45),
            ),
        )
        val parallel = timetable("music", listOf(lesson("violin", 8, 10, 10, 30)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        assertEquals(at(9, 0), engine.nextNotificationBoundary(at(8, 50), zone, 15))
        assertEquals(at(9, 45), engine.nextNotificationBoundary(at(9, 30), zone, 15))
        assertEquals(at(10, 30), engine.nextNotificationBoundary(at(9, 50), zone, 15))
        assertEquals(
            at(7, 45, monday.plusDays(1)),
            engine.nextNotificationBoundary(at(10, 30), zone, 15),
        )
    }

    @Test
    fun `next school lesson picks earliest first lesson across profiles`() {
        val primary = timetable("main", listOf(lesson("school", 9, 0, 10, 0)))
        val parallel = timetable("music", listOf(lesson("violin", 8, 0, 8, 45)))
        val engine = CombinedScheduleEngine(primary, listOf(parallel))

        val next = engine.nextSchoolLesson(at(12, 0), zone)

        assertEquals(monday.plusDays(1), next?.date)
        assertEquals("violin", next?.lesson?.id)
        assertEquals(at(8, 0, monday.plusDays(1)), next?.start)
    }
}
