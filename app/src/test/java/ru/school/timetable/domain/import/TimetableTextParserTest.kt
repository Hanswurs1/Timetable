package ru.school.timetable.domain.import

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TimetableTextParserTest {

    private val parser = TimetableTextParser()
    private val monday = LocalDate.of(2026, 12, 28)

    @Test
    fun `parses numbered lessons for the default day`() {
        val result = parser.parse(
            """
            |1. Математика 8:00-8:45
            |2) Русский язык 9:00–9:45
            |Физика 10:00 — 10:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(3, result.lessons.size)
        assertEquals(listOf("Математика", "Русский язык", "Физика"), result.lessons.map { it.lesson.title })
        assertEquals(listOf(1, 2, 3), result.lessons.map { it.lesson.number })
        assertEquals(8 * 60, result.lessons[0].lesson.startMinute)
        assertEquals(8 * 60 + 45, result.lessons[0].lesson.endMinute)
        assertEquals(DayOfWeek.MONDAY, result.lessons[0].dayOfWeek)
    }

    @Test
    fun `day headers switch the target day`() {
        val result = parser.parse(
            """
            |Понедельник
            |1. Алгебра 8:00-8:45
            |Вторник:
            |1. Геометрия 9:00-9:45
            |Ср
            |2. Физика 10:00-10:45
            """.trimMargin(),
            DayOfWeek.FRIDAY,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(
            listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY),
            result.lessons.map { it.dayOfWeek },
        )
        assertEquals(3, result.lessonsByDay().size)
    }

    @Test
    fun `missing numbers are assigned sequentially`() {
        val result = parser.parse(
            """
            |Математика 8:00-8:45
            |Русский язык 9:00-9:45
            """.trimMargin(),
            DayOfWeek.THURSDAY,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(listOf(1, 2), result.lessons.map { it.lesson.number })
    }

    @Test
    fun `duplicate lesson number is reported`() {
        val result = parser.parse(
            """
            |1. Математика 8:00-8:45
            |1. Физика 9:00-9:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
        )

        assertEquals(1, result.lessons.size)
        assertEquals(
            listOf(TimetableTextParser.IssueReason.DUPLICATE_NUMBER),
            result.issues.map { it.reason },
        )
        assertEquals(2, result.issues.single().lineNumber)
    }

    @Test
    fun `invalid and unparsed lines are reported without saving`() {
        val result = parser.parse(
            """
            |1. Математика 8:70-9:00
            |Просто текст без времени
            |2. Физика 10:00-9:00
            """.trimMargin(),
            DayOfWeek.MONDAY,
        )

        assertTrue(result.lessons.isEmpty())
        assertEquals(
            listOf(
                TimetableTextParser.IssueReason.INVALID_TIME,
                TimetableTextParser.IssueReason.UNPARSED,
                TimetableTextParser.IssueReason.INVALID_TIME,
            ),
            result.issues.map { it.reason },
        )
    }

    @Test
    fun `line without a title is reported`() {
        val result = parser.parse("8:00-8:45", DayOfWeek.MONDAY)

        assertTrue(result.lessons.isEmpty())
        assertEquals(
            TimetableTextParser.IssueReason.EMPTY_TITLE,
            result.issues.single().reason,
        )
    }

    @Test
    fun `comments and blank lines are ignored`() {
        val result = parser.parse(
            """
            |# Комментарий
            |
            |// ещё комментарий
            |1. Математика 8:00-8:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
        )

        assertEquals(1, result.lessons.size)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun `lessons are grouped and sorted by day and number`() {
        val result = parser.parse(
            """
            |Пятница
            |2. Физика 10:00-10:45
            |1. Алгебра 8:00-8:45
            |Понедельник
            |1. Математика 8:00-8:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
        )

        assertEquals(
            listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY, DayOfWeek.FRIDAY),
            result.lessons.map { it.dayOfWeek },
        )
        assertEquals(listOf(1, 2), result.lessonsByDay().getValue(DayOfWeek.FRIDAY).map { it.number })
    }

    @Test
    fun `midnight end time is accepted`() {
        val result = parser.parse("1. Вечер 23:00-24:00", DayOfWeek.MONDAY)

        assertTrue(result.issues.isEmpty())
        assertEquals(24 * 60, result.lessons.single().lesson.endMinute)
    }

    @Test
    fun `weekday headers get nearest upcoming dates`() {
        val result = parser.parse(
            """
            |Вторник:
            |1. Математика 8:00-8:45
            |Понедельник
            |1. Алгебра 8:00-8:45
            |Воскресенье
            |1. Физика 9:00-9:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
            monday,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(
            listOf(
                LocalDate.of(2026, 12, 28),
                LocalDate.of(2026, 12, 29),
                LocalDate.of(2027, 1, 3),
            ),
            result.lessons.map { it.date },
        )
        assertEquals(
            listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.SUNDAY),
            result.lessons.map { it.dayOfWeek },
        )
    }

    @Test
    fun `week text resolves monday through sunday to seven upcoming dates`() {
        val result = parser.parse(
            """
            |Понедельник
            |1. Математика 8:00-8:45
            |Вторник
            |1. Физика 8:00-8:45
            |Среда
            |1. Химия 8:00-8:45
            |Четверг
            |1. История 8:00-8:45
            |Пятница
            |1. Русский 8:00-8:45
            |Суббота
            |1. Музыка 8:00-8:45
            |Воскресенье
            |1. Рисование 8:00-8:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
            monday,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(
            (0L..6L).map { monday.plusDays(it) },
            result.lessonsByDate().keys.toList(),
        )
    }

    @Test
    fun `explicit date header wins over weekday`() {
        val numeric = parser.parse(
            """
            |Понедельник, 29.12
            |1. Математика 8:00-8:45
            |29 декабря
            |2. Физика 9:45-10:30
            """.trimMargin(),
            DayOfWeek.MONDAY,
            monday,
        )

        assertTrue(numeric.issues.isEmpty())
        assertEquals(
            listOf(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29)),
            numeric.lessons.map { it.date },
        )
        assertEquals(
            listOf(DayOfWeek.TUESDAY, DayOfWeek.TUESDAY),
            numeric.lessons.map { it.dayOfWeek },
        )
    }

    @Test
    fun `explicit date without year rolls over to next year when already passed`() {
        val result = parser.parse(
            """
            |1 января
            |1. Математика 8:00-8:45
            """.trimMargin(),
            DayOfWeek.MONDAY,
            monday,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(LocalDate.of(2027, 1, 1), result.lessons.single().date)
    }

    @Test
    fun `lessons without a header use default day resolved date`() {
        val result = parser.parse(
            "1. Математика 8:00-8:45",
            DayOfWeek.WEDNESDAY,
            monday,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(LocalDate.of(2026, 12, 30), result.lessons.single().date)
        assertEquals(false, result.lessons.single().fromHeader)
    }

    @Test
    fun `header days mark lessons as prefilled from header`() {
        val result = parser.parse(
            """
            |Вторник:
            |1. Математика 8:00-8:45
            |29 декабря
            |2. Физика 9:45-10:30
            """.trimMargin(),
            DayOfWeek.MONDAY,
            monday,
        )

        assertTrue(result.issues.isEmpty())
        assertEquals(listOf(true, true), result.lessons.map { it.fromHeader })
        assertEquals(
            listOf(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29)),
            result.lessons.map { it.date },
        )
    }
}
