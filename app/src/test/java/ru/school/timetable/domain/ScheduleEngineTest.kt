package ru.school.timetable.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.OffReason
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.domain.model.SignalRule
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class ScheduleEngineTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val monday: LocalDate = LocalDate.of(2026, 12, 7)

    private val firstLesson = Lesson(
        id = "l1",
        number = 1,
        title = "Алгебра",
        room = "204",
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
    )
    private val secondLesson = Lesson(
        id = "l2",
        number = 2,
        title = "Геометрия",
        startMinute = 9 * 60,
        endMinute = 9 * 60 + 45,
    )

    private fun timetable(
        lessons: List<Lesson> = listOf(firstLesson, secondLesson),
        isDayOff: Boolean = false,
        holidays: List<HolidayRange> = emptyList(),
        overrides: Map<LocalDate, DateOverride> = emptyMap(),
        alternatingWeeks: Boolean = false,
        weekAStart: LocalDate = monday,
    ): Timetable = Timetable(
        days = DayOfWeek.values().associateWith { day ->
            DaySchedule(
                dayOfWeek = day,
                isDayOff = isDayOff || day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
                lessons = lessons,
            )
        },
        holidays = holidays,
        overrides = overrides,
        alternatingWeeksEnabled = alternatingWeeks,
        weekAStartMonday = weekAStart,
    )

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = monday): Instant =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).toInstant(ZoneOffset.UTC)

    @Test
    fun `state follows before school lesson break and after school`() {
        val engine = ScheduleEngine(timetable())

        val before = engine.stateAt(at(7, 50), zone)
        assertEquals(Phase.BEFORE_SCHOOL, before.phase)
        assertEquals(DayKind.SCHOOL_DAY, before.kind)
        assertEquals(at(8, 0), before.segmentEnd)
        assertEquals(firstLesson, before.nextLesson)

        val lesson = engine.stateAt(at(8, 10), zone)
        assertEquals(Phase.LESSON, lesson.phase)
        assertEquals(firstLesson, lesson.lesson)
        assertEquals(0, lesson.lessonIndex)
        assertEquals(2, lesson.totalLessons)
        assertEquals(at(8, 45), lesson.segmentEnd)

        val breakState = engine.stateAt(at(8, 50), zone)
        assertEquals(Phase.BREAK, breakState.phase)
        assertEquals(at(8, 45), breakState.segmentStart)
        assertEquals(at(9, 0), breakState.segmentEnd)
        assertEquals(secondLesson, breakState.nextLesson)
        assertEquals(1, breakState.lessonIndex)

        val after = engine.stateAt(at(9, 50), zone)
        assertEquals(Phase.AFTER_SCHOOL, after.phase)
        assertEquals(at(9, 45), after.segmentStart)
        assertEquals(LocalDate.of(2026, 12, 8), after.nextLessonDate)
        assertEquals(at(8, 0, LocalDate.of(2026, 12, 8)), after.nextSchoolStart)
    }

    @Test
    fun `adjacent lessons have no break segment`() {
        val adjacent = firstLesson.copy(endMinute = 9 * 60)
        val engine = ScheduleEngine(timetable(lessons = listOf(adjacent, secondLesson)))

        val transition = engine.nextTransition(at(8, 10), zone)
        assertEquals(Phase.LESSON, transition?.from)
        assertEquals(Phase.LESSON, transition?.to)
        assertEquals(at(9, 0), transition?.at)
        assertEquals(secondLesson, transition?.lesson)

        assertEquals(Phase.LESSON, engine.stateAt(at(8, 59), zone).phase)
        assertEquals(Phase.LESSON, engine.stateAt(at(9, 0), zone).phase)
    }

    @Test
    fun `weekend produces day off and next school info`() {
        val engine = ScheduleEngine(timetable())
        val saturday = LocalDate.of(2026, 12, 12)

        val state = engine.stateAt(at(12, 0, saturday), zone)
        assertEquals(Phase.DAY_OFF, state.phase)
        assertEquals(OffReason.WEEKEND, state.offReason)
        assertTrue(state.lessons.isEmpty())
        assertEquals(LocalDate.of(2026, 12, 14), state.nextLessonDate)
        assertEquals(at(8, 0, LocalDate.of(2026, 12, 14)), state.segmentEnd)
    }

    @Test
    fun `holiday overrides weekly schedule`() {
        val holiday = HolidayRange(
            id = "h1",
            title = "Зимние каникулы",
            start = monday,
            end = monday.plusDays(2),
        )
        val engine = ScheduleEngine(timetable(holidays = listOf(holiday)))

        val state = engine.stateAt(at(10, 0), zone)
        assertEquals(Phase.HOLIDAY, state.phase)
        assertEquals(DayKind.HOLIDAY, state.kind)
        assertEquals("Зимние каникулы", state.holidayTitle)
        assertEquals(at(8, 0, LocalDate.of(2026, 12, 10)), state.segmentEnd)
    }

    @Test
    fun `date exception day off wins over holiday and weekly schedule`() {
        val holiday = HolidayRange("h1", "Каникулы", monday, monday.plusDays(7))
        val override = DateOverride(date = monday, kind = DateOverrideKind.DAY_OFF)
        val engine = ScheduleEngine(
            timetable(holidays = listOf(holiday), overrides = mapOf(monday to override)),
        )

        val state = engine.stateAt(at(10, 0), zone)
        assertEquals(Phase.DAY_OFF, state.phase)
        assertEquals(OffReason.DATE_EXCEPTION, state.offReason)
        assertEquals("Каникулы", state.holidayTitle)
    }

    @Test
    fun `empty non day off schedule is treated as day off`() {
        val engine = ScheduleEngine(timetable(lessons = emptyList()))
        val state = engine.stateAt(at(10, 0), zone)
        assertEquals(Phase.DAY_OFF, state.phase)
        assertEquals(OffReason.EMPTY_SCHEDULE, state.offReason)
        assertNull(state.nextLesson)
    }

    @Test
    fun `cancel lessons exception removes only selected lesson`() {
        val override = DateOverride(
            date = monday,
            kind = DateOverrideKind.CANCEL_LESSONS,
            canceledLessonIds = setOf(firstLesson.id),
        )
        val engine = ScheduleEngine(timetable(overrides = mapOf(monday to override)))

        val day = engine.effectiveDay(monday)
        assertEquals(listOf(secondLesson), day.lessons)
        assertTrue(day.isSchoolDay)

        val state = engine.stateAt(at(8, 10), zone)
        assertEquals(Phase.BEFORE_SCHOOL, state.phase)
        assertEquals(secondLesson, state.nextLesson)
    }

    @Test
    fun `custom day replaces weekly schedule and removes canceled lessons`() {
        val custom = firstLesson.copy(id = "custom", startMinute = 10 * 60, endMinute = 10 * 60 + 30)
        val removed = secondLesson.copy(id = "removed")
        val override = DateOverride(
            date = monday,
            kind = DateOverrideKind.CUSTOM_DAY,
            lessons = listOf(custom, removed),
            canceledLessonIds = setOf(removed.id),
        )
        val engine = ScheduleEngine(timetable(overrides = mapOf(monday to override)))
        val day = engine.effectiveDay(monday)

        assertEquals(DayKind.SCHOOL_DAY, day.kind)
        assertEquals(listOf(custom), day.lessons)
        assertEquals(Phase.BEFORE_SCHOOL, engine.stateAt(at(9, 0), zone).phase)
        assertEquals(Phase.LESSON, engine.stateAt(at(10, 1), zone).phase)
    }

    @Test
    fun `overlapping lessons are clipped in a deterministic order`() {
        val longLesson = firstLesson.copy(startMinute = 8 * 60, endMinute = 9 * 60)
        val overlap = secondLesson.copy(startMinute = 8 * 60 + 30, endMinute = 9 * 60 + 30)
        val engine = ScheduleEngine(timetable(lessons = listOf(longLesson, overlap)))

        val day = engine.effectiveDay(monday)
        assertEquals(2, day.lessons.size)
        assertEquals(8 * 60, day.lessons[0].startMinute)
        assertEquals(9 * 60, day.lessons[0].endMinute)
        assertEquals(9 * 60, day.lessons[1].startMinute)
        assertEquals(9 * 60 + 30, day.lessons[1].endMinute)
        assertEquals(Phase.LESSON, engine.stateAt(at(9, 10), zone).phase)
    }

    @Test
    fun `invalid and zero duration lessons are dropped`() {
        val invalid = listOf(
            firstLesson.copy(id = "bad1", startMinute = -1, endMinute = 10),
            firstLesson.copy(id = "bad2", startMinute = 600, endMinute = 600),
            firstLesson.copy(id = "bad3", startMinute = 700, endMinute = 650),
        )
        val engine = ScheduleEngine(timetable(lessons = invalid))
        assertTrue(engine.effectiveDay(monday).lessons.isEmpty())
        assertEquals(Phase.DAY_OFF, engine.stateAt(at(10, 0), zone).phase)
    }

    @Test
    fun `alternating weeks filter parity relative to a monday anchor`() {
        val every = firstLesson.copy(id = "every", parity = WeekParity.EVERY)
        val weekA = secondLesson.copy(id = "a", parity = WeekParity.A)
        val weekB = secondLesson.copy(id = "b", parity = WeekParity.B)
        val engine = ScheduleEngine(
            timetable(
                lessons = listOf(every, weekA, weekB),
                alternatingWeeks = true,
                weekAStart = monday,
            ),
        )

        assertEquals(WeekParity.A, engine.parityFor(monday))
        assertEquals(WeekParity.A, engine.parityFor(monday.plusDays(4)))
        assertEquals(WeekParity.B, engine.parityFor(monday.plusDays(7)))
        assertEquals(WeekParity.A, engine.parityFor(monday.plusDays(14)))
        assertEquals(WeekParity.B, engine.parityFor(monday.minusDays(7)))

        val dayA = engine.effectiveDay(monday)
        val dayB = engine.effectiveDay(monday.plusDays(7))
        assertEquals(listOf("every", "a"), dayA.lessons.map { it.id })
        assertEquals(listOf("every", "b"), dayB.lessons.map { it.id })
    }

    @Test
    fun `active window includes configured padding and excludes off days`() {
        val engine = ScheduleEngine(timetable())
        val sunday = LocalDate.of(2026, 12, 6)

        val fromSunday = engine.nextActiveWindow(at(12, 0, sunday), zone, paddingMinutes = 15)
        assertNotNull(fromSunday)
        assertEquals(monday, fromSunday?.date)
        assertEquals(at(7, 45), fromSunday?.start)
        // Окно закрывается ровно с последним уроком, без хвоста после уроков.
        assertEquals(at(9, 45), fromSunday?.end)

        val inside = engine.nextActiveWindow(at(8, 30), zone, paddingMinutes = 15)
        assertEquals(monday, inside?.date)
        assertTrue(inside?.contains(at(8, 30)) == true)

        val afterSchool = engine.nextActiveWindow(at(9, 50), zone, paddingMinutes = 15)
        assertEquals(monday.plusDays(1), afterSchool?.date)
        assertEquals(at(7, 45, monday.plusDays(1)), afterSchool?.start)
    }

    @Test
    fun `notification boundary is the next segment end inside the window`() {
        val engine = ScheduleEngine(timetable())
        val sunday = LocalDate.of(2026, 12, 6)

        assertEquals(
            at(7, 45, monday),
            engine.nextNotificationBoundary(at(12, 0, sunday), zone, paddingMinutes = 15),
        )
        assertEquals(
            at(9, 0),
            engine.nextNotificationBoundary(at(8, 50), zone, paddingMinutes = 15),
        )
        assertEquals(
            at(9, 45),
            engine.nextNotificationBoundary(at(9, 30), zone, paddingMinutes = 15),
        )
        assertEquals(
            at(7, 45, monday.plusDays(1)),
            engine.nextNotificationBoundary(at(9, 45), zone, paddingMinutes = 15),
        )
    }

    @Test
    fun `signal occurrence respects offset and finds the next event`() {
        val engine = ScheduleEngine(timetable())
        val rule = SignalRule(SignalKind.LESSON_START, offsetMinutes = 1)

        assertEquals(at(7, 59), engine.nextSignalOccurrence(rule, at(7, 0), zone)?.time)
        assertEquals(at(8, 59), engine.nextSignalOccurrence(rule, at(7, 59), zone)?.time)
        assertEquals(at(7, 59, monday.plusDays(1)), engine.nextSignalOccurrence(rule, at(10, 0), zone)?.time)
        assertNull(engine.nextSignalOccurrence(rule.copy(offsetMinutes = 0), at(7, 0), zone))
    }

    @Test
    fun `break signals only exist for real gaps and both refer to the end`() {
        val engine = ScheduleEngine(timetable())
        val breakStart = SignalRule(SignalKind.BREAK_START, offsetMinutes = 1)
        val breakEnd = SignalRule(SignalKind.BREAK_END, offsetMinutes = 1)

        assertEquals(at(8, 44), engine.nextSignalOccurrence(breakStart, at(7, 0), zone)?.time)
        assertEquals(at(8, 59), engine.nextSignalOccurrence(breakEnd, at(7, 0), zone)?.time)

        val adjacent = ScheduleEngine(
            timetable(lessons = listOf(firstLesson.copy(endMinute = 9 * 60), secondLesson)),
        )
        assertNull(adjacent.nextSignalOccurrence(breakStart, at(7, 0), zone, horizonDays = 2))
        assertNull(adjacent.nextSignalOccurrence(breakEnd, at(7, 0), zone, horizonDays = 2))
    }

    @Test
    fun `midnight is not a wakeup and weekend points to monday window`() {
        val engine = ScheduleEngine(timetable())
        val mondayNight = LocalDateTime.of(monday, java.time.LocalTime.of(0, 30))
            .toInstant(ZoneOffset.UTC)
        val saturdayNight = LocalDateTime.of(monday.plusDays(5), java.time.LocalTime.of(0, 30))
            .toInstant(ZoneOffset.UTC)

        assertEquals(Phase.BEFORE_SCHOOL, engine.stateAt(mondayNight, zone).phase)
        assertEquals(at(7, 45, monday), engine.nextNotificationBoundary(mondayNight, zone, 15))
        assertEquals(Phase.DAY_OFF, engine.stateAt(saturdayNight, zone).phase)
        assertEquals(
            at(7, 45, monday.plusDays(7)),
            engine.nextNotificationBoundary(saturdayNight, zone, 15),
        )
    }

    @Test
    fun `window ends with last lesson and next boundary is next school start`() {
        val engine = ScheduleEngine(timetable())

        assertEquals(at(9, 45), engine.nextNotificationBoundary(at(9, 30), zone, 15))
        assertEquals(
            at(7, 45, monday.plusDays(1)),
            engine.nextNotificationBoundary(at(9, 45), zone, 15),
        )
        assertEquals(
            at(7, 45, monday.plusDays(1)),
            engine.nextNotificationBoundary(at(10, 0), zone, 15),
        )
    }

    @Test
    fun `canceling every lesson turns the date into a day off`() {
        val override = DateOverride(
            date = monday,
            kind = DateOverrideKind.CANCEL_LESSONS,
            canceledLessonIds = setOf(firstLesson.id, secondLesson.id),
        )
        val engine = ScheduleEngine(timetable(overrides = mapOf(monday to override)))
        val state = engine.stateAt(at(8, 10), zone)

        assertEquals(Phase.DAY_OFF, state.phase)
        assertEquals(OffReason.DATE_EXCEPTION, state.offReason)
        assertEquals(monday.plusDays(1), state.nextLessonDate)
    }

    @Test
    fun `empty timetable has no window boundary or signal`() {
        val engine = ScheduleEngine(timetable(lessons = emptyList()))

        assertNull(engine.nextActiveWindow(at(10, 0), zone, 15))
        assertNull(engine.nextNotificationBoundary(at(10, 0), zone, 15))
        assertNull(
            engine.nextSignalOccurrence(
                SignalRule(SignalKind.LESSON_START, offsetMinutes = 1),
                at(10, 0),
                zone,
            ),
        )
    }

    @Test
    fun `lesson ending at 24 hours maps to next midnight not 23 hours`() {
        val late = Lesson(
            id = "late",
            number = 1,
            title = "Поздний урок",
            startMinute = 23 * 60,
            endMinute = 24 * 60,
        )
        val engine = ScheduleEngine(timetable(lessons = listOf(late)))
        val state = engine.stateAt(at(23, 30), zone)

        assertEquals(Phase.LESSON, state.phase)
        assertEquals(at(0, 0, monday.plusDays(1)), state.segmentEnd)
        assertEquals(Instant.parse("2026-12-08T00:00:00Z"), state.segmentEnd)
    }

    @Test
    fun `zone conversion keeps wall clock times across daylight saving change`() {
        val newYork = ZoneId.of("America/New_York")
        val mondayAfterDst = LocalDate.of(2026, 3, 9)
        val engine = ScheduleEngine(timetable())
        val insideLesson = LocalDateTime.of(
            mondayAfterDst,
            java.time.LocalTime.of(8, 10),
        ).atZone(newYork).toInstant()
        val state = engine.stateAt(insideLesson, newYork)
        val end = state.segmentEnd.atZone(newYork).toLocalTime()

        assertEquals(Phase.LESSON, state.phase)
        assertEquals(mondayAfterDst, state.date)
        assertEquals(8 * 60 + 45, end.hour * 60 + end.minute)
    }

    @Test
    fun `only active shift is used by the engine`() {
        val secondShift = firstLesson.copy(
            id = "second",
            shift = Shift.SECOND,
            startMinute = 13 * 60,
            endMinute = 13 * 60 + 45,
        )
        val base = timetable(lessons = listOf(firstLesson, secondShift))
        val firstShiftEngine = ScheduleEngine(base)
        val secondShiftEngine = ScheduleEngine(base.copy(activeShift = Shift.SECOND))

        assertEquals(listOf(firstLesson), firstShiftEngine.effectiveDay(monday).lessons)
        assertEquals(listOf(secondShift), secondShiftEngine.effectiveDay(monday).lessons)
        assertFalse(firstShiftEngine.effectiveDay(monday).lessons.contains(secondShift))
    }

    @Test
    fun `next school lesson skips holidays empty days and weekends`() {
        val tuesday = monday.plusDays(1)
        val wednesday = monday.plusDays(2)
        val thursday = monday.plusDays(3)
        val friday = monday.plusDays(4)
        val holiday = HolidayRange("h1", "Каникулы", wednesday, thursday)
        val emptyFriday = DateOverride(
            date = friday,
            kind = DateOverrideKind.CANCEL_LESSONS,
            canceledLessonIds = setOf(firstLesson.id, secondLesson.id),
        )
        val engine = ScheduleEngine(
            timetable(
                holidays = listOf(holiday),
                overrides = mapOf(friday to emptyFriday),
            ),
        )

        val next = engine.nextSchoolLesson(at(10, 0, tuesday), zone)

        assertEquals(monday.plusDays(7), next?.date)
        assertEquals(firstLesson, next?.lesson)
        assertEquals(at(8, 0, monday.plusDays(7)), next?.start)
    }

    @Test
    fun `next school lesson uses supplied zone and is null without school days`() {
        val empty = ScheduleEngine(timetable(lessons = emptyList()))
        assertNull(empty.nextSchoolLesson(at(10, 0), zone))

        val moscow = ZoneId.of("Europe/Moscow")
        val engine = ScheduleEngine(timetable())
        val mondayLateUtc = LocalDateTime.of(monday, LocalTime.of(22, 30))
            .toInstant(ZoneOffset.UTC)
        val expectedStart = LocalDateTime.of(monday.plusDays(1), LocalTime.of(8, 0))
            .atZone(moscow)
            .toInstant()
        val next = engine.nextSchoolLesson(mondayLateUtc, moscow)

        assertEquals(monday.plusDays(1), next?.date)
        assertEquals(firstLesson, next?.lesson)
        assertEquals(expectedStart, next?.start)
    }
}
