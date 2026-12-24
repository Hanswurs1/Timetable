package ru.school.timetable.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.service.LiveServiceAction
import ru.school.timetable.service.decideLiveServiceAction
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Контракт границ FGS: сервис разрешён только внутри активного окна
 * (start включительно, end исключительно) и никогда — ночью, на выходных
 * и в каникулы. Окно берётся из реального движка расписания.
 */
class FgsWindowContractTest {

    private val utc: ZoneId = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 12, 7)
    private val throttle = Duration.ofSeconds(60)

    private val firstLesson = Lesson(
        id = "l1",
        number = 1,
        title = "Алгебра",
        room = "204",
        startMinute = 8 * 60,
        endMinute = 8 * 60 + 45,
    )
    private val secondLesson = Lesson(
        id = "l2",
        number = 2,
        title = "Геометрия",
        room = "210",
        startMinute = 9 * 60,
        endMinute = 9 * 60 + 45,
    )

    private fun timetable(holidays: List<HolidayRange> = emptyList()): Timetable = Timetable(
        days = DayOfWeek.values().associateWith { day ->
            DaySchedule(
                dayOfWeek = day,
                isDayOff = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
                lessons = listOf(firstLesson, secondLesson),
            )
        },
        holidays = holidays,
        alternatingWeeksEnabled = false,
        weekAStartMonday = monday,
    )

    private fun instantAt(date: LocalDate, hour: Int, minute: Int = 0, zone: ZoneId = utc): Instant =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute))
            .atZone(zone)
            .toInstant()

    private fun actionAt(
        engine: ScheduleEngine,
        now: Instant,
        zone: ZoneId = utc,
        paddingMinutes: Int = 15,
    ): LiveServiceAction {
        val window = engine.nextActiveWindow(now, zone, paddingMinutes)
        return decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = null,
            throttle = throttle,
        )
    }

    @Test
    fun `service is allowed only inside inclusive start and exclusive end`() {
        val engine = ScheduleEngine(timetable())
        val window = engine.nextActiveWindow(instantAt(monday, 7), utc, paddingMinutes = 15)

        assertEquals(instantAt(monday, 7, 45), window?.start)
        assertEquals(instantAt(monday, 9, 45), window?.end)

        assertEquals(
            LiveServiceAction.STOP,
            actionAt(engine, window!!.start.minusMillis(1)),
        )
        assertEquals(LiveServiceAction.RAISE, actionAt(engine, window.start))
        assertTrue(window.contains(window.start))
        assertFalse(window.contains(window.end))
        assertEquals(
            LiveServiceAction.RAISE,
            actionAt(engine, window.end.minusMillis(1)),
        )
        assertEquals(LiveServiceAction.STOP, actionAt(engine, window.end))
    }

    @Test
    fun `service is stopped at night and on weekends`() {
        val engine = ScheduleEngine(timetable())

        assertEquals(
            LiveServiceAction.STOP,
            actionAt(engine, instantAt(monday, 23, 0)),
        )
        assertEquals(
            LiveServiceAction.STOP,
            actionAt(engine, instantAt(monday, 3, 0)),
        )
        val saturday = LocalDate.of(2026, 12, 12)
        assertEquals(
            LiveServiceAction.STOP,
            actionAt(engine, instantAt(saturday, 10, 0)),
        )
    }

    @Test
    fun `holiday never starts the service`() {
        val holiday = HolidayRange(
            id = "h1",
            title = "Зимние каникулы",
            start = monday,
            end = monday.plusDays(2),
        )
        val engine = ScheduleEngine(timetable(holidays = listOf(holiday)))

        for (dayOffset in 0..2) {
            val date = monday.plusDays(dayOffset.toLong())
            assertEquals(
                "Holiday $date must not raise FGS",
                LiveServiceAction.STOP,
                actionAt(engine, instantAt(date, 8, 30)),
            )
        }
    }

    @Test
    fun `window boundaries are computed in the supplied timezone`() {
        val zone = ZoneId.of("Europe/Moscow")
        val engine = ScheduleEngine(timetable())
        val window = engine.nextActiveWindow(instantAt(monday, 5, zone = zone), zone, 15)

        assertEquals(instantAt(monday, 7, 45, zone), window?.start)
        assertEquals(instantAt(monday, 9, 45, zone), window?.end)
        assertEquals(Instant.parse("2026-12-07T04:45:00Z"), window?.start)
        assertEquals(Instant.parse("2026-12-07T06:45:00Z"), window?.end)
        assertEquals(LiveServiceAction.STOP, actionAt(engine, window!!.start.minusMillis(1), zone))
        assertEquals(LiveServiceAction.RAISE, actionAt(engine, window.start, zone))
        assertEquals(LiveServiceAction.STOP, actionAt(engine, window.end, zone))
    }

    @Test
    fun `no active school day means no window and no service`() {
        val empty = timetable().copy(
            days = DayOfWeek.values().associateWith { day ->
                DaySchedule(dayOfWeek = day, isDayOff = true, lessons = emptyList())
            },
        )
        val engine = ScheduleEngine(empty)

        assertEquals(
            LiveServiceAction.STOP,
            actionAt(engine, instantAt(monday, 10, 0)),
        )
    }
}
