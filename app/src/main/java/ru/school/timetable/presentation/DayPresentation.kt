package ru.school.timetable.presentation

import ru.school.timetable.R
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.OffReason
import ru.school.timetable.domain.model.Phase
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil

/**
 * Локализуемый текст, собранный чистым маппером презентации.
 *
 * Маппер не знает о Context/Compose: он только выбирает строковый ресурс и
 * аргументы. Карточка и уведомление разрешают его каждый своим способом
 * (stringResource в Compose и localized().getString в NotificationFactory).
 */
sealed interface DisplayText {
    data class Raw(val value: String) : DisplayText

    data class Res(val id: Int, val args: List<Any> = emptyList()) : DisplayText

    /** Сокращённый день недели из локализованного массива weekdays_short. */
    data class WeekdayShort(val day: DayOfWeek) : DisplayText
}

/** Тип заглушки крупной карточки, когда обратного отсчёта нет. */
enum class PlaceholderType {
    BEFORE_SCHOOL,
    AFTER_SCHOOL,
    REST,
    NO_COUNTDOWN,
}

/** Семантика подписи под таймером. */
enum class CountdownKind {
    BEFORE_SCHOOL,
    LESSON,
    BREAK,
    NEXT_SCHOOL,
}

data class CardDisplay(
    val title: DisplayText,
    val subtitle: DisplayText?,
    val text: DisplayText,
    val timerTarget: Instant?,
    val placeholder: PlaceholderType?,
)

data class NotificationDisplay(
    val title: DisplayText,
    val text: DisplayText,
    val subText: DisplayText,
    val chronometerTarget: Instant?,
)

/**
 * Модель отображения текущего сегмента дня. Одна и та же для HeroCard,
 * ParallelProfileCard и LiveNotificationFactory, поэтому правила таймера и
 * заглушек не расходятся между экраном и уведомлением.
 */
data class DayPresentation(
    val title: DisplayText,
    val subtitle: DisplayText?,
    val countdownKind: CountdownKind?,
    val text: DisplayText,
    val timerTarget: Instant?,
    val placeholder: PlaceholderType?,
    val notificationTitle: DisplayText,
    val notificationText: DisplayText,
    val notificationSubtitle: DisplayText,
) {
    fun cardDisplay(): CardDisplay = CardDisplay(
        title = title,
        subtitle = subtitle,
        text = text,
        timerTarget = timerTarget,
        placeholder = placeholder,
    )

    fun notificationDisplay(): NotificationDisplay = NotificationDisplay(
        title = notificationTitle,
        text = notificationText,
        subText = notificationSubtitle,
        chronometerTarget = timerTarget,
    )
}

/**
 * Чистый маппер `DayState + now + timerPreviewMinutes` → [DayPresentation].
 *
 * Правила таймера:
 * - LESSON/BREAK — активный сегмент, отсчёт до конца урока/перемены всегда;
 * - BEFORE_SCHOOL — отсчёт до первого звонка только в окне timerPreview;
 * - DAY_OFF/HOLIDAY — отсчёт до следующего учебного дня только в окне
 *   timerPreview; без следующего учебного дня — заглушка;
 * - AFTER_SCHOOL — всегда заглушка без таймера.
 *
 * timerPreviewMinutes <= 0 означает «показывать всегда».
 */
fun buildDayPresentation(
    state: DayState,
    now: Instant,
    timerPreviewMinutes: Int,
): DayPresentation {
    val timerTarget = when (state.phase) {
        Phase.LESSON, Phase.BREAK -> state.segmentEnd.takeIf { it.isAfter(now) }

        Phase.BEFORE_SCHOOL -> state.segmentEnd.takeIf {
            isTimerVisible(now, it, timerPreviewMinutes)
        }

        Phase.DAY_OFF, Phase.HOLIDAY -> state.nextSchoolStart?.takeIf {
            isTimerVisible(now, it, timerPreviewMinutes)
        }

        Phase.AFTER_SCHOOL -> null
    }
    val countdownKind = when (state.phase) {
        Phase.BEFORE_SCHOOL -> CountdownKind.BEFORE_SCHOOL
        Phase.LESSON -> CountdownKind.LESSON
        Phase.BREAK -> CountdownKind.BREAK
        Phase.DAY_OFF, Phase.HOLIDAY -> CountdownKind.NEXT_SCHOOL
        Phase.AFTER_SCHOOL -> null
    }
    val subtitle = if (timerTarget != null) {
        countdownKind?.let(::countdownText)
    } else {
        null
    }
    val placeholder = if (timerTarget != null) {
        null
    } else {
        when (state.phase) {
            Phase.BEFORE_SCHOOL -> PlaceholderType.BEFORE_SCHOOL
            Phase.AFTER_SCHOOL -> PlaceholderType.AFTER_SCHOOL
            Phase.DAY_OFF, Phase.HOLIDAY -> PlaceholderType.REST
            Phase.LESSON, Phase.BREAK -> PlaceholderType.NO_COUNTDOWN
        }
    }

    return DayPresentation(
        title = phaseTitle(state),
        subtitle = subtitle,
        countdownKind = countdownKind,
        text = placeholderText(state, placeholder),
        timerTarget = timerTarget,
        placeholder = placeholder,
        notificationTitle = notificationTitle(state, now),
        notificationText = notificationText(state),
        notificationSubtitle = notificationSubtitle(state),
    )
}

private fun isTimerVisible(now: Instant, target: Instant, previewMinutes: Int): Boolean {
    if (!target.isAfter(now)) return false
    return previewMinutes <= 0 || !now.isBefore(target.minusSeconds(previewMinutes * 60L))
}

private fun phaseTitle(state: DayState): DisplayText = when (state.phase) {
    Phase.BEFORE_SCHOOL -> DisplayText.Res(R.string.phase_before_school)
    Phase.LESSON -> {
        val lesson = state.lesson
        if (lesson?.title.isNullOrBlank()) {
            DisplayText.Res(R.string.phase_lesson_number, listOf(lesson?.number ?: 0))
        } else {
            DisplayText.Res(
                R.string.phase_lesson_named,
                listOf(lesson?.number ?: 0, lesson?.title.orEmpty()),
            )
        }
    }

    Phase.BREAK -> DisplayText.Res(R.string.phase_break, listOf(breakMinutes(state)))
    Phase.AFTER_SCHOOL -> DisplayText.Res(R.string.phase_after_school)
    Phase.DAY_OFF -> when (state.offReason) {
        OffReason.HOLIDAY -> state.holidayTitle?.let {
            DisplayText.Res(R.string.phase_holiday_named, listOf(it))
        } ?: DisplayText.Res(R.string.phase_holiday)

        OffReason.WEEKEND -> DisplayText.Res(R.string.phase_weekend)
        OffReason.DATE_EXCEPTION -> DisplayText.Res(R.string.phase_exception)
        OffReason.EMPTY_SCHEDULE, null -> DisplayText.Res(R.string.phase_no_lessons)
    }

    Phase.HOLIDAY -> state.holidayTitle?.let {
        DisplayText.Res(R.string.phase_holiday_named, listOf(it))
    } ?: DisplayText.Res(R.string.phase_holiday)
}

private fun countdownText(kind: CountdownKind): DisplayText = when (kind) {
    CountdownKind.BEFORE_SCHOOL -> DisplayText.Res(R.string.countdown_before_school)
    CountdownKind.LESSON -> DisplayText.Res(R.string.countdown_lesson)
    CountdownKind.BREAK -> DisplayText.Res(R.string.countdown_break)
    CountdownKind.NEXT_SCHOOL -> DisplayText.Res(R.string.countdown_next_school)
}

private fun placeholderText(state: DayState, placeholder: PlaceholderType?): DisplayText =
    when (placeholder) {
        PlaceholderType.BEFORE_SCHOOL -> DisplayText.Res(
            R.string.home_placeholder_before_school,
            listOf(formatMinute(state.segmentEnd, state.zone)),
        )

        PlaceholderType.AFTER_SCHOOL -> DisplayText.Res(R.string.home_placeholder_after_school)
        PlaceholderType.REST -> DisplayText.Res(R.string.home_placeholder_rest)
        PlaceholderType.NO_COUNTDOWN, null -> DisplayText.Res(R.string.home_no_countdown)
    }

private fun notificationTitle(state: DayState, now: Instant): DisplayText = when (state.phase) {
    Phase.LESSON -> state.lesson?.let { lesson ->
        if (lesson.title.isBlank()) {
            DisplayText.Res(R.string.notif_title_lesson_plain, listOf(lesson.number))
        } else {
            DisplayText.Res(R.string.notif_title_lesson_named, listOf(lesson.number, lesson.title))
        }
    } ?: DisplayText.Res(R.string.notif_title_lesson)

    Phase.BEFORE_SCHOOL -> {
        val lesson = state.nextLesson
        if (lesson != null) {
            val minutes = ceil(
                Duration.between(now, state.segmentEnd).seconds.coerceAtLeast(0) / 60.0,
            ).toInt()
            if (minutes in 1..60) {
                val subject: Any = lesson.title.ifBlank {
                    DisplayText.Res(R.string.notif_subject_plain, listOf(lesson.number))
                }
                if (lesson.room.isNotBlank()) {
                    DisplayText.Res(
                        R.string.notif_title_smart,
                        listOf(minutes, subject, lesson.room),
                    )
                } else {
                    DisplayText.Res(
                        R.string.notif_title_smart_no_room,
                        listOf(minutes, subject),
                    )
                }
            } else if (lesson.title.isBlank()) {
                DisplayText.Res(R.string.notif_title_soon_plain, listOf(lesson.number))
            } else {
                DisplayText.Res(
                    R.string.notif_title_soon,
                    listOf(lesson.number, lesson.title),
                )
            }
        } else {
            DisplayText.Res(R.string.notif_title_school)
        }
    }

    Phase.BREAK -> DisplayText.Res(R.string.notif_title_break, listOf(breakMinutes(state)))
    Phase.AFTER_SCHOOL -> DisplayText.Res(R.string.notif_title_after_school)
    Phase.DAY_OFF -> DisplayText.Res(R.string.notif_title_day_off)
    Phase.HOLIDAY -> state.holidayTitle?.takeIf(String::isNotBlank)?.let {
        DisplayText.Res(R.string.notif_title_holiday, listOf(it))
    } ?: DisplayText.Res(R.string.notif_title_day_off)
}

private fun notificationText(state: DayState): DisplayText = when (state.phase) {
    Phase.LESSON -> {
        val lesson = state.lesson
        val next = state.nextLesson?.takeIf { state.nextLessonDate == state.date }
        val end = formatMinute(state.segmentEnd, state.zone)
        when {
            lesson == null -> DisplayText.Res(R.string.notif_text_last_lesson, listOf(end))
            next == null -> DisplayText.Res(R.string.notif_text_last_lesson, listOf(end))
            next.startMinute > lesson.endMinute -> DisplayText.Res(
                R.string.notif_text_lesson_to_break,
                listOf(end, next.startMinute - lesson.endMinute),
            )

            next.title.isBlank() -> DisplayText.Res(
                R.string.notif_text_lesson_next,
                listOf(end, next.number),
            )

            else -> DisplayText.Res(
                R.string.notif_text_lesson_next_named,
                listOf(end, next.number, next.title),
            )
        }
    }

    Phase.BEFORE_SCHOOL -> {
        val next = state.nextLesson
        val end = formatMinute(state.segmentEnd, state.zone)
        if (next == null || next.title.isBlank()) {
            DisplayText.Res(R.string.notif_text_before_plain, listOf(end))
        } else {
            DisplayText.Res(R.string.notif_text_before_named, listOf(end, next.title))
        }
    }

    Phase.BREAK -> {
        val next = state.nextLesson
        val end = formatMinute(state.segmentEnd, state.zone)
        when {
            next == null -> DisplayText.Res(R.string.notif_text_break_end, listOf(end))
            next.title.isBlank() -> DisplayText.Res(
                R.string.notif_text_break_next,
                listOf(end, next.number),
            )

            else -> DisplayText.Res(
                R.string.notif_text_break_next_named,
                listOf(end, next.number, next.title),
            )
        }
    }

    Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> nextSchoolText(state)
}

private fun nextSchoolText(state: DayState): DisplayText {
    val nextDate = state.nextLessonDate
    val nextLesson = state.nextLesson
    if (nextDate == null || nextLesson == null || state.nextSchoolStart == null) {
        return DisplayText.Res(R.string.notif_text_no_next_school)
    }
    val day = DisplayText.WeekdayShort(nextDate.dayOfWeek)
    val time = formatMinute(state.nextSchoolStart, state.zone)
    return if (nextLesson.title.isBlank()) {
        DisplayText.Res(R.string.notif_text_next_day, listOf(day, time))
    } else {
        DisplayText.Res(
            R.string.notif_text_next_day_named,
            listOf(day, time, nextLesson.title),
        )
    }
}

private fun notificationSubtitle(state: DayState): DisplayText {
    val day = DisplayText.WeekdayShort(state.date.dayOfWeek)
    return when (state.phase) {
        Phase.LESSON -> {
            val position = (state.lessonIndex ?: 0) + 1
            DisplayText.Res(
                R.string.notif_subtext_position,
                listOf(position, state.totalLessons, day),
            )
        }

        Phase.BEFORE_SCHOOL -> DisplayText.Res(
            R.string.notif_subtext_position,
            listOf(1, state.totalLessons, day),
        )

        Phase.BREAK -> DisplayText.Res(
            R.string.notif_subtext_after_lesson,
            listOf((state.lessonIndex ?: 0).coerceAtLeast(1), state.totalLessons, day),
        )

        Phase.AFTER_SCHOOL -> DisplayText.Res(R.string.notif_subtext_day, listOf(day))
        Phase.DAY_OFF -> DisplayText.Res(R.string.notif_subtext_day_off, listOf(day))
        Phase.HOLIDAY -> DisplayText.Res(R.string.notif_subtext_holiday, listOf(day))
    }
}

private fun breakMinutes(state: DayState): Int =
    Duration.between(state.segmentStart, state.segmentEnd).toMinutes().toInt().coerceAtLeast(1)

private fun formatMinute(instant: Instant, zone: ZoneId): String {
    val time = instant.atZone(zone).toLocalTime()
    return String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
}
