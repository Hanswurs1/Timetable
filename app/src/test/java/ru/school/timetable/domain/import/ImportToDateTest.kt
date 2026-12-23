package ru.school.timetable.domain.import

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.ImportLesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.WeekParity
import java.time.DayOfWeek
import java.time.LocalDate

class ImportToDateTest {

    private val mondayLesson = ImportLesson(
        number = 2,
        title = "  Алгебра  ",
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
    )
    private val wednesdayLesson = ImportLesson(
        number = 1,
        title = "Физика",
        startMinute = 9 * 60,
        endMinute = 9 * 60 + 45,
    )

    private val wednesday: LocalDate = LocalDate.of(2026, 12, 23) // среда

    @Test
    fun `builds a custom day override for the date`() {
        val override = ImportToDate.buildOverride(
            date = wednesday,
            lessonsByDay = mapOf(DayOfWeek.WEDNESDAY to listOf(wednesdayLesson)),
            shift = Shift.FIRST,
        )

        assertEquals(wednesday, override.date)
        assertEquals(DateOverrideKind.CUSTOM_DAY, override.kind)
        assertEquals(IMPORT_TO_DATE_NOTE, override.note)
        assertEquals(1, override.lessons.size)
        val lesson = override.lessons.single()
        assertEquals(1, lesson.number)
        assertEquals("Физика", lesson.title)
        assertEquals(Shift.FIRST, lesson.shift)
        assertEquals(WeekParity.EVERY, lesson.parity)
        assertTrue(lesson.isValid)
        assertTrue(lesson.id.isNotBlank())
    }

    @Test
    fun `takes lessons of the date day of week`() {
        val override = ImportToDate.buildOverride(
            date = wednesday,
            lessonsByDay = mapOf(
                DayOfWeek.MONDAY to listOf(mondayLesson),
                DayOfWeek.WEDNESDAY to listOf(wednesdayLesson),
            ),
            shift = Shift.SECOND,
        )

        assertEquals(listOf("Физика"), override.lessons.map { it.title })
        assertEquals(Shift.SECOND, override.lessons.single().shift)
    }

    @Test
    fun `falls back to the first non-empty day when date day is missing`() {
        val override = ImportToDate.buildOverride(
            date = wednesday,
            lessonsByDay = mapOf(
                DayOfWeek.MONDAY to emptyList(),
                DayOfWeek.TUESDAY to listOf(mondayLesson),
            ),
            shift = Shift.FIRST,
        )

        assertEquals(listOf("Алгебра"), override.lessons.map { it.title })
        // Разворот в исходном порядке: сортировка только по номеру урока.
        assertEquals(listOf(2), override.lessons.map { it.number })
        assertEquals("Алгебра", override.lessons.single().title.trim())
    }

    @Test
    fun `sorts lessons by number and keeps ids unique`() {
        val first = ImportLesson(3, "История", 10 * 60, 10 * 60 + 45)
        val second = ImportLesson(1, "Математика", 8 * 60, 8 * 60 + 45)

        val override = ImportToDate.buildOverride(
            date = wednesday,
            lessonsByDay = mapOf(DayOfWeek.WEDNESDAY to listOf(first, second)),
            shift = Shift.FIRST,
        )

        assertEquals(listOf(1, 3), override.lessons.map { it.number })
        assertNotEquals(override.lessons[0].id, override.lessons[1].id)
    }

    @Test
    fun `fails when there is nothing to import`() {
        try {
            ImportToDate.buildOverride(wednesday, emptyMap(), Shift.FIRST)
            fail("Expected failure for empty lessonsByDay")
        } catch (expected: IllegalStateException) {
            assertEquals("Nothing to import", expected.message)
        }
    }

    @Test
    fun `rejects duplicate lesson numbers`() {
        val duplicate = ImportLesson(1, "Математика", 8 * 60, 8 * 60 + 45)
        try {
            ImportToDate.buildOverride(
                date = wednesday,
                lessonsByDay = mapOf(DayOfWeek.WEDNESDAY to listOf(duplicate, duplicate.copy(title = "Физика"))),
                shift = Shift.FIRST,
            )
            fail("Expected failure for duplicate numbers")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Duplicate"))
        }
    }

    @Test
    fun `rejects invalid lesson time`() {
        val invalid = ImportLesson(1, "Математика", 9 * 60, 8 * 60)
        try {
            ImportToDate.buildOverride(
                date = wednesday,
                lessonsByDay = mapOf(DayOfWeek.WEDNESDAY to listOf(invalid)),
                shift = Shift.FIRST,
            )
            fail("Expected failure for invalid time")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Invalid lesson time", expected.message)
        }
    }

    @Test
    fun `rejects out of range lesson number`() {
        val invalid = ImportLesson(21, "Математика", 8 * 60, 8 * 60 + 45)
        try {
            ImportToDate.buildOverride(
                date = wednesday,
                lessonsByDay = mapOf(DayOfWeek.WEDNESDAY to listOf(invalid)),
                shift = Shift.FIRST,
            )
            fail("Expected failure for lesson number 21")
        } catch (expected: IllegalArgumentException) {
            assertEquals("Invalid lesson number", expected.message)
        }
    }
}
