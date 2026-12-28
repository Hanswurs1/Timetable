package ru.school.timetable.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.R
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.OffReason
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.UpcomingLesson
import ru.school.timetable.presentation.DisplayText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class TimetableWidgetPresentationTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val monday: LocalDate = LocalDate.of(2026, 12, 21)
    private val tuesday: LocalDate = monday.plusDays(1)
    private val wednesday: LocalDate = monday.plusDays(2)
    private val now: Instant = Instant.parse("2026-12-21T08:15:00Z")
    private val lessonEnd: Instant = Instant.parse("2026-12-21T08:45:00Z")

    private val physics = Lesson(
        id = "l1",
        number = 1,
        title = "Физика",
        room = "101",
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
    )
    private val algebra = Lesson(
        id = "l2",
        number = 2,
        title = "Алгебра",
        room = "202",
        startMinute = 9 * 60,
        endMinute = 9 * 60 + 45,
    )

    private fun state(
        phase: Phase,
        date: LocalDate = monday,
        segmentStart: Instant = lessonEnd.minusSeconds(45 * 60L),
        segmentEnd: Instant = lessonEnd,
        lesson: Lesson? = if (phase == Phase.LESSON) physics else null,
        nextLesson: Lesson? = algebra,
        nextDate: LocalDate? = when (phase) {
            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> date.plusDays(1)
            else -> date
        },
        nextSchoolStart: Instant? = null,
        offReason: OffReason? = when (phase) {
            Phase.DAY_OFF -> OffReason.WEEKEND
            Phase.HOLIDAY -> OffReason.HOLIDAY
            else -> null
        },
        holidayTitle: String? = if (phase == Phase.HOLIDAY) "Зимние каникулы" else null,
        lessons: List<Lesson> = when (phase) {
            Phase.DAY_OFF, Phase.HOLIDAY -> emptyList()
            Phase.BEFORE_SCHOOL -> listOfNotNull(nextLesson)
            else -> listOfNotNull(lesson, nextLesson)
        },
        lessonIndex: Int? = when (phase) {
            Phase.LESSON -> 0
            Phase.BREAK -> 1
            Phase.AFTER_SCHOOL -> 1
            else -> null
        },
    ): DayState = DayState(
        date = date,
        zone = zone,
        kind = when (phase) {
            Phase.DAY_OFF -> DayKind.DAY_OFF
            Phase.HOLIDAY -> DayKind.HOLIDAY
            else -> DayKind.SCHOOL_DAY
        },
        phase = phase,
        offReason = offReason,
        segmentStart = segmentStart,
        segmentEnd = segmentEnd,
        lessons = lessons,
        lesson = lesson,
        lessonIndex = lessonIndex,
        totalLessons = lessons.size,
        nextLesson = nextLesson,
        nextLessonDate = nextDate,
        nextSchoolStart = nextSchoolStart,
        holidayTitle = holidayTitle,
    )

    private fun assertRes(
        expectedId: Int,
        expectedArgs: List<Any> = emptyList(),
        actual: DisplayText?,
        message: String = "",
    ) {
        assertTrue("$message: expected Res($expectedId) but was $actual", actual is DisplayText.Res)
        val res = actual as DisplayText.Res
        assertEquals("$message id", expectedId, res.id)
        assertEquals("$message args", expectedArgs, res.args)
    }

    private fun nextLessonWithRoom(lesson: Lesson = algebra): DisplayText.Res {
        val subject: Any = lesson.title
        val room = DisplayText.Res(R.string.notif_lesson_details_room, listOf(lesson.room))
        return DisplayText.Res(R.string.widget_next_lesson_room, listOf(subject, room))
    }

    @Test
    fun `lesson shows numbered subject next lesson and always counts down to lesson end`() {
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.LESSON),
            now = now,
            timerPreviewMinutes = 10,
        )

        assertRes(R.string.lesson_named, listOf(1, "Физика"), model.status, "status")
        assertNull(model.time)
        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Алгебра", DisplayText.Res(R.string.notif_lesson_details_room, listOf("202"))),
            model.detail,
            "detail",
        )
        val timer = model.timer
        assertNotNull(timer)
        assertEquals(lessonEnd, timer?.target)
        assertRes(R.string.widget_timer_until_end, actual = timer?.caption, message = "caption")
        assertNull(model.upcoming)
        assertFalse(model.upcomingEmpty)
    }

    @Test
    fun `lesson without title uses plain lesson number`() {
        val untitled = physics.copy(title = "")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.LESSON, lesson = untitled),
            now = now,
            timerPreviewMinutes = 30,
        )

        assertRes(R.string.lesson_plain, listOf(1), model.status, "status")
        assertEquals(lessonEnd, model.timer?.target)
    }

    @Test
    fun `last lesson still shows next school day lesson with room and counts down to end`() {
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.LESSON,
                nextLesson = algebra,
                nextDate = tuesday,
                lessons = listOf(physics),
            ),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Алгебра", DisplayText.Res(R.string.notif_lesson_details_room, listOf("202"))),
            model.detail,
            "detail",
        )
        assertEquals(lessonEnd, model.timer?.target)
        assertRes(R.string.widget_timer_until_end, actual = model.timer?.caption, message = "caption")
        assertNull(model.upcoming)
        assertFalse(model.upcomingEmpty)
    }

    @Test
    fun `break always counts down to next lesson start with caption`() {
        val breakEnd = Instant.parse("2026-12-21T09:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.BREAK,
                segmentStart = lessonEnd,
                segmentEnd = breakEnd,
                lessons = listOf(physics, algebra),
            ),
            now = Instant.parse("2026-12-21T08:50:00Z"),
            timerPreviewMinutes = 10,
        )

        assertRes(R.string.phase_break, listOf(15), model.status, "status")
        assertNull(model.time)
        assertEquals(nextLessonWithRoom(), model.detail)
        val timer = model.timer
        assertNotNull(timer)
        assertEquals(breakEnd, timer?.target)
        assertRes(R.string.widget_upcoming_caption, actual = timer?.caption, message = "caption")
        assertNull(model.upcoming)
        assertFalse(model.upcomingEmpty)
    }

    @Test
    fun `before school outside window shows start time and first lesson without timer`() {
        val firstBell = Instant.parse("2026-12-21T08:30:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.BEFORE_SCHOOL,
                segmentEnd = firstBell,
                nextLesson = physics,
                lessons = listOf(physics, algebra),
            ),
            now = Instant.parse("2026-12-21T07:00:00Z"),
            timerPreviewMinutes = 30,
        )

        assertRes(R.string.phase_before_school, actual = model.status, message = "status")
        assertRes(R.string.widget_time_starts, listOf("08:30"), model.time, "time")
        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Физика", DisplayText.Res(R.string.notif_lesson_details_room, listOf("101"))),
            model.detail,
            "detail",
        )
        assertNull(model.timer)
        assertNull(model.upcoming)
        assertFalse(model.upcomingEmpty)
    }

    @Test
    fun `before school timer opens exactly at threshold and hides one second earlier`() {
        val firstBell = Instant.parse("2026-12-21T08:30:00Z")
        fun modelAt(moment: Instant) = buildTimetableWidgetPresentation(
            state = state(
                Phase.BEFORE_SCHOOL,
                segmentEnd = firstBell,
                nextLesson = physics,
                lessons = listOf(physics, algebra),
            ),
            now = moment,
            timerPreviewMinutes = 30,
        )

        // Остаток ровно 30 минут — таймер уже виден.
        val atBoundary = modelAt(Instant.parse("2026-12-21T08:00:00Z"))
        assertRes(R.string.phase_before_school, actual = atBoundary.status, message = "status")
        assertNull(atBoundary.time)
        val boundaryTimer = atBoundary.timer
        assertNotNull(boundaryTimer)
        assertEquals(firstBell, boundaryTimer?.target)
        assertRes(
            R.string.widget_upcoming_caption,
            actual = boundaryTimer?.caption,
            message = "boundary caption",
        )
        assertEquals(nextLessonWithRoom(physics), atBoundary.detail)

        // На секунду раньше окно ещё закрыто.
        val justBefore = modelAt(Instant.parse("2026-12-21T07:59:59Z"))
        assertNull(justBefore.timer)
        assertRes(R.string.widget_time_starts, listOf("08:30"), justBefore.time, "just before time")

        // Внутри окна таймер идёт до первого звонка.
        val inside = modelAt(Instant.parse("2026-12-21T08:10:00Z"))
        assertEquals(firstBell, inside.timer?.target)
        assertNull(inside.time)

        assertFalse(
            "at the lesson start the countdown target is not in the future",
            isFirstLessonTimerOpen(firstBell, firstBell, 30),
        )
        assertFalse(isFirstLessonTimerOpen(firstBell.plusSeconds(60), firstBell, 30))
    }

    @Test
    fun `before school window respects 10 30 and 60 minute thresholds`() {
        val firstBell = Instant.parse("2026-12-21T10:00:00Z")
        val baseState = state(
            Phase.BEFORE_SCHOOL,
            segmentStart = Instant.parse("2026-12-21T00:00:00Z"),
            segmentEnd = firstBell,
            nextLesson = physics,
            lessons = listOf(physics, algebra),
        )

        for (threshold in listOf(10, 30, 60)) {
            val boundary = firstBell.minusSeconds(threshold * 60L)
            val atBoundary = buildTimetableWidgetPresentation(
                state = baseState,
                now = boundary,
                timerPreviewMinutes = threshold,
            )
            assertEquals("threshold $threshold target", firstBell, atBoundary.timer?.target)
            assertRes(
                R.string.widget_upcoming_caption,
                actual = atBoundary.timer?.caption,
                message = "threshold $threshold caption",
            )
            assertNull("threshold $threshold boundary time", atBoundary.time)

            val oneSecondBefore = buildTimetableWidgetPresentation(
                state = baseState,
                now = boundary.minusSeconds(1),
                timerPreviewMinutes = threshold,
            )
            assertNull("threshold $threshold closed timer", oneSecondBefore.timer)
            assertRes(
                R.string.widget_time_starts,
                listOf("10:00"),
                oneSecondBefore.time,
                "threshold $threshold closed time",
            )

            val inside = buildTimetableWidgetPresentation(
                state = baseState,
                now = boundary.plusSeconds(30),
                timerPreviewMinutes = threshold,
            )
            assertEquals("threshold $threshold inside", firstBell, inside.timer?.target)
        }
    }

    @Test
    fun `widget timer picks lesson end for lesson and next start for break and first lesson window`() {
        val lessonStart = Instant.parse("2026-12-21T08:00:00Z")
        val lessonFinish = Instant.parse("2026-12-21T08:45:00Z")
        val nextStart = Instant.parse("2026-12-21T09:00:00Z")

        val lessonTimer = widgetTimer(Phase.LESSON, lessonStart, lessonFinish, 10)
        assertEquals(lessonFinish, lessonTimer?.target)
        assertRes(
            R.string.widget_timer_until_end,
            actual = lessonTimer?.caption,
            message = "lesson caption",
        )

        val breakTimer = widgetTimer(Phase.BREAK, lessonFinish, nextStart, 10)
        assertEquals(nextStart, breakTimer?.target)
        assertRes(
            R.string.widget_upcoming_caption,
            actual = breakTimer?.caption,
            message = "break caption",
        )

        assertNull(widgetTimer(Phase.BEFORE_SCHOOL, nextStart.minusSeconds(31 * 60), nextStart, 30))
        val windowTimer = widgetTimer(Phase.BEFORE_SCHOOL, nextStart.minusSeconds(30 * 60), nextStart, 30)
        assertEquals(nextStart, windowTimer?.target)
        assertRes(
            R.string.widget_upcoming_caption,
            actual = windowTimer?.caption,
            message = "window caption",
        )

        for (phase in listOf(Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY)) {
            assertNull("$phase has no timer", widgetTimer(phase, lessonStart, nextStart, 60))
        }
    }

    @Test
    fun `first lesson window compares remaining time to threshold`() {
        val start = Instant.parse("2026-12-21T09:00:00Z")
        assertFalse(isFirstLessonTimerOpen(start.minusSeconds(30 * 60L + 1), start, 30))
        assertTrue(isFirstLessonTimerOpen(start.minusSeconds(30 * 60L), start, 30))
        assertTrue(isFirstLessonTimerOpen(start.minusSeconds(30 * 60L - 1), start, 30))
        assertFalse(isFirstLessonTimerOpen(start.minusSeconds(31 * 60L), start, 10))
        assertTrue(isFirstLessonTimerOpen(start.minusSeconds(10 * 60L), start, 10))
        assertFalse(isFirstLessonTimerOpen(start.minusSeconds(61 * 60L), start, 60))
        assertTrue(isFirstLessonTimerOpen(start.minusSeconds(60 * 60L), start, 60))
    }

    @Test
    fun `legacy zero threshold is treated as thirty minutes`() {
        val firstBell = Instant.parse("2026-12-21T08:30:00Z")
        val baseState = state(
            Phase.BEFORE_SCHOOL,
            segmentEnd = firstBell,
            nextLesson = physics,
            lessons = listOf(physics, algebra),
        )

        val insideThirty = buildTimetableWidgetPresentation(
            state = baseState,
            now = Instant.parse("2026-12-21T08:10:00Z"),
            timerPreviewMinutes = 0,
        )
        assertEquals(firstBell, insideThirty.timer?.target)

        val beforeThirty = buildTimetableWidgetPresentation(
            state = baseState,
            now = Instant.parse("2026-12-21T07:00:00Z"),
            timerPreviewMinutes = 0,
        )
        assertNull(beforeThirty.timer)
        assertRes(R.string.widget_time_starts, listOf("08:30"), beforeThirty.time, "time")
    }

    @Test
    fun `after school shows tomorrow label first lesson start time and no timer`() {
        val start = Instant.parse("2026-12-22T09:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = algebra, nextDate = tuesday),
            now = now,
            timerPreviewMinutes = 30,
            upcomingLesson = UpcomingLesson(tuesday, algebra, start),
        )

        assertRes(R.string.widget_upcoming_tomorrow, actual = model.status, message = "status")
        assertRes(R.string.widget_time_starts, listOf("09:00"), model.time, "time")
        assertNull(model.detail)
        assertNull(model.timer)
        assertFalse(model.upcomingEmpty)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertEquals(DisplayText.Raw("Алгебра"), upcoming?.lessonTitle)
    }

    @Test
    fun `day after tomorrow falls back to state lesson and uses plain title when blank`() {
        val start = Instant.parse("2026-12-23T08:00:00Z")
        val untitled = physics.copy(title = "")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.DAY_OFF,
                nextLesson = untitled,
                nextDate = wednesday,
                nextSchoolStart = start,
            ),
            now = now,
            timerPreviewMinutes = 30,
        )

        assertRes(
            R.string.widget_upcoming_day_after_tomorrow,
            actual = model.status,
            message = "status",
        )
        assertRes(R.string.widget_time_starts, listOf("08:00"), model.time, "time")
        assertNull(model.detail)
        assertNull(model.timer)
        assertFalse(model.upcomingEmpty)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertRes(R.string.lesson_plain, listOf(1), upcoming?.lessonTitle, "lesson")
    }

    @Test
    fun `upcoming beyond day after tomorrow uses dd dot MM date across new year`() {
        val lateNow = Instant.parse("2026-12-31T20:00:00Z")
        val holiday = LocalDate.of(2027, 1, 9)
        val start = Instant.parse("2027-01-09T08:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.HOLIDAY, nextLesson = physics, nextDate = holiday),
            now = lateNow,
            timerPreviewMinutes = 30,
            upcomingLesson = UpcomingLesson(holiday, physics, start),
        )

        assertRes(
            R.string.widget_upcoming_date,
            listOf("09.01"),
            model.status,
            "status",
        )
        assertRes(R.string.widget_time_starts, listOf("08:00"), model.time, "time")
        assertNull(model.detail)
        assertNull(model.timer)
        assertFalse(model.upcomingEmpty)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertEquals(DisplayText.Raw("Физика"), upcoming?.lessonTitle)
    }

    @Test
    fun `day labels follow calendar dates in device zone instead of 24 or 48 hour windows`() {
        val moscow = ZoneId.of("Europe/Moscow")
        // 2026-12-20T22:30Z = понедельник 21.12 01:30 по Москве; в UTC ещё 20.12.
        val instant = Instant.parse("2026-12-20T22:30:00Z")

        assertRes(
            R.string.widget_upcoming_tomorrow,
            actual = widgetDayLabel(instant, LocalDate.of(2026, 12, 22), moscow),
            message = "tomorrow in Moscow",
        )
        assertRes(
            R.string.widget_upcoming_day_after_tomorrow,
            actual = widgetDayLabel(instant, LocalDate.of(2026, 12, 23), moscow),
            message = "day after tomorrow in Moscow",
        )
        assertRes(
            R.string.widget_upcoming_date,
            listOf("24.12"),
            widgetDayLabel(instant, LocalDate.of(2026, 12, 24), moscow),
            "date in Moscow",
        )
        // В UTC в этот момент ещё 20.12, поэтому 22.12 — послезавтра.
        assertRes(
            R.string.widget_upcoming_day_after_tomorrow,
            actual = widgetDayLabel(instant, LocalDate.of(2026, 12, 22), ZoneOffset.UTC),
            message = "UTC differs from Moscow",
        )

        // Переход через новый год: 30.12 → 31.12 «Завтра», 01.01 «Послезавтра», 02.01 дата.
        val newYearEve = Instant.parse("2026-12-30T12:00:00Z")
        assertRes(
            R.string.widget_upcoming_tomorrow,
            actual = widgetDayLabel(newYearEve, LocalDate.of(2026, 12, 31), ZoneOffset.UTC),
            message = "Dec 31",
        )
        assertRes(
            R.string.widget_upcoming_day_after_tomorrow,
            actual = widgetDayLabel(newYearEve, LocalDate.of(2027, 1, 1), ZoneOffset.UTC),
            message = "Jan 1",
        )
        assertRes(
            R.string.widget_upcoming_date,
            listOf("02.01"),
            widgetDayLabel(newYearEve, LocalDate.of(2027, 1, 2), ZoneOffset.UTC),
            "Jan 2",
        )
    }

    @Test
    fun `future day keeps start time and hides timer even when lesson is minutes away`() {
        val start = Instant.parse("2026-12-22T00:20:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = physics, nextDate = tuesday),
            now = Instant.parse("2026-12-21T23:50:00Z"),
            timerPreviewMinutes = 60,
            upcomingLesson = UpcomingLesson(tuesday, physics, start),
        )

        assertRes(R.string.widget_upcoming_tomorrow, actual = model.status, message = "status")
        assertRes(R.string.widget_time_starts, listOf("00:20"), model.time, "time")
        assertNull(model.timer)
        assertEquals(DisplayText.Raw("Физика"), model.upcoming?.lessonTitle)
    }

    @Test
    fun `after midnight the same lesson becomes today and opens the countdown window`() {
        val start = Instant.parse("2026-12-22T00:20:00Z")
        val afterMidnight = Instant.parse("2026-12-22T00:10:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.BEFORE_SCHOOL,
                date = tuesday,
                segmentStart = Instant.parse("2026-12-22T00:00:00Z"),
                segmentEnd = start,
                nextLesson = physics,
                nextDate = tuesday,
                lessons = listOf(physics, algebra),
            ),
            now = afterMidnight,
            timerPreviewMinutes = 10,
        )

        assertRes(R.string.phase_before_school, actual = model.status, message = "status")
        assertNull(model.time)
        val timer = model.timer
        assertNotNull(timer)
        assertEquals(start, timer?.target)
        assertRes(R.string.widget_upcoming_caption, actual = timer?.caption, message = "caption")
    }

    @Test
    fun `no future lesson hides timer time and shows empty upcoming message`() {
        for (phase in listOf(Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY)) {
            val model = buildTimetableWidgetPresentation(
                state = state(
                    phase,
                    nextLesson = null,
                    nextDate = null,
                    nextSchoolStart = null,
                ),
                now = now,
                timerPreviewMinutes = 30,
            )

            assertRes(
                R.string.widget_upcoming_none,
                actual = model.status,
                message = "$phase status",
            )
            assertNull("$phase time", model.time)
            assertNull("$phase detail", model.detail)
            assertNull("$phase timer", model.timer)
            assertNull("$phase upcoming", model.upcoming)
            assertTrue("$phase upcomingEmpty", model.upcomingEmpty)
        }
    }

    @Test
    fun `long lesson title is passed through untruncated for single line ellipsis in UI`() {
        val longTitle = "Дополнительные занятия по экспериментальной физике"
        val lesson = physics.copy(title = longTitle)
        val start = Instant.parse("2026-12-22T08:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = lesson, nextDate = tuesday),
            now = now,
            timerPreviewMinutes = 30,
            upcomingLesson = UpcomingLesson(tuesday, lesson, start),
        )
        assertEquals(DisplayText.Raw(longTitle), model.upcoming?.lessonTitle)

        val duringLesson = buildTimetableWidgetPresentation(
            state = state(Phase.LESSON, lesson = lesson),
            now = now,
            timerPreviewMinutes = 30,
        )
        assertRes(
            R.string.lesson_named,
            listOf(1, longTitle),
            duringLesson.status,
            "lesson status",
        )
    }

    @Test
    fun `next lesson without room omits room suffix and blank subject uses plain number`() {
        val firstBell = Instant.parse("2026-12-21T08:30:00Z")
        fun beforeSchool(next: Lesson) = buildTimetableWidgetPresentation(
            state = state(
                Phase.BEFORE_SCHOOL,
                segmentEnd = firstBell,
                nextLesson = next,
                lessons = listOf(next),
            ),
            now = Instant.parse("2026-12-21T07:00:00Z"),
            timerPreviewMinutes = 30,
        )

        val noRoom = algebra.copy(room = "")
        val noRoomModel = beforeSchool(noRoom)
        assertRes(R.string.widget_next_lesson, listOf("Алгебра"), noRoomModel.detail, "detail")
        assertRes(R.string.widget_time_starts, listOf("08:30"), noRoomModel.time, "time")
        assertNull(noRoomModel.timer)

        val untitledNext = algebra.copy(title = "")
        val untitledModel = beforeSchool(untitledNext)
        assertRes(
            R.string.widget_next_lesson_room,
            listOf(
                DisplayText.Res(R.string.lesson_plain, listOf(2)),
                DisplayText.Res(R.string.notif_lesson_details_room, listOf("202")),
            ),
            untitledModel.detail,
            "untitled detail",
        )
    }
}
