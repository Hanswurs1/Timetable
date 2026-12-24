package ru.school.timetable.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.alarm.AlarmContract
import ru.school.timetable.core.EnergyContract
import ru.school.timetable.data.prefs.AppSettings

class EnergyContractTest {

    @Test
    fun `wake lock budget never exceeds ten seconds`() {
        assertTrue(EnergyContract.MAX_WAKE_LOCK_MS <= 10_000L)
        assertEquals(10_000L, EnergyContract.MAX_WAKE_LOCK_MS)
        assertTrue(
            "signal duration must fit inside wake lock budget",
            EnergyContract.MAX_SIGNAL_DURATION_SECONDS * 1_000L <=
                EnergyContract.MAX_WAKE_LOCK_MS,
        )
    }

    @Test
    fun `signal duration is clamped to contract maximum`() {
        assertEquals(1, AppSettings(signalDurationSeconds = 0).effectiveSignalDurationSeconds)
        assertEquals(8, AppSettings().effectiveSignalDurationSeconds)
        assertEquals(10, AppSettings(signalDurationSeconds = 10).effectiveSignalDurationSeconds)
        assertEquals(10, AppSettings(signalDurationSeconds = 60).effectiveSignalDurationSeconds)
    }

    @Test
    fun `receiver wait and throttles match contract`() {
        assertTrue(EnergyContract.RECEIVER_START_WAIT_MS <= 400L)
        assertEquals(400L, EnergyContract.RECEIVER_START_WAIT_MS)
        assertEquals(60_000L, EnergyContract.UNLOCK_RECOVERY_THROTTLE_MS)
        assertEquals(60L, EnergyContract.SERVICE_RAISE_THROTTLE_SECONDS)
        assertEquals(30_000L, EnergyContract.UI_WATCHDOG_INTERVAL_MS)
        assertEquals(1_000L, EnergyContract.UI_CLOCK_TICK_MS)
    }

    @Test
    fun `signal rules are capped at sixteen pending intents`() {
        val settings = AppSettings(
            lessonEndOffsets = (1..59).toSet(),
            lessonStartOffsets = (1..59).toSet(),
            breakStartOffsets = (1..59).toSet(),
            breakEndOffsets = (1..59).toSet(),
        )

        assertEquals(EnergyContract.MAX_SIGNAL_RULES, settings.signalRules.size)
        assertEquals(EnergyContract.MAX_SIGNAL_RULES, AlarmContract.MAX_SIGNAL_RULES)
    }

    @Test
    fun `minute fallback is disabled by default`() {
        assertEquals(false, AppSettings().useMinuteFallback)
    }
}
