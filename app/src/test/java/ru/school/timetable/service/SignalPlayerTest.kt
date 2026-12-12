package ru.school.timetable.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SignalMode

class SignalPlayerTest {

    private fun willPlay(mode: SignalMode, vibrationEnabled: Boolean): Boolean =
        SignalPlayer.willPlay(
            settings = AppSettings(signalMode = mode, vibrationEnabled = vibrationEnabled),
            dndAllowed = true,
        )

    @Test
    fun `sound and vibration with vibration enabled plays`() {
        assertTrue(willPlay(SignalMode.SOUND_AND_VIBRATION, vibrationEnabled = true))
    }

    @Test
    fun `sound and vibration with vibration disabled still plays sound`() {
        assertTrue(willPlay(SignalMode.SOUND_AND_VIBRATION, vibrationEnabled = false))
    }

    @Test
    fun `vibration only with vibration enabled plays`() {
        assertTrue(willPlay(SignalMode.VIBRATION_ONLY, vibrationEnabled = true))
    }

    @Test
    fun `vibration only with vibration disabled is skipped`() {
        assertFalse(willPlay(SignalMode.VIBRATION_ONLY, vibrationEnabled = false))
    }

    @Test
    fun `silent with vibration enabled is skipped`() {
        assertFalse(willPlay(SignalMode.SILENT, vibrationEnabled = true))
    }

    @Test
    fun `silent with vibration disabled is skipped`() {
        assertFalse(willPlay(SignalMode.SILENT, vibrationEnabled = false))
    }

    @Test
    fun `dnd blocks every mode`() {
        SignalMode.entries.forEach { mode ->
            assertFalse(
                "$mode must be blocked by DND",
                SignalPlayer.willPlay(
                    settings = AppSettings(signalMode = mode, vibrationEnabled = true),
                    dndAllowed = false,
                ),
            )
        }
    }
}
