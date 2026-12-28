package ru.school.timetable.domain.import

import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.ImportLesson
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.WeekParity
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

/** Заметка разовой замены, создающейся при импорте текста на дату. */
const val IMPORT_TO_DATE_NOTE = "Импорт"

/**
 * Предлагаемая дата для дня недели из текста: ближайший наступающий день
 * с этим днём недели, считая от [today]. Сегодняшний день недели даёт offset 0.
 * Явная дата из текста имеет приоритет над днём недели.
 */
fun resolveDate(
    weekday: DayOfWeek,
    today: LocalDate,
    explicitDate: LocalDate? = null,
): LocalDate {
    if (explicitDate != null) return explicitDate
    val offset = (weekday.value - today.dayOfWeek.value + 7) % 7
    return today.plusDays(offset.toLong())
}

/**
 * Чистая логика импорта текста на конкретную дату: собирает DateOverride
 * (CUSTOM_DAY), не трогая неделю и звонки. Источник уроков — день недели
 * этой даты; если такого дня в тексте нет — первый непустой список.
 * Persistence остаётся за репозиторием (saveCustomDay).
 */
object ImportToDate {

    fun buildOverride(
        date: LocalDate,
        lessonsByDay: Map<DayOfWeek, List<ImportLesson>>,
        shift: Shift,
    ): DateOverride {
        val source = lessonsByDay[date.dayOfWeek]?.takeIf { it.isNotEmpty() }
            ?: lessonsByDay.values.firstOrNull { it.isNotEmpty() }
            ?: error("Nothing to import")
        require(source.map { it.number }.distinct().size == source.size) {
            "Duplicate lesson numbers for $date"
        }
        source.forEach { lesson ->
            require(lesson.number in 1..20) { "Invalid lesson number" }
            require(lesson.title.isNotBlank()) { "Lesson title is blank" }
            require(
                lesson.startMinute in 0..1439 &&
                    lesson.endMinute in 1..1440 &&
                    lesson.endMinute > lesson.startMinute,
            ) { "Invalid lesson time" }
        }
        val lessons = source.sortedBy { it.number }.map { lesson ->
            Lesson(
                id = UUID.randomUUID().toString(),
                number = lesson.number,
                title = lesson.title.trim(),
                startMinute = lesson.startMinute,
                endMinute = lesson.endMinute,
                shift = shift,
                parity = WeekParity.EVERY,
            )
        }
        return DateOverride(
            date = date,
            kind = DateOverrideKind.CUSTOM_DAY,
            note = IMPORT_TO_DATE_NOTE,
            lessons = lessons,
        )
    }
}
