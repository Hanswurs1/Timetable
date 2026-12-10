package ru.school.timetable.domain.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Чётность учебной недели. EVERY означает предмет/урок каждую неделю. */
enum class WeekParity { EVERY, A, B }

/** Смена: позволяет хранить два независимых набора уроков. */
enum class Shift { FIRST, SECOND }

/**
 * Звонок: единое время начала и конца для номера урока в смене.
 * Уроки хранят только номер звонка, поэтому изменение времени не затрагивает
 * предметы и кабинеты.
 */
data class BellTime(
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
    val shift: Shift = Shift.FIRST,
) {
    val durationMinutes: Int get() = endMinute - startMinute
    val isValid: Boolean get() =
        number in 1..20 &&
            startMinute in 0..1439 &&
            endMinute in 1..1440 &&
            endMinute > startMinute
}

/**
 * Урок. startMinute/endMinute — уже разрешённое время из BellTime;
 * в базе эти поля не хранятся и не редактируются отдельно от звонков.
 */
data class Lesson(
    val id: String,
    val number: Int,
    val title: String = "",
    val room: String = "",
    val startMinute: Int,
    val endMinute: Int,
    val shift: Shift = Shift.FIRST,
    val parity: WeekParity = WeekParity.EVERY,
) {
    val durationMinutes: Int get() = endMinute - startMinute
    val isValid: Boolean get() = startMinute in 0..1439 && endMinute in 1..1440 && endMinute > startMinute
}

data class DaySchedule(
    val dayOfWeek: DayOfWeek,
    val isDayOff: Boolean = false,
    val lessons: List<Lesson> = emptyList(),
)

data class HolidayRange(
    val id: String,
    val title: String,
    val start: LocalDate,
    val end: LocalDate,
) {
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

enum class DateOverrideKind {
    DAY_OFF,
    CANCEL_LESSONS,
    CUSTOM_DAY,
}

/** Исключение на конкретную дату: выходной, отмена урока или особый день. */
data class DateOverride(
    val date: LocalDate,
    val kind: DateOverrideKind,
    val note: String = "",
    val canceledLessonIds: Set<String> = emptySet(),
    val lessons: List<Lesson> = emptyList(),
)

data class Timetable(
    val days: Map<DayOfWeek, DaySchedule>,
    val holidays: List<HolidayRange> = emptyList(),
    val overrides: Map<LocalDate, DateOverride> = emptyMap(),
    val activeShift: Shift = Shift.FIRST,
    val alternatingWeeksEnabled: Boolean = false,
    val weekAStartMonday: LocalDate = LocalDate.of(2024, 1, 1),
    val bellTimes: List<BellTime> = emptyList(),
) {
    fun day(dayOfWeek: DayOfWeek): DaySchedule =
        days[dayOfWeek] ?: DaySchedule(dayOfWeek = dayOfWeek, isDayOff = true)

    fun bellTime(shift: Shift, number: Int): BellTime? =
        bellTimes.firstOrNull { it.shift == shift && it.number == number }
}

enum class DayKind { SCHOOL_DAY, DAY_OFF, HOLIDAY }

enum class OffReason { WEEKEND, EMPTY_SCHEDULE, DATE_EXCEPTION, HOLIDAY }

/** Сегмент дня. Часы AFTER_SCHOOL могут длиться до следующего учебного дня. */
enum class Phase { BEFORE_SCHOOL, LESSON, BREAK, AFTER_SCHOOL, DAY_OFF, HOLIDAY }

data class DayState(
    val date: LocalDate,
    val zone: ZoneId,
    val kind: DayKind,
    val phase: Phase,
    val offReason: OffReason? = null,
    val segmentStart: Instant,
    val segmentEnd: Instant,
    val lessons: List<Lesson> = emptyList(),
    val lesson: Lesson? = null,
    val lessonIndex: Int? = null,
    val totalLessons: Int = lessons.size,
    val nextLesson: Lesson? = null,
    val nextLessonDate: LocalDate? = null,
    val nextSchoolStart: Instant? = null,
    val holidayTitle: String? = null,
    val weekParity: WeekParity = WeekParity.EVERY,
)

/** Событие смены сегмента. Нужно чистому ядру и unit-тестам. */
data class Transition(
    val at: Instant,
    val from: Phase,
    val to: Phase,
    val lesson: Lesson? = null,
    val date: LocalDate,
)

/** Активное окно — единственное время, когда разрешён foreground service. */
data class ActiveWindow(
    val date: LocalDate,
    val start: Instant,
    val end: Instant,
) {
    fun contains(instant: Instant): Boolean = !instant.isBefore(start) && instant.isBefore(end)
}

enum class SignalKind {
    LESSON_END,
    LESSON_START,
    BREAK_END,
    BREAK_START,
}

data class SignalRule(
    val kind: SignalKind,
    val offsetMinutes: Int,
)

data class SignalOccurrence(
    val time: Instant,
    val date: LocalDate,
    val rule: SignalRule,
    val lesson: Lesson? = null,
    val breakDurationMinutes: Int? = null,
)
