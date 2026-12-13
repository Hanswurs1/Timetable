package ru.school.timetable.domain.import

import ru.school.timetable.domain.model.ImportLesson
import java.time.DayOfWeek

/**
 * Ручной офлайн-парсер расписания из текста. Никаких сетевых или AI-вызовов:
 * приложение принимает простые строки и сохраняет только то, что удалось
 * однозначно разобрать.
 *
 * Поддерживаются строки вида:
 * ```
 * Понедельник
 * 1. Математика 8:00-8:45
 * 2) Русский язык 9:00–9:45
 * Физика 10:00 — 10:45
 * ```
 * День задаётся заголовком; строки без заголовка относятся к defaultDay.
 */
class TimetableTextParser {

    enum class IssueReason {
        UNPARSED,
        INVALID_TIME,
        DUPLICATE_NUMBER,
        EMPTY_TITLE,
    }

    data class Issue(
        val lineNumber: Int,
        val reason: IssueReason,
    )

    data class ParsedLesson(
        val lineNumber: Int,
        val dayOfWeek: DayOfWeek,
        val lesson: ImportLesson,
    )

    data class Result(
        val lessons: List<ParsedLesson>,
        val issues: List<Issue>,
    ) {
        /** Готовый аргумент для TimetableRepository.importLessons. */
        fun lessonsByDay(): Map<DayOfWeek, List<ImportLesson>> =
            lessons.groupBy { it.dayOfWeek }
                .mapValues { (_, values) -> values.map { it.lesson } }
    }

    fun parse(text: String, defaultDay: DayOfWeek): Result {
        val lessons = mutableListOf<ParsedLesson>()
        val issues = mutableListOf<Issue>()
        val usedNumbers = DayOfWeek.values().associateWith { mutableSetOf<Int>() }
        var currentDay = defaultDay

        text.lineSequence().forEachIndexed { index, rawLine ->
            val lineNumber = index + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                return@forEachIndexed
            }

            val header = dayHeader(line)
            if (header != null) {
                currentDay = header
                return@forEachIndexed
            }

            val timeMatch = TIME_RANGE.find(line)
            if (timeMatch == null) {
                issues += Issue(lineNumber, IssueReason.UNPARSED)
                return@forEachIndexed
            }
            val parsedStart = minuteOf(timeMatch.groupValues[1], timeMatch.groupValues[2])
            val parsedEnd = minuteOf(timeMatch.groupValues[3], timeMatch.groupValues[4])
            if (parsedStart == null || parsedEnd == null) {
                issues += Issue(lineNumber, IssueReason.INVALID_TIME)
                return@forEachIndexed
            }

            val beforeTime = line.substring(0, timeMatch.range.first)
                .trim()
                .trimEnd('-', '—', '–', ':')
            val numberMatch = LEADING_NUMBER.find(beforeTime)
            val explicitNumber = numberMatch?.groupValues?.get(1)?.toIntOrNull()
            val title = if (numberMatch != null) {
                numberMatch.groupValues[2].trim()
            } else {
                beforeTime
            }

            if (title.isBlank()) {
                issues += Issue(lineNumber, IssueReason.EMPTY_TITLE)
                return@forEachIndexed
            }

            val startMinute = parsedStart
            val endMinute = parsedEnd
            if (startMinute !in 0..1439 || endMinute !in 1..1440 || endMinute <= startMinute) {
                issues += Issue(lineNumber, IssueReason.INVALID_TIME)
                return@forEachIndexed
            }

            val dayNumbers = usedNumbers.getValue(currentDay)
            val number = when {
                explicitNumber != null && explicitNumber in 1..20 -> {
                    if (!dayNumbers.add(explicitNumber)) {
                        issues += Issue(lineNumber, IssueReason.DUPLICATE_NUMBER)
                        return@forEachIndexed
                    }
                    explicitNumber
                }

                explicitNumber != null -> {
                    issues += Issue(lineNumber, IssueReason.UNPARSED)
                    return@forEachIndexed
                }

                else -> {
                    val next = (1..20).firstOrNull { it !in dayNumbers }
                    if (next == null) {
                        issues += Issue(lineNumber, IssueReason.DUPLICATE_NUMBER)
                        return@forEachIndexed
                    }
                    dayNumbers += next
                    next
                }
            }

            lessons += ParsedLesson(
                lineNumber = lineNumber,
                dayOfWeek = currentDay,
                lesson = ImportLesson(
                    number = number,
                    title = title,
                    startMinute = startMinute,
                    endMinute = endMinute,
                ),
            )
        }

        return Result(
            lessons = lessons.sortedWith(compareBy({ it.dayOfWeek.value }, { it.lesson.number })),
            issues = issues,
        )
    }

    /** 24:00 разрешено только как конец урока. */
    private fun minuteOf(hour: String, minute: String): Int? {
        val h = hour.toIntOrNull() ?: return null
        val m = minute.toIntOrNull() ?: return null
        if (m !in 0..59) return null
        if (h !in 0..23 && !(h == 24 && m == 0)) return null
        return h * 60 + m
    }

    private fun dayHeader(line: String): DayOfWeek? {
        val word = HEADER_LINE.matchEntire(line)?.groupValues?.get(1) ?: return null
        return DAY_ALIASES[word.lowercase()]
    }

    private companion object {
        val LEADING_NUMBER = Regex("""^(\d{1,2})\s*[.)]\s*(.*)$""")
        val TIME_RANGE = Regex("""(\d{1,2}):(\d{2})\s*[-–—]\s*(\d{1,2}):(\d{2})""")
        val HEADER_LINE = Regex("""^([A-Za-zА-Яа-яЁё]+)\.?\s*:?$""")

        val DAY_ALIASES: Map<String, DayOfWeek> = buildMap {
            put("понедельник", DayOfWeek.MONDAY)
            put("пн", DayOfWeek.MONDAY)
            put("вторник", DayOfWeek.TUESDAY)
            put("вт", DayOfWeek.TUESDAY)
            put("среда", DayOfWeek.WEDNESDAY)
            put("ср", DayOfWeek.WEDNESDAY)
            put("четверг", DayOfWeek.THURSDAY)
            put("чт", DayOfWeek.THURSDAY)
            put("пятница", DayOfWeek.FRIDAY)
            put("пт", DayOfWeek.FRIDAY)
            put("суббота", DayOfWeek.SATURDAY)
            put("сб", DayOfWeek.SATURDAY)
            put("воскресенье", DayOfWeek.SUNDAY)
            put("вс", DayOfWeek.SUNDAY)
            put("monday", DayOfWeek.MONDAY)
            put("mon", DayOfWeek.MONDAY)
            put("tuesday", DayOfWeek.TUESDAY)
            put("tue", DayOfWeek.TUESDAY)
            put("wednesday", DayOfWeek.WEDNESDAY)
            put("wed", DayOfWeek.WEDNESDAY)
            put("thursday", DayOfWeek.THURSDAY)
            put("thu", DayOfWeek.THURSDAY)
            put("friday", DayOfWeek.FRIDAY)
            put("fri", DayOfWeek.FRIDAY)
            put("saturday", DayOfWeek.SATURDAY)
            put("sat", DayOfWeek.SATURDAY)
            put("sunday", DayOfWeek.SUNDAY)
            put("sun", DayOfWeek.SUNDAY)
        }
    }
}
