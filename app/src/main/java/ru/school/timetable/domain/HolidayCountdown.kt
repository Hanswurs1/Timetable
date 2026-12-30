package ru.school.timetable.domain

import ru.school.timetable.domain.model.HolidayRange
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Сегодняшний период каникул активного расписания и остаток дней до его конца. */
data class ActiveHolidayCountdown(
    val holidayId: String,
    val endDate: LocalDate,
    val endWeekday: DayOfWeek,
    val daysLeft: Int,
)

/**
 * Находит период каникул, содержащий [today]. Периоды вне сегодняшнего дня
 * игнорируются; если несколько периодов содержат сегодня, берётся тот, что
 * заканчивается позже.
 */
fun activeHolidayCountdown(
    holidays: List<HolidayRange>,
    today: LocalDate,
): ActiveHolidayCountdown? {
    val holiday = holidays
        .filter { it.contains(today) }
        .maxWithOrNull(compareBy<HolidayRange> { it.end }.thenBy { it.start })
        ?: return null
    val daysLeft = ChronoUnit.DAYS.between(today, holiday.end).toInt().coerceAtLeast(0)
    return ActiveHolidayCountdown(
        holidayId = holiday.id,
        endDate = holiday.end,
        endWeekday = holiday.end.dayOfWeek,
        daysLeft = daysLeft,
    )
}

/** Родительный падеж дня недели: фиксированная таблица из 7 строк. */
fun weekdayGenitiveRu(day: DayOfWeek): String = WEEKDAYS_GENITIVE_RU[day.value - 1]

private val WEEKDAYS_GENITIVE_RU = listOf(
    "понедельника",
    "вторника",
    "среды",
    "четверга",
    "пятницы",
    "субботы",
    "воскресенья",
)

private val WEEKDAYS_EN = listOf(
    "Monday",
    "Tuesday",
    "Wednesday",
    "Thursday",
    "Friday",
    "Saturday",
    "Sunday",
)

/** Склонение слова «день» для русского текста. */
fun holidayDaysWordRu(days: Int): String {
    val mod100 = days % 100
    if (mod100 in 11..14) return "дней"
    return when (days % 10) {
        1 -> "день"
        2, 3, 4 -> "дня"
        else -> "дней"
    }
}

/** Форма глагола «остаться» для русского текста. */
fun holidayDaysVerbRu(days: Int): String {
    val mod100 = days % 100
    return if (mod100 !in 11..14 && days % 10 == 1) "остался" else "осталось"
}

/**
 * Текст блока каникул на главном экране. Язык задаётся тегом локали
 * («ru» — русский, остальные — английский).
 */
fun formatHolidayCountdown(
    countdown: ActiveHolidayCountdown,
    languageTag: String = "ru",
): String {
    if (!languageTag.startsWith("ru", ignoreCase = true)) {
        val weekday = WEEKDAYS_EN[countdown.endWeekday.value - 1]
        return when (countdown.daysLeft) {
            0 -> "Holidays end today"
            1 -> "Holidays until $weekday, 1 day left"
            else -> "Holidays until $weekday, ${countdown.daysLeft} days left"
        }
    }
    if (countdown.daysLeft == 0) return "Каникулы заканчиваются сегодня"
    val weekday = weekdayGenitiveRu(countdown.endWeekday)
    return "Каникулы до $weekday, " +
        "${holidayDaysVerbRu(countdown.daysLeft)} ${countdown.daysLeft} " +
        holidayDaysWordRu(countdown.daysLeft)
}
