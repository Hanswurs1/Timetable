package ru.school.timetable.widget

import org.junit.Assert.assertEquals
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
import ru.school.timetable.presentation.DisplayText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class TimetableWidgetPresentationTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val monday: LocalDate = LocalDate.of(2026, 12, 21)
    private val tuesday: LocalDate = monday.plusDays(1)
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
    }

    @Test
    fun `after school hides time and shows next school day lesson`() {
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = algebra, nextDate = tuesday),
            now = now,
            timerPreviewMinutes = 60,
        )

        assertRes(R.string.phase_after_school, actual = model.status, message = "status")
        assertNull(model.time)
        assertEquals(nextLessonWithRoom(), model.detail)
    }

    @Test
    fun `day off and holiday hide time and fall back when no future lesson exists`() {
        val weekend = buildTimetableWidgetPresentation(
            state = state(Phase.DAY_OFF, nextLesson = null, nextDate = null),
            now = now,
            timerPreviewMinutes = 60,
        )
        assertRes(R.string.phase_weekend, actual = weekend.status, message = "weekend status")
        assertNull(weekend.time)
        assertRes(R.string.notif_text_no_next_school, actual = weekend.detail, message = "weekend detail")

        val holiday = buildTimetableWidgetPresentation(
            state = state(Phase.HOLIDAY, nextLesson = null, nextDate = null),
            now = now,
            timerPreviewMinutes = 60,
        )
        assertRes(
            R.string.phase_holiday_named,
            listOf("Зимние каникулы"),
            holiday.status,
            "holiday status",
        )
        assertNull(holiday.time)
        assertNotNull(holiday.detail)
        assertRes(R.string.notif_text_no_next_school, actual = holiday.detail, message = "holiday detail")
    }

    @Test
    fun `next lesson without room omits room suffix and blank subject uses plain number`() {
        val noRoom = algebra.copy(room = "")
        val model = buildTimetableWidgetPresentation(
            state = state(Phase.AFTER_SCHOOL, nextLesson = noRoom),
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
