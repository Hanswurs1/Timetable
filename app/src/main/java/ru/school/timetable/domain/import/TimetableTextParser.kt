package ru.school.timetable.domain.import

import ru.school.timetable.domain.model.ImportLesson
import java.time.DayOfWeek
import java.time.LocalDate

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
        val date: LocalDate,
        val fromHeader: Boolean,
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

        /** Уроки по зафиксированным на превью датам, порядок дней сохраняется. */
        fun lessonsByDate(): Map<LocalDate, List<ImportLesson>> =
            lessons.groupBy { it.date }
                .mapValues { (_, values) ->
                    values.sortedBy { it.lesson.number }.map { it.lesson }
                }
    }

    fun parse(
        text: String,
        defaultDay: DayOfWeek,
        today: LocalDate = LocalDate.now(),
    ): Result {
        val lessons = mutableListOf<ParsedLesson>()
        val issues = mutableListOf<Issue>()
        val usedNumbers = DayOfWeek.values().associateWith { mutableSetOf<Int>() }
        var currentDay = defaultDay
        var currentDate = resolveDate(defaultDay, today)
        var currentFromHeader = false

        text.lineSequence().forEachIndexed { index, rawLine ->
            val lineNumber = index + 1
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) {
                return@forEachIndexed
            }

            val header = dayHeader(line, today)
            if (header != null) {
                currentDay = header.day
                currentDate = header.date
                currentFromHeader = true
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
                date = currentDate,
                fromHeader = currentFromHeader,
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

    private data class DayHeader(val day: DayOfWeek, val date: LocalDate)

    private fun dayHeader(line: String, today: LocalDate): DayHeader? {
        val word = HEADER_LINE.matchEntire(line)?.groupValues?.get(1)
        if (word != null) {
            val day = DAY_ALIASES[word.lowercase()] ?: return null
            return DayHeader(day, resolveDate(day, today))
        }
        parseExplicitDate(line, today)?.let { date ->
            return DayHeader(date.dayOfWeek, date)
        }
        val prefix = COMBINED_HEADER.matchEntire(line)
        if (prefix != null && prefix.groupValues[1].lowercase() in DAY_ALIASES) {
            parseExplicitDate(prefix.groupValues[2].trim(), today)?.let { date ->
                return DayHeader(date.dayOfWeek, date)
            }
        }
        val suffix = COMBINED_SUFFIX.matchEntire(line)
        if (suffix != null && suffix.groupValues[2].lowercase() in DAY_ALIASES) {
            parseExplicitDate(suffix.groupValues[1].trim(), today)?.let { date ->
                return DayHeader(date.dayOfWeek, date)
            }
        }
        return null
    }

    private fun parseExplicitDate(raw: String, today: LocalDate): LocalDate? {
        val text = raw.trim()
        NUMERIC_DATE.matchEntire(text)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            return dateWithYear(day, month, year, today)
        }
        WORD_DATE.matchEntire(text)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return null
            val month = MONTH_ALIASES[match.groupValues[2].lowercase()] ?: return null
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            return dateWithYear(day, month, year, today)
        }
        return null
    }

    private fun dateWithYear(day: Int, month: Int, year: Int?, today: LocalDate): LocalDate? {
        if (month !in 1..12 || day !in 1..31) return null
        if (year != null) {
            return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        }
        var candidateYear = today.year
        repeat(8) {
            val candidate = runCatching { LocalDate.of(candidateYear, month, day) }.getOrNull()
            if (candidate != null && !candidate.isBefore(today)) return candidate
            candidateYear++
        }
        return null
    }

    private companion object {
        val LEADING_NUMBER = Regex("""^(\d{1,2})\s*[.)]\s*(.*)$""")
        val TIME_RANGE = Regex("""(\d{1,2}):(\d{2})\s*[-–—]\s*(\d{1,2}):(\d{2})""")
        val HEADER_LINE = Regex("""^([A-Za-zА-Яа-яЁё]+)\.?\s*:?$""")
        val NUMERIC_DATE = Regex("""^(\d{1,2})[./](\d{1,2})(?:[./](\d{4}))?$""")
        val WORD_DATE = Regex("""^(\d{1,2})\s+([A-Za-zА-Яа-яЁё]+)(?:\s+(\d{4}))?$""")
        val COMBINED_HEADER = Regex("""^([A-Za-zА-Яа-яЁё]+)\.?\s*(?:[,:\-—–]\s*|\s+)(.+)$""")
        val COMBINED_SUFFIX = Regex("""^(.+?)\s*(?:[,:\-—–]\s*|\s+)([A-Za-zА-Яа-яЁё]+)\.?$""")

        val MONTH_ALIASES: Map<String, Int> = mapOf(
            "января" to 1, "январь" to 1, "january" to 1,
            "февраля" to 2, "февраль" to 2, "february" to 2,
            "марта" to 3, "март" to 3, "march" to 3,
            "апреля" to 4, "апрель" to 4, "april" to 4,
            "мая" to 5, "май" to 5, "may" to 5,
            "июня" to 6, "июнь" to 6, "june" to 6,
            "июля" to 7, "июль" to 7, "july" to 7,
            "августа" to 8, "август" to 8, "august" to 8,
            "сентября" to 9, "сентябрь" to 9, "september" to 9,
            "октября" to 10, "октябрь" to 10, "october" to 10,
            "ноября" to 11, "ноябрь" to 11, "november" to 11,
            "декабря" to 12, "декабрь" to 12, "december" to 12,
        )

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
