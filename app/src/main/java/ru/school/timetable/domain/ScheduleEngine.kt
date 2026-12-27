package ru.school.timetable.domain

import ru.school.timetable.domain.model.ActiveWindow
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.OffReason
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.domain.model.SignalOccurrence
import ru.school.timetable.domain.model.SignalRule
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.Transition
import ru.school.timetable.domain.model.UpcomingLesson
import ru.school.timetable.domain.model.WeekParity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Чистое ядро расписания. Не зависит от Android.
 *
 * Все методы принимают ZoneId и Instant: перевод часов и смена часового пояса
 * не требуют хранения какого-либо «последнего состояния» — состояние всегда
 * выводится из текущего instant и данных расписания.
 */
class ScheduleEngine(private val timetable: Timetable) {

    data class EffectiveDay(
        val date: LocalDate,
        val dayOfWeek: DayOfWeek,
        val kind: DayKind,
        val offReason: OffReason?,
        val lessons: List<Lesson>,
        val parity: WeekParity,
        val holidayTitle: String? = null,
    ) {
        val isSchoolDay: Boolean get() = kind == DayKind.SCHOOL_DAY && lessons.isNotEmpty()
    }

    fun timetableSnapshot(): Timetable = timetable

    fun effectiveDay(date: LocalDate): EffectiveDay {
        val weekly = timetable.days[date.dayOfWeek] ?: DaySchedule(date.dayOfWeek, isDayOff = true)
        val override: DateOverride? = timetable.overrides[date]
        val holiday = timetable.holidays.firstOrNull { it.contains(date) }
        val parity = parityFor(date)

        if (override?.kind == DateOverrideKind.DAY_OFF) {
            return EffectiveDay(
                date = date,
                dayOfWeek = date.dayOfWeek,
                kind = DayKind.DAY_OFF,
                offReason = OffReason.DATE_EXCEPTION,
                lessons = emptyList(),
                parity = parity,
                holidayTitle = holiday?.title,
            )
        }

        if (override?.kind == DateOverrideKind.CUSTOM_DAY) {
            val custom = sanitizeLessons(override.lessons)
                .filterNot { it.id in override.canceledLessonIds }
            return if (custom.isEmpty()) {
                EffectiveDay(
                    date, date.dayOfWeek, DayKind.DAY_OFF, OffReason.DATE_EXCEPTION,
                    emptyList(), parity, holiday?.title,
                )
            } else {
                EffectiveDay(date, date.dayOfWeek, DayKind.SCHOOL_DAY, null, custom, parity, holiday?.title)
            }
        }

        if (holiday != null) {
            return EffectiveDay(
                date, date.dayOfWeek, DayKind.HOLIDAY, OffReason.HOLIDAY,
                emptyList(), parity, holiday.title,
            )
        }

        if (weekly.isDayOff) {
            return EffectiveDay(
                date, date.dayOfWeek, DayKind.DAY_OFF, OffReason.WEEKEND,
                emptyList(), parity, null,
            )
        }

        val canceled = override?.canceledLessonIds.orEmpty()
        val base = weekly.lessons
            .filter { it.shift == timetable.activeShift }
            .filter { it.parity == WeekParity.EVERY || it.parity == parity }
            .filterNot { it.id in canceled }

        val effective = sanitizeLessons(base)
        val wasCanceled = override?.kind == DateOverrideKind.CANCEL_LESSONS
        return if (effective.isEmpty()) {
            EffectiveDay(
                date = date,
                dayOfWeek = date.dayOfWeek,
                kind = DayKind.DAY_OFF,
                offReason = if (wasCanceled) OffReason.DATE_EXCEPTION else OffReason.EMPTY_SCHEDULE,
                lessons = emptyList(),
                parity = parity,
            )
        } else {
            EffectiveDay(date, date.dayOfWeek, DayKind.SCHOOL_DAY, null, effective, parity)
        }
    }

    fun parityFor(date: LocalDate): WeekParity {
        if (!timetable.alternatingWeeksEnabled) return WeekParity.EVERY
        val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val anchor = timetable.weekAStartMonday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weeks = ChronoUnit.WEEKS.between(anchor, monday)
        return if (floorMod(weeks, 2L) == 0L) WeekParity.A else WeekParity.B
    }

    fun stateAt(instant: Instant, zone: ZoneId): DayState {
        val zoned = instant.atZone(zone)
        val date = zoned.toLocalDate()
        val dayStart = date.atStartOfDay(zone).toInstant()
        val effective = effectiveDay(date)

        if (!effective.isSchoolDay) {
            val next = nextSchoolInfo(date, zone)
            val dayOffEnd = next?.start ?: date.plusDays(1).atStartOfDay(zone).toInstant()
            val phase = if (effective.kind == DayKind.HOLIDAY) Phase.HOLIDAY else Phase.DAY_OFF
            return DayState(
                date = date,
                zone = zone,
                kind = effective.kind,
                phase = phase,
                offReason = effective.offReason,
                segmentStart = dayStart,
                segmentEnd = dayOffEnd,
                lessons = emptyList(),
                nextLesson = next?.lesson,
                nextLessonDate = next?.date,
                nextSchoolStart = next?.start,
                holidayTitle = effective.holidayTitle,
                weekParity = effective.parity,
            )
        }

        val lessons = effective.lessons
        val firstStart = instantAt(date, lessons.first().startMinute, zone)
        val lastEnd = instantAt(date, lessons.last().endMinute, zone)

        if (instant.isBefore(firstStart)) {
            val nextSchool = nextSchoolInfo(date, zone)
            return DayState(
                date = date,
                zone = zone,
                kind = DayKind.SCHOOL_DAY,
                phase = Phase.BEFORE_SCHOOL,
                segmentStart = dayStart,
                segmentEnd = firstStart,
                lessons = lessons,
                nextLesson = lessons.first(),
                nextLessonDate = date,
                nextSchoolStart = nextSchool?.start,
                weekParity = effective.parity,
            )
        }

        for (index in lessons.indices) {
            val lesson = lessons[index]
            val start = instantAt(date, lesson.startMinute, zone)
            val end = instantAt(date, lesson.endMinute, zone)

            if (instant.isBefore(start)) {
                val previousEnd = instantAt(date, lessons[index - 1].endMinute, zone)
                val nextSchool = nextSchoolInfo(date, zone)
                return DayState(
                    date = date,
                    zone = zone,
                    kind = DayKind.SCHOOL_DAY,
                    phase = Phase.BREAK,
                    segmentStart = previousEnd,
                    segmentEnd = start,
                    lessons = lessons,
                    lessonIndex = index,
                    nextLesson = lesson,
                    nextLessonDate = date,
                    nextSchoolStart = nextSchool?.start,
                    weekParity = effective.parity,
                )
            }

            if (instant.isBefore(end)) {
                val nextSameDay = lessons.getOrNull(index + 1)
                val nextInfo = if (nextSameDay != null) {
                    UpcomingLesson(date, nextSameDay, instantAt(date, nextSameDay.startMinute, zone))
                } else {
                    nextSchoolInfo(date, zone)
                }
                val nextSchool = nextSchoolInfo(date, zone)
                return DayState(
                    date = date,
                    zone = zone,
                    kind = DayKind.SCHOOL_DAY,
                    phase = Phase.LESSON,
                    segmentStart = start,
                    segmentEnd = end,
                    lessons = lessons,
                    lesson = lesson,
                    lessonIndex = index,
                    nextLesson = nextInfo?.lesson,
                    nextLessonDate = nextInfo?.date,
                    nextSchoolStart = nextSchool?.start,
                    weekParity = effective.parity,
                )
            }
        }

        val nextSchool = nextSchoolInfo(date, zone)
        return DayState(
            date = date,
            zone = zone,
            kind = DayKind.SCHOOL_DAY,
            phase = Phase.AFTER_SCHOOL,
            segmentStart = lastEnd,
            segmentEnd = nextSchool?.start ?: date.plusDays(1).atStartOfDay(zone).toInstant(),
            lessons = lessons,
            lessonIndex = lessons.lastIndex,
            nextLesson = nextSchool?.lesson,
            nextLessonDate = nextSchool?.date,
            nextSchoolStart = nextSchool?.start,
            weekParity = effective.parity,
        )
    }

    /**
     * Ближайшая смена сегмента для уведомления. Полночь намеренно пропускается:
     * ночью не нужно будить процесс, достаточно обновить уведомление на старте
     * активного окна следующего учебного дня.
     *
     * Задействован только тестами ядра (ScheduleEngineTest), оставлен как
     * публичное API ScheduleEngine для проверки переходов состояния.
     */
    fun nextTransition(instant: Instant, zone: ZoneId): Transition? {
        val state = stateAt(instant, zone)
        return when (state.phase) {
            Phase.BEFORE_SCHOOL -> Transition(
                at = state.segmentEnd,
                from = Phase.BEFORE_SCHOOL,
                to = Phase.LESSON,
                lesson = state.nextLesson,
                date = state.date,
            )

            Phase.LESSON -> {
                val current = state.lesson
                val nextSameDay = state.lessonIndex?.let { state.lessons.getOrNull(it + 1) }
                val hasBreak = current != null && nextSameDay != null &&
                    nextSameDay.startMinute > current.endMinute
                Transition(
                    at = state.segmentEnd,
                    from = Phase.LESSON,
                    to = when {
                        nextSameDay == null -> Phase.AFTER_SCHOOL
                        hasBreak -> Phase.BREAK
                        else -> Phase.LESSON
                    },
                    lesson = nextSameDay,
                    date = state.date,
                )
            }

            Phase.BREAK -> {
                // Перемена длиной 0 не создаёт сегмент BREAK, поэтому здесь всегда
                // есть следующий урок в тот же день.
                Transition(
                    at = state.segmentEnd,
                    from = Phase.BREAK,
                    to = Phase.LESSON,
                    lesson = state.nextLesson,
                    date = state.date,
                )
            }

            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> {
                val next = nextSchoolInfo(state.date, zone) ?: return null
                Transition(
                    at = next.start,
                    from = state.phase,
                    to = Phase.LESSON,
                    lesson = next.lesson,
                    date = next.date,
                )
            }
        }
    }

    fun nextSchoolStart(after: Instant, zone: ZoneId): Instant? = nextSchoolInfo(after, zone)?.start

    /**
     * Первый урок ближайшего учебного дня, начинающийся после [after]
     * (если сегодня учебный день и первый урок ещё впереди — сегодняшний).
     */
    fun nextSchoolLesson(after: Instant, zone: ZoneId): UpcomingLesson? =
        nextSchoolInfo(after, zone)

    /**
     * Ближайшее активное окно. paddingMinutes сдвигает только начало окна
     * (чтобы сервис и предупреждения успели стартовать заранее). После
     * последнего урока окно закрывается сразу: хвост после уроков запрещён
     * энергоконтрактом §0.
     */
    fun nextActiveWindow(
        after: Instant,
        zone: ZoneId,
        paddingMinutes: Int,
        horizonDays: Int = 400,
    ): ActiveWindow? {
        val padding = paddingMinutes.coerceAtLeast(0)
        var date = after.atZone(zone).toLocalDate()
        repeat(horizonDays) {
            val window = activeWindowFor(date, zone, padding)
            if (window != null && after.isBefore(window.end)) return window
            date = date.plusDays(1)
        }
        return null
    }

    /**
     * Ровно одна ближайшая граница, на которой нужно перестроить уведомление.
     * Внутри активного окна это граница урока/перемены, иначе — начало окна.
     */
    fun nextNotificationBoundary(
        after: Instant,
        zone: ZoneId,
        paddingMinutes: Int,
    ): Instant? {
        val window = nextActiveWindow(after, zone, paddingMinutes) ?: return null
        if (after.isBefore(window.start)) return window.start
        if (!window.contains(after)) {
            return window.start.takeIf { it.isAfter(after) } ?: window.end
        }

        val state = stateAt(after, zone)
        val candidate = when (state.phase) {
            Phase.BEFORE_SCHOOL, Phase.LESSON, Phase.BREAK -> state.segmentEnd
            Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> window.end
        }
        return if (candidate.isAfter(after)) {
            if (candidate.isAfter(window.end)) window.end else candidate
        } else {
            window.end
        }
    }

    fun nextSignalOccurrence(
        rule: SignalRule,
        after: Instant,
        zone: ZoneId,
        horizonDays: Int = 21,
    ): SignalOccurrence? {
        if (rule.offsetMinutes <= 0) return null
        val offsetSeconds = rule.offsetMinutes * 60L
        var date = after.atZone(zone).toLocalDate()
        repeat(horizonDays) { dayIndex ->
            if (dayIndex > 0) date = date.plusDays(1)
            val day = effectiveDay(date)
            if (!day.isSchoolDay) return@repeat
            val lessons = day.lessons
            val occurrences = mutableListOf<SignalOccurrence>()

            when (rule.kind) {
                SignalKind.LESSON_END -> lessons.forEach { lesson ->
                    val at = instantAt(date, lesson.endMinute, zone).minusSeconds(offsetSeconds)
                    if (at.isAfter(after)) {
                        occurrences += SignalOccurrence(at, date, rule, lesson)
                    }
                }

                SignalKind.LESSON_START -> lessons.forEach { lesson ->
                    val at = instantAt(date, lesson.startMinute, zone).minusSeconds(offsetSeconds)
                    if (at.isAfter(after)) {
                        occurrences += SignalOccurrence(at, date, rule, lesson)
                    }
                }

                SignalKind.BREAK_START -> lessons.dropLast(1).forEachIndexed { index, lesson ->
                    val next = lessons[index + 1]
                    val breakMinutes = next.startMinute - lesson.endMinute
                    if (breakMinutes > 0) {
                        val at = instantAt(date, lesson.endMinute, zone).minusSeconds(offsetSeconds)
                        if (at.isAfter(after)) {
                            occurrences += SignalOccurrence(
                                time = at,
                                date = date,
                                rule = rule,
                                lesson = next,
                                breakDurationMinutes = breakMinutes,
                            )
                        }
                    }
                }

                SignalKind.BREAK_END -> lessons.dropLast(1).forEachIndexed { index, lesson ->
                    val next = lessons[index + 1]
                    val breakMinutes = next.startMinute - lesson.endMinute
                    if (breakMinutes > 0) {
                        val at = instantAt(date, next.startMinute, zone).minusSeconds(offsetSeconds)
                        if (at.isAfter(after)) {
                            occurrences += SignalOccurrence(
                                time = at,
                                date = date,
                                rule = rule,
                                lesson = next,
                                breakDurationMinutes = breakMinutes,
                            )
                        }
                    }
                }
            }

            occurrences.minByOrNull { it.time }?.let { return it }
        }
        return null
    }

    fun activeWindowFor(date: LocalDate, zone: ZoneId, paddingMinutes: Int): ActiveWindow? {
        val day = effectiveDay(date)
        if (!day.isSchoolDay) return null
        val padding = paddingMinutes.coerceAtLeast(0)
        return ActiveWindow(
            date = date,
            start = instantAt(date, day.lessons.first().startMinute, zone).minusSeconds(padding * 60L),
            // Окно заканчивается ровно с последним уроком, без хвоста после уроков.
            end = instantAt(date, day.lessons.last().endMinute, zone),
        )
    }

    private data class NextSchoolKey(
        val afterDate: LocalDate,
        val zone: ZoneId,
    )

    /*
     * Поиск следующего учебного дня может перебирать сотни дат (каникулы,
     * длинные выходные). stateAt/nextTransition вызывают его по несколько раз
     * за один и тот же момент, поэтому результат кэшируется на время жизни
     * engine: Timetable иммутабельна, а ключ включает зону. Размер ограничен,
     * чтобы долгоживущий engine не накапливал память.
     */
    private val nextSchoolCache = object : LinkedHashMap<NextSchoolKey, UpcomingLesson?>(
        CACHE_INITIAL_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<NextSchoolKey, UpcomingLesson?>?,
        ): Boolean = size > CACHE_MAX_ENTRIES
    }
    private val nextSchoolCacheLock = Any()

    private fun nextSchoolInfo(after: Instant, zone: ZoneId): UpcomingLesson? {
        val date = after.atZone(zone).toLocalDate()
        val today = effectiveDay(date)
        if (today.isSchoolDay) {
            val lesson = today.lessons.first()
            val start = instantAt(date, lesson.startMinute, zone)
            if (start.isAfter(after)) return UpcomingLesson(date, lesson, start)
        }
        return nextSchoolInfo(date, zone)
    }

    private fun nextSchoolInfo(afterDate: LocalDate, zone: ZoneId): UpcomingLesson? {
        val key = NextSchoolKey(afterDate, zone)
        synchronized(nextSchoolCacheLock) {
            if (nextSchoolCache.containsKey(key)) {
                return nextSchoolCache[key]
            }
        }
        val computed = computeNextSchoolInfo(afterDate, zone)
        synchronized(nextSchoolCacheLock) {
            nextSchoolCache[key] = computed
        }
        return computed
    }

    private fun computeNextSchoolInfo(afterDate: LocalDate, zone: ZoneId): UpcomingLesson? {
        var date = afterDate.plusDays(1)
        repeat(400) {
            val day = effectiveDay(date)
            if (day.isSchoolDay) {
                val lesson = day.lessons.first()
                return UpcomingLesson(
                    date = date,
                    lesson = lesson,
                    start = instantAt(date, lesson.startMinute, zone),
                )
            }
            date = date.plusDays(1)
        }
        return null
    }

    private fun instantAt(date: LocalDate, minuteOfDay: Int, zone: ZoneId): Instant {
        // 1440 — легальный конец урока в 24:00; нельзя зажимать его в 23:00.
        if (minuteOfDay >= 24 * 60) {
            return date.plusDays(1).atStartOfDay(zone).toInstant()
        }
        val hour = (minuteOfDay / 60).coerceIn(0, 23)
        val minute = (minuteOfDay % 60).coerceIn(0, 59)
        return date.atTime(hour, minute).atZone(zone).toInstant()
    }

    private fun sanitizeLessons(source: List<Lesson>): List<Lesson> {
        val valid = source
            .asSequence()
            .filter { it.isValid }
            .sortedWith(compareBy<Lesson>({ it.startMinute }, { it.endMinute }, { it.number }))
            .toList()

        val result = ArrayList<Lesson>(valid.size)
        var cursor = 0
        for (lesson in valid) {
            if (lesson.endMinute <= cursor) continue
            val clippedStart = if (lesson.startMinute < cursor) cursor else lesson.startMinute
            if (clippedStart >= lesson.endMinute) continue
            val normalized = if (clippedStart == lesson.startMinute) {
                lesson
            } else {
                // Пересечение данных не должно ломать state machine. В редакторе
                // такой урок подсвечивается как конфликт, а ядро безопасно режет его.
                lesson.copy(startMinute = clippedStart)
            }
            result += normalized
            cursor = normalized.endMinute
        }
        return result
    }

    private fun floorMod(value: Long, modulus: Long): Long {
        val result = value % modulus
        return if (result < 0) result + modulus else result
    }

    private companion object {
        const val CACHE_INITIAL_CAPACITY = 16
        const val CACHE_MAX_ENTRIES = 64
    }
}
