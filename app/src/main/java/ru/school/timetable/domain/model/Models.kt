package ru.school.timetable.domain.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Чётность учебной недели. EVERY означает предмет/урок каждую неделю. */
enum class WeekParity { EVERY, A, B }

/** Смена: позволяет хранить два независимых набора уроков. */
enum class Shift { FIRST, SECOND }

/** Отдельное расписание: школа, музыкальная школа, репетитор и т. п. */
data class ScheduleProfile(
    val id: String,
    val name: String,
    val colorArgb: Int,
    val sortOrder: Int = 0,
)

/**
 * Звонок: время начала и конца для номера урока в смене. dayOfWeek = -1
 * означает общее время для всех дней, 1..7 (ISO) — время конкретного дня.
 * Уроки хранят только номер звонка, поэтому изменение времени не затрагивает
 * предметы и кабинеты.
 */
data class BellTime(
    val number: Int,
    val startMinute: Int,
    val endMinute: Int,
    val shift: Shift = Shift.FIRST,
    val dayOfWeek: Int = ALL_DAYS,
) {
    val durationMinutes: Int get() = endMinute - startMinute
    val isValid: Boolean get() =
        number in 1..20 &&
            startMinute in 0..1439 &&
            endMinute in 1..1440 &&
            endMinute > startMinute &&
            (dayOfWeek == ALL_DAYS || dayOfWeek in 1..7)

    fun appliesTo(day: Int): Boolean = dayOfWeek == ALL_DAYS || dayOfWeek == day

    companion object {
        /** Значение «звонок действует во все дни недели». */
        const val ALL_DAYS = -1
    }
}

/**
 * Ищет звонок для конкретного дня: сначала точное совпадение, затем общий
 * вариант dayOfWeek = -1. Если день не задан, используется только общий.
 */
fun resolveBellTime(
    bells: List<BellTime>,
    shift: Shift,
    number: Int,
    dayOfWeek: Int? = null,
): BellTime? {
    if (dayOfWeek != null) {
        bells.firstOrNull {
            it.shift == shift && it.number == number && it.dayOfWeek == dayOfWeek
        }?.let { return it }
    }
    return bells.firstOrNull {
        it.shift == shift && it.number == number && it.dayOfWeek == BellTime.ALL_DAYS
    }
}

/**
 * Урок. startMinute/endMinute — уже разрешённое время из BellTime;
 * в базе эти поля не хранятся и не редактируются отдельно от звонков.
 * teacherName/teacherContact подставляются из словаря преподавателей по предмету.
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
    val teacherName: String = "",
    val teacherContact: String = "",
) {
    val durationMinutes: Int get() = endMinute - startMinute
    val isValid: Boolean get() = startMinute in 0..1439 && endMinute in 1..1440 && endMinute > startMinute
}

data class DaySchedule(
    val dayOfWeek: DayOfWeek,
    val isDayOff: Boolean = false,
    val lessons: List<Lesson> = emptyList(),
)

/** Урок, разобранный из текста и готовый к пакетной записи. */
data class ImportLesson(
    val number: Int,
    val title: String,
    val startMinute: Int,
    val endMinute: Int,
)

data class HolidayRange(
    val id: String,
    val title: String,
    val start: LocalDate,
    val end: LocalDate,
) {
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

/** Область применения каникул: только активное расписание или все расписания. */
enum class HolidayScope { ACTIVE, BOTH }

/** Проверяет, применяются ли каникулы области [scope] к профилю [targetProfileId]. */
fun holidayScopeAppliesTo(
    scope: HolidayScope,
    ownerProfileId: String,
    targetProfileId: String,
): Boolean = scope == HolidayScope.BOTH || ownerProfileId == targetProfileId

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

/** Сохранённый шаблон недели (уроки, звонки, выходные) для быстрой смены. */
data class WeekTemplate(
    val id: String,
    val name: String,
    val createdAtEpochMillis: Long,
)

/** Тип домашнего задания: обычное, контрольная, проект или устный ответ. */
enum class HomeworkKind { TASK, TEST, PROJECT, ORAL }

/** Домашнее задание, привязанное к дате урока и предмету. */
data class Homework(
    val id: String,
    val date: LocalDate,
    val lessonNumber: Int,
    val subject: String,
    val title: String,
    val dueDate: LocalDate,
    val done: Boolean = false,
    val kind: HomeworkKind = HomeworkKind.TASK,
) {
    fun isOverdue(today: LocalDate): Boolean = !done && dueDate.isBefore(today)

    fun isDueToday(today: LocalDate): Boolean = !done && dueDate == today

    fun isDueTomorrow(today: LocalDate): Boolean = !done && dueDate == today.plusDays(1)

    fun daysUntilDue(today: LocalDate): Long = ChronoUnit.DAYS.between(today, dueDate)
}

/** Короткая заметка по уроку: формула, тема, вопрос преподавателю. */
data class LessonNote(
    val id: String,
    val date: LocalDate,
    val subject: String,
    val text: String,
    val updatedAtEpochMillis: Long,
)

/** Запись словаря преподавателей. Ключ — предмет в рамках расписания. */
data class Teacher(
    val subject: String,
    val name: String,
    val contact: String = "",
    val room: String = "",
)

data class Timetable(
    val days: Map<DayOfWeek, DaySchedule>,
    val holidays: List<HolidayRange> = emptyList(),
    val overrides: Map<LocalDate, DateOverride> = emptyMap(),
    val activeShift: Shift = Shift.FIRST,
    val alternatingWeeksEnabled: Boolean = false,
    val weekAStartMonday: LocalDate = LocalDate.of(2024, 1, 1),
    val bellTimes: List<BellTime> = emptyList(),
    val profileId: String = "main",
    val homework: List<Homework> = emptyList(),
) {
    fun day(dayOfWeek: DayOfWeek): DaySchedule =
        days[dayOfWeek] ?: DaySchedule(dayOfWeek = dayOfWeek, isDayOff = true)

    fun bellTime(shift: Shift, number: Int, dayOfWeek: DayOfWeek? = null): BellTime? =
        resolveBellTime(bellTimes, shift, number, dayOfWeek?.value)

    fun homeworkFor(date: LocalDate, subject: String): List<Homework> = homework.filter {
        it.date == date && it.subject.equals(subject.trim(), ignoreCase = true)
    }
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

/** Первый урок ближайшего будущего учебного дня (виджет, уведомления). */
data class UpcomingLesson(
    val date: LocalDate,
    val lesson: Lesson,
    val start: Instant,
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
