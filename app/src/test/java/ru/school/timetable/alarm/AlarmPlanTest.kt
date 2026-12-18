package ru.school.timetable.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.domain.model.SignalOccurrence
import ru.school.timetable.domain.model.SignalRule
import java.time.Instant
import java.time.LocalDate

class AlarmPlanTest {

    private val date = LocalDate.of(2026, 12, 14)

    @Test
    fun `lesson start and break end at the same instant produce one signal`() {
        val start = signal(0, SignalKind.LESSON_START, "2026-12-14T08:59:00Z")
        val breakEnd = signal(1, SignalKind.BREAK_END, "2026-12-14T08:59:00Z")

        val deduped = dedupeSignalsByTime(listOf(breakEnd, start))

        assertEquals(1, deduped.size)
        assertEquals(SignalKind.LESSON_START, deduped.single().rule.kind)
    }

    @Test
    fun `lesson end and break start at the same instant produce one signal`() {
        val end = signal(0, SignalKind.LESSON_END, "2026-12-14T08:45:00Z")
        val breakStart = signal(1, SignalKind.BREAK_START, "2026-12-14T08:45:00Z")

        val deduped = dedupeSignalsByTime(listOf(breakStart, end))

        assertEquals(1, deduped.size)
        assertEquals(SignalKind.LESSON_END, deduped.single().rule.kind)
    }

    @Test
    fun `signals at different instants are all kept and sorted`() {
        val later = signal(0, SignalKind.LESSON_START, "2026-12-14T09:59:00Z")
        val earlier = signal(1, SignalKind.LESSON_END, "2026-12-14T08:59:00Z")

        val deduped = dedupeSignalsByTime(listOf(later, earlier))

        assertEquals(2, deduped.size)
        assertTrue(deduped[0].occurrence.time.isBefore(deduped[1].occurrence.time))
    }

    @Test
    fun `three rules at the same instant collapse to a single alarm`() {
        val signals = listOf(
            signal(0, SignalKind.BREAK_END, "2026-12-14T08:59:00Z"),
            signal(1, SignalKind.LESSON_START, "2026-12-14T08:59:00Z"),
            signal(2, SignalKind.BREAK_END, "2026-12-14T08:59:00Z"),
        )

        assertEquals(1, dedupeSignalsByTime(signals).size)
    }

    private fun signal(slot: Int, kind: SignalKind, time: String): PlannedSignal {
        val rule = SignalRule(kind, offsetMinutes = 1)
        return PlannedSignal(
            slot = slot,
            rule = rule,
            occurrence = SignalOccurrence(
                time = Instant.parse(time),
                date = date,
                rule = rule,
            ),
        )
    }
}
