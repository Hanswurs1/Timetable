package ru.school.timetable.presentation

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
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class DayPresentationTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val monday: LocalDate = LocalDate.of(2026, 12, 21)
    private val tuesday: LocalDate = monday.plusDays(1)
    private val now: Instant = Instant.parse("2026-12-21T08:00:00Z")
    private val plus30Minutes: Instant = now.plusSeconds(30 * 60L)
    private val plus60Minutes: Instant = now.plusSeconds(60 * 60L)

    private val currentLesson = Lesson(
        id = "l1",
        number = 1,
        title = "Algebra",
        room = "101",
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
        teacherName = "Ivanova",
    )
    private val nextLesson = Lesson(
        id = "l2",
        number = 2,
        title = "Geometry",
        room = "202",
        startMinute = 9 * 60,
        endMinute = 9 * 60 + 45,
        teacherName = "Petrov",
    )

    private fun state(
        phase: Phase,
        segmentStart: Instant = now.minusSeconds(45 * 60L),
        segmentEnd: Instant = plus60Minutes,
        nextPresent: Boolean = true,
        lesson: Lesson? = currentLesson,
        nextLessonValue: Lesson? = if (nextPresent) nextLesson else null,
        nextDate: LocalDate? = when (phase) {
            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY ->
                if (nextPresent) tuesday else null

            else -> if (nextPresent) monday else null
        },
        nextSchoolStart: Instant? = when (phase) {
            Phase.DAY_OFF, Phase.HOLIDAY -> if (nextPresent) plus60Minutes else null
            else -> if (nextPresent) plus60Minutes else null
        },
        offReason: OffReason? = when (phase) {
            Phase.DAY_OFF -> OffReason.WEEKEND
            Phase.HOLIDAY -> OffReason.HOLIDAY
            else -> null
        },
        holidayTitle: String? = if (phase == Phase.HOLIDAY) "Winter break" else null,
        kind: DayKind = when (phase) {
            Phase.DAY_OFF -> DayKind.DAY_OFF
            Phase.HOLIDAY -> DayKind.HOLIDAY
            else -> DayKind.SCHOOL_DAY
        },
        lessons: List<Lesson> = when (phase) {
            Phase.DAY_OFF, Phase.HOLIDAY -> emptyList()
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
        kind = kind,
        phase = phase,
        offReason = offReason,
        segmentStart = segmentStart,
        segmentEnd = segmentEnd,
        lessons = lessons,
        lesson = if (phase == Phase.LESSON) lesson else null,
        lessonIndex = lessonIndex,
        totalLessons = lessons.size,
        nextLesson = nextLessonValue,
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

    @Test
    fun `timer and placeholder rules hold for every phase threshold and next lesson presence`() {
        val thresholds = listOf(0, 30, 60, 180)
        val visibleAtOneHour = setOf(0, 60, 180)

        for (phase in Phase.values()) {
            for (threshold in thresholds) {
                for (nextPresent in listOf(false, true)) {
                    val state = state(phase = phase, nextPresent = nextPresent)
                    val presentation = buildDayPresentation(state, now, threshold)
                    val card = presentation.cardDisplay()
                    val notification = presentation.notificationDisplay()
                    val label = "phase=$phase threshold=$threshold next=$nextPresent"

                    val expectsTimer = when (phase) {
                        Phase.LESSON, Phase.BREAK -> true
                        Phase.BEFORE_SCHOOL -> threshold in visibleAtOneHour
                        Phase.DAY_OFF, Phase.HOLIDAY ->
                            nextPresent && threshold in visibleAtOneHour

                        Phase.AFTER_SCHOOL -> false
                    }
                    val expectedTarget = if (expectsTimer) plus60Minutes else null
                    assertEquals("timerTarget ($label)", expectedTarget, presentation.timerTarget)
                    assertEquals("card timer ($label)", expectedTarget, card.timerTarget)
                    assertEquals(
                        "notification chronometer ($label)",
                        expectedTarget,
                        notification.chronometerTarget,
                    )

                    val expectedPlaceholder = if (expectsTimer) {
                        null
                    } else {
                        when (phase) {
                            Phase.BEFORE_SCHOOL -> PlaceholderType.BEFORE_SCHOOL
                            Phase.AFTER_SCHOOL -> PlaceholderType.AFTER_SCHOOL
                            Phase.DAY_OFF, Phase.HOLIDAY -> PlaceholderType.REST
                            Phase.LESSON, Phase.BREAK -> PlaceholderType.NO_COUNTDOWN
                        }
                    }
                    assertEquals("placeholder ($label)", expectedPlaceholder, presentation.placeholder)
                    assertEquals("card placeholder ($label)", expectedPlaceholder, card.placeholder)
                    assertEquals(
                        "subtitle present iff timer ($label)",
                        expectsTimer,
                        presentation.subtitle != null,
                    )
                }
            }
        }
    }

    @Test
    fun `card and notification agree on countdown and placeholder decisions`() {
        for (phase in Phase.values()) {
            for (threshold in listOf(0, 30, 60, 180)) {
                for (nextPresent in listOf(false, true)) {
                    val state = state(phase = phase, nextPresent = nextPresent)
                    val presentation = buildDayPresentation(state, now, threshold)
                    val card = presentation.cardDisplay()
                    val notification = presentation.notificationDisplay()
                    val label = "phase=$phase threshold=$threshold next=$nextPresent"

                    assertEquals(
                        "card timer equals notification chronometer ($label)",
                        card.timerTarget,
                        notification.chronometerTarget,
                    )
                    assertEquals(
                        "card shows placeholder exactly when timer is hidden ($label)",
                        card.timerTarget == null,
                        card.placeholder != null,
                    )
                    assertEquals(
                        "notification disables chronometer when card has placeholder ($label)",
                        card.placeholder != null,
                        notification.chronometerTarget == null,
                    )
                    if (card.timerTarget == null) {
                        assertNotNull("placeholder type ($label)", card.placeholder)
                        assertNotNull("placeholder text ($label)", card.text)
                    } else {
                        assertNull("no placeholder while timer visible ($label)", card.placeholder)
                    }
                }
            }
        }
    }

    @Test
    fun `before school countdown respects preview window boundaries`() {
        val state = state(Phase.BEFORE_SCHOOL, segmentEnd = plus60Minutes)

        assertEquals(plus60Minutes, buildDayPresentation(state, now, 60).timerTarget)
        assertNotNull(buildDayPresentation(state, now, 180).timerTarget)
        assertNotNull(buildDayPresentation(state, now, 0).timerTarget)
        assertNull(buildDayPresentation(state, now, 59).timerTarget)
        assertNull(buildDayPresentation(state, now, 30).timerTarget)

        val oneSecondOutside = state.copy(segmentEnd = plus60Minutes.plusSeconds(1))
        assertNull(buildDayPresentation(oneSecondOutside, now, 60).timerTarget)
        assertNotNull(buildDayPresentation(oneSecondOutside, now, 0).timerTarget)

        val hidden = buildDayPresentation(state, now, 30)
        assertNull(hidden.timerTarget)
        assertEquals(PlaceholderType.BEFORE_SCHOOL, hidden.placeholder)
        assertRes(
            R.string.home_placeholder_before_school,
            listOf("09:00"),
            hidden.cardDisplay().text,
        )
        assertNull(hidden.notificationDisplay().chronometerTarget)
    }

    @Test
    fun `day off and holiday count down to next school only inside preview window`() {
        val twoDaysLater = now.plusSeconds(2 * 24 * 60 * 60L)
        val dayOff = state(Phase.DAY_OFF, nextPresent = true).copy(
            nextSchoolStart = twoDaysLater,
            segmentEnd = twoDaysLater,
        )

        assertNull(buildDayPresentation(dayOff, now, 180).timerTarget)
        val shown = buildDayPresentation(dayOff, now, 0)
        assertEquals(twoDaysLater, shown.timerTarget)
        assertEquals(CountdownKind.NEXT_SCHOOL, shown.countdownKind)
        assertNull(shown.placeholder)
        assertRes(R.string.countdown_next_school, actual = shown.subtitle)
        assertRes(R.string.phase_weekend, actual = shown.title)

        val hidden = buildDayPresentation(dayOff, now, 180)
        assertEquals(PlaceholderType.REST, hidden.placeholder)
        assertRes(R.string.home_placeholder_rest, actual = hidden.cardDisplay().text)
        assertNull(hidden.subtitle)

        val holiday = state(Phase.HOLIDAY, nextPresent = false)
        val noNext = buildDayPresentation(holiday, now, 0)
        assertNull(noNext.timerTarget)
        assertEquals(PlaceholderType.REST, noNext.placeholder)
        assertRes(R.string.phase_holiday_named, listOf("Winter break"), noNext.title)
    }

    @Test
    fun `after school stays placeholder without timer even when next school is known`() {
        val state = state(Phase.AFTER_SCHOOL, nextPresent = true)
        for (threshold in listOf(0, 30, 60, 180)) {
            val presentation = buildDayPresentation(state, now, threshold)
            assertNull("threshold=$threshold", presentation.timerTarget)
            assertNull("threshold=$threshold", presentation.subtitle)
            assertEquals(PlaceholderType.AFTER_SCHOOL, presentation.placeholder)

            val card = presentation.cardDisplay()
            assertRes(R.string.phase_after_school, actual = card.title)
            assertRes(R.string.home_placeholder_after_school, actual = card.text)

            val notification = presentation.notificationDisplay()
            assertRes(R.string.notif_title_after_school, actual = notification.title)
            assertNull(notification.chronometerTarget)
            assertRes(
                R.string.notif_text_next_day_named,
                listOf(DisplayText.WeekdayShort(DayOfWeek.TUESDAY), "09:00", "Geometry"),
                notification.text,
            )
            assertRes(
                R.string.notif_subtext_day,
                listOf(DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
                notification.subText,
            )
        }
    }

    @Test
    fun `lesson and break always count down to segment end with matching captions`() {
        for (phase in listOf(Phase.LESSON, Phase.BREAK)) {
            val state = state(phase)
            val presentation = buildDayPresentation(state, now, 1)
            assertEquals(plus60Minutes, presentation.timerTarget)
            assertEquals(
                if (phase == Phase.LESSON) CountdownKind.LESSON else CountdownKind.BREAK,
                presentation.countdownKind,
            )
            assertRes(
                if (phase == Phase.LESSON) {
                    R.string.countdown_lesson
                } else {
                    R.string.countdown_break
                },
                actual = presentation.subtitle,
            )
            assertRes(
                if (phase == Phase.LESSON) R.string.phase_lesson_named else R.string.phase_break,
                if (phase == Phase.LESSON) listOf(1, "Algebra") else listOf(105),
                presentation.title,
            )
        }

        val ended = state(Phase.LESSON).copy(segmentEnd = now)
        val presentation = buildDayPresentation(ended, now, 0)
        assertNull(presentation.timerTarget)
        assertEquals(PlaceholderType.NO_COUNTDOWN, presentation.placeholder)
        assertRes(R.string.home_no_countdown, actual = presentation.cardDisplay().text)
    }

    @Test
    fun `phase titles preserve lesson and off reason text mappings`() {
        val before = buildDayPresentation(state(Phase.BEFORE_SCHOOL), now, 0)
        assertRes(R.string.phase_before_school, actual = before.title)
        assertRes(R.string.countdown_before_school, actual = before.subtitle)

        val lessonPlain = buildDayPresentation(
            state(Phase.LESSON, lesson = currentLesson.copy(title = "")),
            now,
            0,
        )
        assertRes(R.string.phase_lesson_number, listOf(1), lessonPlain.title)

        val dayOff = state(Phase.DAY_OFF)
        assertRes(R.string.phase_weekend, actual = buildDayPresentation(dayOff, now, 0).title)
        assertRes(
            R.string.phase_exception,
            actual = buildDayPresentation(
                dayOff.copy(offReason = OffReason.DATE_EXCEPTION),
                now,
                0,
            ).title,
        )
        assertRes(
            R.string.phase_no_lessons,
            actual = buildDayPresentation(
                dayOff.copy(offReason = OffReason.EMPTY_SCHEDULE),
                now,
                0,
            ).title,
        )
        assertRes(
            R.string.phase_holiday_named,
            listOf("Winter break"),
            buildDayPresentation(
                dayOff.copy(offReason = OffReason.HOLIDAY, holidayTitle = "Winter break"),
                now,
                0,
            ).title,
        )
        assertRes(
            R.string.phase_holiday,
            actual = buildDayPresentation(
                dayOff.copy(offReason = OffReason.HOLIDAY, holidayTitle = null),
                now,
                0,
            ).title,
        )
        assertRes(
            R.string.phase_holiday,
            actual = buildDayPresentation(
                state(Phase.HOLIDAY, holidayTitle = null, nextPresent = false),
                now,
                0,
            ).title,
        )
    }

    @Test
    fun `notification before school title covers smart soon and plain fallbacks`() {
        val smartState = state(Phase.BEFORE_SCHOOL, segmentEnd = plus30Minutes)
        assertRes(
            R.string.notif_title_smart,
            listOf(30, "Geometry", "202"),
            buildDayPresentation(smartState, now, 0).notificationDisplay().title,
        )
        assertRes(
            R.string.notif_text_before_named,
            listOf("08:30", "Geometry"),
            buildDayPresentation(smartState, now, 0).notificationDisplay().text,
        )
        assertRes(
            R.string.notif_subtext_position,
            listOf(1, 2, DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
            buildDayPresentation(smartState, now, 0).notificationDisplay().subText,
        )

        val noRoomLesson = nextLesson.copy(room = "")
        val noRoom = state(
            Phase.BEFORE_SCHOOL,
            segmentEnd = plus30Minutes,
            nextLessonValue = noRoomLesson,
        )
        assertRes(
            R.string.notif_title_smart_no_room,
            listOf(30, "Geometry"),
            buildDayPresentation(noRoom, now, 0).notificationDisplay().title,
        )

        val plainSubject = nextLesson.copy(title = "", room = "")
        val plain = state(
            Phase.BEFORE_SCHOOL,
            segmentEnd = plus30Minutes,
            nextLessonValue = plainSubject,
        )
        assertRes(
            R.string.notif_title_smart_no_room,
            listOf(30, DisplayText.Res(R.string.notif_subject_plain, listOf(2))),
            buildDayPresentation(plain, now, 0).notificationDisplay().title,
        )

        val soonState = state(Phase.BEFORE_SCHOOL, segmentEnd = now.plusSeconds(61 * 60L))
        assertRes(
            R.string.notif_title_soon,
            listOf(2, "Geometry"),
            buildDayPresentation(soonState, now, 0).notificationDisplay().title,
        )

        val soonPlain = state(
            Phase.BEFORE_SCHOOL,
            segmentEnd = now.plusSeconds(61 * 60L),
            nextLessonValue = plainSubject,
        )
        assertRes(
            R.string.notif_title_soon_plain,
            listOf(2),
            buildDayPresentation(soonPlain, now, 0).notificationDisplay().title,
        )

        val noNext = state(Phase.BEFORE_SCHOOL, nextPresent = false)
        val noNextPresentation = buildDayPresentation(noNext, now, 0)
        assertRes(R.string.notif_title_school, actual = noNextPresentation.notificationDisplay().title)
        assertRes(
            R.string.notif_text_before_plain,
            listOf("09:00"),
            noNextPresentation.notificationDisplay().text,
        )
    }

    @Test
    fun `notification lesson break and day off text mappings are preserved`() {
        val lessonState = state(Phase.LESSON, segmentEnd = Instant.parse("2026-12-21T08:45:00Z"))
        val lesson = buildDayPresentation(lessonState, now, 0).notificationDisplay()
        assertRes(R.string.notif_title_lesson_named, listOf(1, "Algebra"), lesson.title)
        assertRes(R.string.notif_text_lesson_to_break, listOf("08:45", 15), lesson.text)
        assertRes(
            R.string.notif_subtext_position,
            listOf(1, 2, DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
            lesson.subText,
        )

        val breakState = state(Phase.BREAK).copy(
            segmentStart = now.minusSeconds(10 * 60L),
            segmentEnd = now.plusSeconds(35 * 60L),
        )
        val breakDisplay = buildDayPresentation(breakState, now, 0).notificationDisplay()
        assertRes(R.string.notif_title_break, listOf(45), breakDisplay.title)
        assertRes(
            R.string.notif_text_break_next_named,
            listOf("08:35", 2, "Geometry"),
            breakDisplay.text,
        )
        assertRes(
            R.string.notif_subtext_after_lesson,
            listOf(1, 2, DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
            breakDisplay.subText,
        )

        val dayOff = buildDayPresentation(state(Phase.DAY_OFF), now, 0).notificationDisplay()
        assertRes(R.string.notif_title_day_off, actual = dayOff.title)
        assertRes(
            R.string.notif_text_next_day_named,
            listOf(DisplayText.WeekdayShort(DayOfWeek.TUESDAY), "09:00", "Geometry"),
            dayOff.text,
        )
        assertRes(
            R.string.notif_subtext_day_off,
            listOf(DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
            dayOff.subText,
        )

        val holiday = buildDayPresentation(state(Phase.HOLIDAY), now, 0).notificationDisplay()
        assertRes(R.string.notif_title_holiday, listOf("Winter break"), holiday.title)
        assertRes(
            R.string.notif_subtext_holiday,
            listOf(DisplayText.WeekdayShort(DayOfWeek.MONDAY)),
            holiday.subText,
        )

        val noNext = buildDayPresentation(state(Phase.AFTER_SCHOOL, nextPresent = false), now, 0)
            .notificationDisplay()
        assertRes(R.string.notif_text_no_next_school, actual = noNext.text)
    }
}
