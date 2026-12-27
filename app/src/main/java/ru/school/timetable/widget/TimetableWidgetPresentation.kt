package ru.school.timetable.widget

import ru.school.timetable.R
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.UpcomingLesson
import ru.school.timetable.presentation.DisplayText
import ru.school.timetable.presentation.buildDayPresentation
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Готовая модель виджета: статус текущего сегмента, время его конца/начала
 * и строка следующего урока. Все тексты — [DisplayText], поэтому разрешение
 * строк происходит на стороне Android-контекста без Context в чистом ядре.
 *
 * В режиме [upcoming] (после уроков, в выходной или каникулы) [status] хранит
 * метку ближайшего учебного дня («Завтра:», «Послезавтра:», «09.01:»), а
 * [WidgetUpcoming] — первый урок и цель обратного отсчёта.
 */
data class TimetableWidgetPresentation(
    val status: DisplayText,
    val time: DisplayText?,
    val detail: DisplayText?,
    val upcoming: WidgetUpcoming? = null,
    /** Будущих уроков нет: показать только [status] без таймера. */
    val upcomingEmpty: Boolean = false,
)

/** Первый урок ближайшего учебного дня для крупного обратного отсчёта. */
data class WidgetUpcoming(
    val lessonTitle: DisplayText,
    val caption: DisplayText,
    val target: Instant,
)

/**
 * Чистый маппер `DayState + now` → [TimetableWidgetPresentation].
 *
 * Намеренно опирается на [buildDayPresentation]: правила фаз и заглушек
 * не расходятся между главным экраном, уведомлением и виджетом. Виджет лишь
 * выбирает компактные формулировки: «Урок 3 · Физика», «до 10:45» /
 * «начало в 08:30» и строку следующего урока с кабинетом.
 *
 * Когда сегодня уроков нет или они уже закончились, показывается первый урок
 * ближайшего будущего учебного дня. [upcomingLesson] — общий минимум по всем
 * параллельным расписаниям; если он не передан, используется ближайший урок из
 * самого [DayState].
 */
fun buildTimetableWidgetPresentation(
    state: DayState,
    now: Instant,
    timerPreviewMinutes: Int,
    upcomingLesson: UpcomingLesson? = null,
): TimetableWidgetPresentation {
    if (state.phase.isFinishedForToday()) {
        return buildUpcomingPresentation(state, now, upcomingLesson)
    }
    val presentation = buildDayPresentation(
        state = state,
        now = now,
        timerPreviewMinutes = timerPreviewMinutes,
    )
    val status = when (state.phase) {
        Phase.LESSON -> state.lesson?.let(::lessonStatus) ?: presentation.title
        else -> presentation.title
    }
    val time = when (state.phase) {
        Phase.LESSON, Phase.BREAK -> DisplayText.Res(
            R.string.widget_time_until,
            listOf(formatMinute(state.segmentEnd, state.zone)),
        )

        Phase.BEFORE_SCHOOL -> DisplayText.Res(
            R.string.widget_time_starts,
            listOf(formatMinute(state.segmentEnd, state.zone)),
        )

        Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> null
    }
    val detail = state.nextLesson?.let(::nextLessonText)
        ?: when (state.phase) {
            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> presentation.notificationText
            else -> null
        }
    return TimetableWidgetPresentation(
        status = status,
        time = time,
        detail = detail,
    )
}

private fun buildUpcomingPresentation(
    state: DayState,
    now: Instant,
    upcomingLesson: UpcomingLesson?,
): TimetableWidgetPresentation {
    val next = upcomingLesson ?: state.upcomingLesson()
    if (next == null) {
        return TimetableWidgetPresentation(
            status = DisplayText.Res(R.string.widget_upcoming_none),
            time = null,
            detail = null,
            upcomingEmpty = true,
        )
    }
    val today = now.atZone(state.zone).toLocalDate()
    val dayLabel = when (ChronoUnit.DAYS.between(today, next.date)) {
        1L -> DisplayText.Res(R.string.widget_upcoming_tomorrow)
        2L -> DisplayText.Res(R.string.widget_upcoming_day_after_tomorrow)
        else -> DisplayText.Res(
            R.string.widget_upcoming_date,
            listOf(formatDate(next.date)),
        )
    }
    val lessonTitle = if (next.lesson.title.isBlank()) {
        DisplayText.Res(R.string.lesson_plain, listOf(next.lesson.number))
    } else {
        DisplayText.Raw(next.lesson.title)
    }
    return TimetableWidgetPresentation(
        status = dayLabel,
        time = null,
        detail = null,
        upcoming = WidgetUpcoming(
            lessonTitle = lessonTitle,
            caption = DisplayText.Res(R.string.widget_upcoming_caption),
            target = next.start,
        ),
    )
}

private fun DayState.upcomingLesson(): UpcomingLesson? {
    val lesson = nextLesson ?: return null
    val date = nextLessonDate ?: return null
    val start = nextSchoolStart ?: return null
    return UpcomingLesson(date = date, lesson = lesson, start = start)
}

private fun Phase.isFinishedForToday(): Boolean =
    this == Phase.AFTER_SCHOOL || this == Phase.DAY_OFF || this == Phase.HOLIDAY

private fun lessonStatus(lesson: Lesson): DisplayText =
    if (lesson.title.isBlank()) {
        DisplayText.Res(R.string.lesson_plain, listOf(lesson.number))
    } else {
        DisplayText.Res(R.string.lesson_named, listOf(lesson.number, lesson.title))
    }

private fun nextLessonText(lesson: Lesson): DisplayText {
    val subject: Any = lesson.title.ifBlank {
        DisplayText.Res(R.string.lesson_plain, listOf(lesson.number))
    }
    if (lesson.room.isBlank()) {
        return DisplayText.Res(R.string.widget_next_lesson, listOf(subject))
    }
    val room = DisplayText.Res(R.string.notif_lesson_details_room, listOf(lesson.room))
    return DisplayText.Res(R.string.widget_next_lesson_room, listOf(subject, room))
}

private fun formatMinute(instant: Instant, zone: ZoneId): String {
    val time = instant.atZone(zone).toLocalTime()
    return String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
}

private fun formatDate(date: LocalDate): String =
    String.format(Locale.ROOT, "%02d.%02d", date.dayOfMonth, date.monthValue)
