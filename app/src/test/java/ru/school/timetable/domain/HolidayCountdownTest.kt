package ru.school.timetable.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.HolidayScope
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.holidayScopeAppliesTo
import java.time.DayOfWeek
import java.time.LocalDate

class HolidayCountdownTest {

    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = monday.plusDays(1)
    private val wednesday = monday.plusDays(2)
    private val thursday = monday.plusDays(3)
    private val friday = monday.plusDays(4)
    private val saturday = monday.plusDays(5)
    private val sunday = monday.plusDays(6)

    private fun countdown(
        endWeekday: DayOfWeek,
        daysLeft: Int,
    ) = ActiveHolidayCountdown(
        holidayId = "h1",
        endDate = monday.plusDays(daysLeft.toLong()),
        endWeekday = endWeekday,
        daysLeft = daysLeft,
    )

    @Test
    fun `countdown text for zero days ends today`() {
        assertEquals(
            "Каникулы заканчиваются сегодня",
            formatHolidayCountdown(countdown(DayOfWeek.MONDAY, 0), "ru"),
        )
    }

    @Test
    fun `countdown text for one day uses singular verb and day word`() {
        assertEquals(
            "Каникулы до понедельника, остался 1 день",
            formatHolidayCountdown(countdown(DayOfWeek.MONDAY, 1), "ru"),
        )
    }

    @Test
    fun `countdown text for two days uses genitive singular`() {
        assertEquals(
            "Каникулы до вторника, осталось 2 дня",
            formatHolidayCountdown(countdown(DayOfWeek.TUESDAY, 2), "ru"),
        )
    }

    @Test
    fun `countdown text for five days uses genitive plural`() {
        assertEquals(
            "Каникулы до субботы, осталось 5 дней",
            formatHolidayCountdown(countdown(DayOfWeek.SATURDAY, 5), "ru"),
        )
    }

    @Test
    fun `countdown text for eleven days keeps plural after eleven`() {
        assertEquals(
            "Каникулы до пятницы, осталось 11 дней",
            formatHolidayCountdown(countdown(DayOfWeek.FRIDAY, 11), "ru"),
        )
    }

    @Test
    fun `countdown text for twenty one days uses singular day word`() {
        assertEquals(
            "Каникулы до понедельника, остался 21 день",
            formatHolidayCountdown(countdown(DayOfWeek.MONDAY, 21), "ru"),
        )
    }

    @Test
    fun `weekday genitive table has fixed seven forms`() {
        val expected = listOf(
            DayOfWeek.MONDAY to "понедельника",
            DayOfWeek.TUESDAY to "вторника",
            DayOfWeek.WEDNESDAY to "среды",
            DayOfWeek.THURSDAY to "четверга",
            DayOfWeek.FRIDAY to "пятницы",
            DayOfWeek.SATURDAY to "субботы",
            DayOfWeek.SUNDAY to "воскресенья",
        )
        expected.forEach { (day, text) ->
            assertEquals("неверная форма для $day", text, weekdayGenitiveRu(day))
        }
    }

    @Test
    fun `active countdown counts whole days from fixed today to holiday end`() {
        val holiday = HolidayRange("h1", "Зимние", monday, saturday)
        val result = activeHolidayCountdown(listOf(holiday), wednesday)
        assertNotNull(result)
        assertEquals("h1", result!!.holidayId)
        assertEquals(saturday, result.endDate)
        assertEquals(DayOfWeek.SATURDAY, result.endWeekday)
        assertEquals(3, result.daysLeft)
        assertEquals(
            "Каникулы до субботы, осталось 3 дня",
            formatHolidayCountdown(result, "ru"),
        )
    }

    @Test
    fun `countdown is zero on the last holiday day`() {
        val holiday = HolidayRange("h1", "Зимние", monday, wednesday)
        val result = activeHolidayCountdown(listOf(holiday), wednesday)
        assertEquals(0, result?.daysLeft)
        assertEquals(
            "Каникулы заканчиваются сегодня",
            formatHolidayCountdown(result!!, "ru"),
        )
    }

    @Test
    fun `countdown is absent outside holidays`() {
        val holiday = HolidayRange("h1", "Зимние", monday, wednesday)
        assertNull(activeHolidayCountdown(listOf(holiday), sunday))
        assertNull(activeHolidayCountdown(listOf(holiday), monday.minusDays(1)))
        assertNull(activeHolidayCountdown(emptyList(), monday))
    }

    @Test
    fun `countdown picks period containing today among several periods`() {
        val past = HolidayRange("past", "Осенние", monday.minusDays(10), monday.minusDays(8))
        val current = HolidayRange("current", "Зимние", monday, wednesday)
        val future = HolidayRange("future", "Весенние", monday.plusDays(20), monday.plusDays(27))

        val result = activeHolidayCountdown(listOf(past, current, future), tuesday)
        assertNotNull(result)
        assertEquals("current", result!!.holidayId)
        assertEquals(1, result.daysLeft)
    }

    @Test
    fun `countdown picks containing period with latest end when periods overlap`() {
        val short = HolidayRange("short", "Короткие", monday, tuesday)
        val long = HolidayRange("long", "Длинные", tuesday, friday)

        val result = activeHolidayCountdown(listOf(short, long), tuesday)
        assertNotNull(result)
        assertEquals("long", result!!.holidayId)
        assertEquals(3, result.daysLeft)
    }

    @Test
    fun `holiday scope applies active only to owner and both to any schedule`() {
        assertTrue(holidayScopeAppliesTo(HolidayScope.ACTIVE, "main", "main"))
        assertTrue(!holidayScopeAppliesTo(HolidayScope.ACTIVE, "main", "music"))
        assertTrue(holidayScopeAppliesTo(HolidayScope.BOTH, "main", "main"))
        assertTrue(holidayScopeAppliesTo(HolidayScope.BOTH, "main", "music"))
    }

    @Test
    fun `holiday in one schedule does not hide lessons in another`() {
        val holiday = HolidayRange("h1", "Зимние", monday, wednesday)
        val active = timetable("main", listOf(holiday))
        val other = timetable("music", emptyList())

        val activeDay = ScheduleEngine(active).effectiveDay(tuesday)
        val otherDay = ScheduleEngine(other).effectiveDay(tuesday)

        assertEquals(DayKind.HOLIDAY, activeDay.kind)
        assertTrue(activeDay.lessons.isEmpty())
        assertEquals(DayKind.SCHOOL_DAY, otherDay.kind)
        assertEquals(1, otherDay.lessons.size)
    }

    @Test
    fun `both schedules receive shared holiday through scope helper`() {
        val ownerId = "main"
        val holiday = HolidayRange("h1", "Общие", monday, wednesday)
        val profiles = listOf("main", "music")
        val timetables = profiles.associateWith { targetId ->
            val applies = holidayScopeAppliesTo(HolidayScope.BOTH, ownerId, targetId)
            timetable(targetId, if (applies) listOf(holiday) else emptyList())
        }

        profiles.forEach { profileId ->
            val day = ScheduleEngine(timetables.getValue(profileId)).effectiveDay(tuesday)
            assertEquals(DayKind.HOLIDAY, day.kind)
            assertTrue(day.lessons.isEmpty())
        }
    }

    private fun timetable(profileId: String, holidays: List<HolidayRange>): Timetable {
        val lesson = Lesson(
            id = "l1",
            number = 1,
            title = "Алгебра",
            startMinute = 8 * 60,
            endMinute = 8 * 60 + 45,
        )
        return Timetable(
            days = DayOfWeek.values().associateWith { day ->
                DaySchedule(
                    dayOfWeek = day,
                    isDayOff = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
                    lessons = listOf(lesson),
                )
            },
            holidays = holidays,
            profileId = profileId,
        )
    }
}
