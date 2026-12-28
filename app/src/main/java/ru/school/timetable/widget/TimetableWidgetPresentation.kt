package ru.school.timetable.widget

import ru.school.timetable.R
import ru.school.timetable.data.prefs.normalizeTimerPreviewMinutes
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.UpcomingLesson
import ru.school.timetable.presentation.DisplayText
import ru.school.timetable.presentation.buildDayPresentation
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Готовая модель виджета: статус текущего сегмента, время мелким текстом,
 * строка следующего урока и данные крупного таймера. Все тексты — [DisplayText],
 * поэтому разрешение строк происходит на стороне Android-контекста без Context
 * в чистом ядре.
 *
 * Режимы:
 * - урок/перемена — [status] как раньше, [detail] «Далее: …», [timer] всегда
 *   идёт до конца урока или до начала следующего;
 * - до первого урока сегодня — [timer] только в окне
 *   `timerPreviewMinutes`, иначе [time] «начало в ЧЧ:ММ»;
 * - после уроков, в выходной или каникулы — [status] хранит метку ближайшего
 *   учебного дня («Завтра:», «Послезавтра:», «09.01:»), [upcoming] — название
 *   первого урока, [time] — «начало в ЧЧ:ММ», таймера нет;
 * - будущих уроков нет — только [status] без таймера и времени.
 */
data class TimetableWidgetPresentation(
    val status: DisplayText,
    /** Мелкий текст времени, когда крупный таймер скрыт: «начало в ЧЧ:ММ». */
    val time: DisplayText?,
    val detail: DisplayText?,
    /** Крупный живой таймер: подпись и абсолютная цель отсчёта. */
    val timer: WidgetTimer? = null,
    /** Название первого урока ближайшего будущего учебного дня. */
    val upcoming: WidgetUpcoming? = null,
    /** Будущих уроков нет: показать только [status] без таймера. */
    val upcomingEmpty: Boolean = false,
)

/** Крупный таймер виджета: куда считает и какой подписью сопровождается. */
data class WidgetTimer(
    val caption: DisplayText,
    val target: Instant,
)

/** Первый урок ближайшего будущего учебного дня (без таймера до полуночи). */
data class WidgetUpcoming(
    val lessonTitle: DisplayText,
)

/**
 * Чистый маппер `DayState + now` → [TimetableWidgetPresentation].
 *
 * Намеренно опирается на [buildDayPresentation]: правила фаз и заглушек
 * не расходятся между главным экраном, уведомлением и виджетом. Виджет лишь
 * выбирает компактные формулировки: «Урок 3 · Физика», `Далее: …` и таймер.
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
        timerPreviewMinutes = normalizeTimerPreviewMinutes(timerPreviewMinutes),
    )
    val status = when (state.phase) {
        Phase.LESSON -> state.lesson?.let(::lessonStatus) ?: presentation.title
        else -> presentation.title
    }
    val detail = state.nextLesson?.let(::nextLessonText)
    val timer = widgetTimer(
        phase = state.phase,
        now = now,
        segmentEnd = state.segmentEnd,
        thresholdMinutes = timerPreviewMinutes,
    )
    val time = if (state.phase == Phase.BEFORE_SCHOOL && timer == null) {
        DisplayText.Res(
            R.string.widget_time_starts,
            listOf(formatMinute(state.segmentEnd, state.zone)),
        )
    } else {
        null
    }
    return TimetableWidgetPresentation(
        status = status,
        time = time,
        detail = detail,
        timer = timer,
    )
}

/**
 * Таймер для активной фазы дня:
 * - LESSON — всегда до конца урока, подпись «до конца урока»;
 * - BREAK — всегда до начала следующего урока, подпись «до начала урока»;
 * - BEFORE_SCHOOL — до первого урока только при остатке не больше порога
 *   (равенство уже включает таймер);
 * - после уроков и в неактивные дни — таймера нет.
 */
internal fun widgetTimer(
    phase: Phase,
    now: Instant,
    segmentEnd: Instant,
    thresholdMinutes: Int,
): WidgetTimer? = when (phase) {
    Phase.LESSON -> WidgetTimer(
        caption = DisplayText.Res(R.string.widget_timer_until_end),
        target = segmentEnd,
    )

    Phase.BREAK -> WidgetTimer(
        caption = DisplayText.Res(R.string.widget_upcoming_caption),
        target = segmentEnd,
    )

    Phase.BEFORE_SCHOOL -> if (isFirstLessonTimerOpen(now, segmentEnd, thresholdMinutes)) {
        WidgetTimer(
            caption = DisplayText.Res(R.string.widget_upcoming_caption),
            target = segmentEnd,
        )
    } else {
        null
    }

    Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> null
}

/**
 * Открыто ли окно таймера перед первым уроком: остаток до начала не больше
 * порога (10/30/60 минут). При остатке, равном порогу, таймер уже виден.
 */
internal fun isFirstLessonTimerOpen(
    now: Instant,
    firstLessonStart: Instant,
    thresholdMinutes: Int,
): Boolean {
    if (!firstLessonStart.isAfter(now)) return false
    val threshold = normalizeTimerPreviewMinutes(thresholdMinutes)
    return Duration.between(now, firstLessonStart) <= Duration.ofMinutes(threshold.toLong())
}

/** Календарная метка ближайшего учебного дня в поясе устройства [zone]. */
internal fun widgetDayLabel(
    now: Instant,
    lessonDate: LocalDate,
    zone: ZoneId,
): DisplayText {
    val today = now.atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(today, lessonDate)) {
        1L -> DisplayText.Res(R.string.widget_upcoming_tomorrow)
        2L -> DisplayText.Res(R.string.widget_upcoming_day_after_tomorrow)
        else -> DisplayText.Res(
            R.string.widget_upcoming_date,
            listOf(formatDate(lessonDate)),
        )
    }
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
    val lessonTitle = if (next.lesson.title.isBlank()) {
        DisplayText.Res(R.string.lesson_plain, listOf(next.lesson.number))
    } else {
        DisplayText.Raw(next.lesson.title)
    }
    return TimetableWidgetPresentation(
        status = widgetDayLabel(now, next.date, state.zone),
        time = DisplayText.Res(
            R.string.widget_time_starts,
            listOf(formatMinute(next.start, state.zone)),
        ),
        detail = null,
        upcoming = WidgetUpcoming(lessonTitle = lessonTitle),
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
