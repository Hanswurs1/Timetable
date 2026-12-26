package ru.school.timetable.widget

import ru.school.timetable.R
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.presentation.DisplayText
import ru.school.timetable.presentation.buildDayPresentation
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Готовая модель виджета: статус текущего сегмента, время его конца/начала
 * и строка следующего урока. Все тексты — [DisplayText], поэтому разрешение
 * строк происходит на стороне Android-контекста без Context в чистом ядре.
 */
data class TimetableWidgetPresentation(
    val status: DisplayText,
    val time: DisplayText?,
    val detail: DisplayText?,
)

/**
 * Чистый маппер `DayState + now` → [TimetableWidgetPresentation].
 *
 * Намеренно опирается на [buildDayPresentation]: правила фаз и заглушек
 * не расходятся между главным экраном, уведомлением и виджетом. Виджет лишь
 * выбирает компактные формулировки: «Урок 3 · Физика», «до 10:45» /
 * «начало в 08:30» и строку следующего урока с кабинетом.
 */
fun buildTimetableWidgetPresentation(
    state: DayState,
    now: Instant,
    timerPreviewMinutes: Int,
): TimetableWidgetPresentation {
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
