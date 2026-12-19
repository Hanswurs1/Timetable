package ru.school.timetable.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.data.ReminderProfileHomework
import ru.school.timetable.domain.model.Homework
import java.time.LocalDate

class HomeworkReminderContentTest {

    private val today = LocalDate.of(2026, 12, 19)
    private val tomorrow = today.plusDays(1)

    private val formatLine: (String?, String, String) -> String = { profile, subject, title ->
        if (profile == null) "$subject — $title" else "$profile · $subject — $title"
    }
    private val formatCounter: (String, Int, Int) -> String = { profile, dueToday, dueTomorrow ->
        "$profile: $dueToday/$dueTomorrow"
    }

    @Test
    fun `one profile keeps lines without profile names or counters`() {
        val active = profile(
            id = "main",
            name = "Школа",
            sortOrder = 0,
            active = true,
            items = listOf(
                homework("h1", "Математика", today),
                homework("h2", "Физика", tomorrow),
                homework("h3", "История", today, done = true),
                homework("h4", "Биология", today.plusDays(2)),
            ),
        )

        val content = buildHomeworkReminderContent(
            profiles = listOf(active),
            today = today,
            includeParallel = true,
            formatLine = formatLine,
            formatProfileCounter = formatCounter,
        )!!

        assertFalse(content.showProfileNames)
        assertEquals(1, content.dueToday)
        assertEquals(1, content.dueTomorrow)
        assertEquals(listOf("Математика — h1", "Физика — h2"), content.lines)
        assertTrue(content.profileCounters.isEmpty())
    }

    @Test
    fun `several profiles put active first then parallel by sort order with named lines and counters`() {
        val active = profile(
            id = "main",
            name = "Школа",
            sortOrder = 0,
            active = true,
            items = listOf(homework("a", "Математика", today)),
        )
        val second = profile(
            id = "music",
            name = "Музыка",
            sortOrder = 2,
            active = false,
            items = listOf(homework("c", "Сольфеджио", today)),
        )
        val first = profile(
            id = "tutor",
            name = "Репетитор",
            sortOrder = 1,
            active = false,
            items = listOf(
                homework("b1", "Английский", tomorrow),
                homework("b2", "Английский", today),
            ),
        )

        val content = buildHomeworkReminderContent(
            profiles = listOf(second, first, active),
            today = today,
            includeParallel = true,
            formatLine = formatLine,
            formatProfileCounter = formatCounter,
        )!!

        assertTrue(content.showProfileNames)
        assertEquals(3, content.dueToday)
        assertEquals(1, content.dueTomorrow)
        assertEquals(
            listOf(
                "Школа · Математика — a",
                "Репетитор · Английский — b2",
                "Репетитор · Английский — b1",
                "Музыка · Сольфеджио — c",
            ),
            content.lines,
        )
        assertEquals(
            listOf("Школа: 1/0", "Репетитор: 1/1", "Музыка: 1/0"),
            content.profileCounters,
        )
    }

    @Test
    fun `empty parallel profiles are ignored and do not add names`() {
        val active = profile(
            id = "main",
            name = "Школа",
            sortOrder = 0,
            active = true,
            items = listOf(homework("a", "Математика", today)),
        )
        val empty = profile(
            id = "music",
            name = "Музыка",
            sortOrder = 1,
            active = false,
            items = listOf(
                homework("c1", "Сольфеджио", today, done = true),
                homework("c2", "Хор", today.minusDays(1)),
            ),
        )

        val content = buildHomeworkReminderContent(
            profiles = listOf(active, empty),
            today = today,
            includeParallel = true,
            formatLine = formatLine,
            formatProfileCounter = formatCounter,
        )!!

        assertFalse(content.showProfileNames)
        assertEquals(listOf("Математика — a"), content.lines)
        assertTrue(content.profileCounters.isEmpty())
    }

    @Test
    fun `disabled switch ignores parallel homework`() {
        val active = profile(
            id = "main",
            name = "Школа",
            sortOrder = 0,
            active = true,
            items = listOf(homework("a", "Математика", today)),
        )
        val parallel = profile(
            id = "music",
            name = "Музыка",
            sortOrder = 1,
            active = false,
            items = listOf(
                homework("c1", "Сольфеджио", today),
                homework("c2", "Хор", tomorrow),
            ),
        )

        val content = buildHomeworkReminderContent(
            profiles = listOf(active, parallel),
            today = today,
            includeParallel = false,
            formatLine = formatLine,
            formatProfileCounter = formatCounter,
        )!!

        assertFalse(content.showProfileNames)
        assertEquals(1, content.dueToday)
        assertEquals(0, content.dueTomorrow)
        assertEquals(listOf("Математика — a"), content.lines)
        assertTrue(content.profileCounters.isEmpty())

        val emptyActive = active.copy(homework = emptyList())
        assertNull(
            buildHomeworkReminderContent(
                profiles = listOf(emptyActive, parallel),
                today = today,
                includeParallel = false,
                formatLine = formatLine,
                formatProfileCounter = formatCounter,
            ),
        )
    }

    private fun profile(
        id: String,
        name: String,
        sortOrder: Int,
        active: Boolean,
        items: List<Homework>,
    ) = ReminderProfileHomework(
        profileId = id,
        profileName = name,
        sortOrder = sortOrder,
        isActive = active,
        homework = items,
    )

    private fun homework(
        id: String,
        subject: String,
        due: LocalDate,
        done: Boolean = false,
    ) = Homework(
        id = id,
        date = today,
        lessonNumber = 1,
        subject = subject,
        title = id,
        dueDate = due,
        done = done,
    )
}
