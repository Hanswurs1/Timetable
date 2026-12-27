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
        segmentStart: Instant = lessonEnd.minusSeconds(45 * 60L),
        segmentEnd: Instant = lessonEnd,
        lesson: Lesson? = if (phase == Phase.LESSON) physics else null,
        nextLesson: Lesson? = algebra,
        nextDate: LocalDate? = when (phase) {
            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> tuesday
            else -> monday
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
        date = monday,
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
    fun `lesson shows numbered subject time until the bell and next lesson with room`() {
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.LESSON),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.lesson_named, listOf(1, "Физика"), model.status, "status")
        assertRes(R.string.widget_time_until, listOf("08:45"), model.time, "time")
        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Алгебра", DisplayText.Res(R.string.notif_lesson_details_room, listOf("202"))),
            model.detail,
            "detail",
        )
        assertNull(model.upcoming)
        assertFalse(model.upcomingEmpty)
    }

    @Test
    fun `lesson without title uses plain lesson number`() {
        val untitled = physics.copy(title = "")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.LESSON, lesson = untitled),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.lesson_plain, listOf(1), model.status, "status")
    }

    @Test
    fun `last lesson still shows next school day lesson with room`() {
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

        assertRes(R.string.widget_time_until, listOf("08:45"), model.time, "time")
        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Алгебра", DisplayText.Res(R.string.notif_lesson_details_room, listOf("202"))),
            model.detail,
            "detail",
        )
        assertNull(model.upcoming)
    }

    @Test
    fun `break shows duration and time until next lesson`() {
        val breakEnd = Instant.parse("2026-12-21T09:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.BREAK,
                segmentStart = lessonEnd,
                segmentEnd = breakEnd,
                lessons = listOf(physics, algebra),
            ),
            now = Instant.parse("2026-12-21T08:50:00Z"),
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.phase_break, listOf(15), model.status, "status")
        assertRes(R.string.widget_time_until, listOf("09:00"), model.time, "time")
        assertEquals(nextLessonWithRoom(), model.detail)
        assertNull(model.upcoming)
    }

    @Test
    fun `before school shows start time and first lesson`() {
        val firstBell = Instant.parse("2026-12-21T08:30:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(
                Phase.BEFORE_SCHOOL,
                segmentEnd = firstBell,
                nextLesson = physics,
                lessons = listOf(physics, algebra),
            ),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.phase_before_school, actual = model.status, message = "status")
        assertRes(R.string.widget_time_starts, listOf("08:30"), model.time, "time")
        assertRes(
            R.string.widget_next_lesson_room,
            listOf("Физика", DisplayText.Res(R.string.notif_lesson_details_room, listOf("101"))),
            model.detail,
            "detail",
        )
        assertNull(model.upcoming)
    }

    @Test
    fun `after school shows tomorrow label first lesson and countdown target`() {
        val start = Instant.parse("2026-12-22T09:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = algebra, nextDate = tuesday),
            now = now,
            timerPreviewMinutes = 60,
            upcomingLesson = UpcomingLesson(tuesday, algebra, start),
        )

        assertRes(R.string.widget_upcoming_tomorrow, actual = model.status, message = "status")
        assertNull(model.time)
        assertNull(model.detail)
        assertFalse(model.upcomingEmpty)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertEquals(DisplayText.Raw("Алгебра"), upcoming?.lessonTitle)
        assertRes(R.string.widget_upcoming_caption, actual = upcoming?.caption, message = "caption")
        assertEquals(start, upcoming?.target)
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
            timerPreviewMinutes = 60,
        )

        assertRes(
            R.string.widget_upcoming_day_after_tomorrow,
            actual = model.status,
            message = "status",
        )
        assertNull(model.time)
        assertNull(model.detail)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertRes(R.string.lesson_plain, listOf(1), upcoming?.lessonTitle, "lesson")
        assertEquals(start, upcoming?.target)
    }

    @Test
    fun `upcoming beyond day after tomorrow uses dd dot MM date without year`() {
        val lateNow = Instant.parse("2026-12-31T20:00:00Z")
        val holiday = LocalDate.of(2027, 1, 9)
        val start = Instant.parse("2027-01-09T08:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.HOLIDAY, nextLesson = physics, nextDate = holiday),
            now = lateNow,
            timerPreviewMinutes = 60,
            upcomingLesson = UpcomingLesson(holiday, physics, start),
        )

        assertRes(
            R.string.widget_upcoming_date,
            listOf("09.01"),
            model.status,
            "status",
        )
        assertNull(model.time)
        assertNull(model.detail)
        val upcoming = model.upcoming
        assertNotNull(upcoming)
        assertEquals(DisplayText.Raw("Физика"), upcoming?.lessonTitle)
        assertEquals(start, upcoming?.target)
    }

    @Test
    fun `no future lesson hides timer and shows empty upcoming message`() {
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.HOLIDAY, nextLesson = null, nextDate = null),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.widget_upcoming_none, actual = model.status, message = "status")
        assertNull(model.time)
        assertNull(model.detail)
        assertNull(model.upcoming)
        assertTrue(model.upcomingEmpty)
    }

    @Test
    fun `long lesson title is passed through untruncated for single line ellipsis in UI`() {
        val longTitle = "Дополнительные занятия по экспериментальной физике"
        val lesson = physics.copy(title = longTitle)
        val start = Instant.parse("2026-12-22T08:00:00Z")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = lesson, nextDate = tuesday),
            now = now,
            timerPreviewMinutes = 60,
            upcomingLesson = UpcomingLesson(tuesday, lesson, start),
        )

        assertEquals(DisplayText.Raw(longTitle), model.upcoming?.lessonTitle)
    }

    @Test
    fun `next lesson without room omits room suffix and blank subject uses plain number`() {
        val noRoom = algebra.copy(room = "")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.BEFORE_SCHOOL, nextLesson = noRoom),
            now = now,
            timerPreviewMinutes = 60,
        )
        assertRes(R.string.widget_next_lesson, listOf("Алгебра"), model.detail, "detail")

        val untitledNext = algebra.copy(title = "")
        val untitledModel = buildTimetableWidgetPresentation(
            state = state(Phase.BEFORE_SCHOOL, nextLesson = untitledNext),
            now = now,
            timerPreviewMinutes = 60,
        )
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
