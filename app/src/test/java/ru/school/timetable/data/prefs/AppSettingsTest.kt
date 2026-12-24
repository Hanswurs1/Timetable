package ru.school.timetable.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.domain.model.SignalRule

class AppSettingsTest {

    @Test
    fun `default rules warn one minute before lesson start and end`() {
        val rules = AppSettings().signalRules
        assertEquals(2, rules.size)
        assertTrue(SignalRule(SignalKind.LESSON_END, 1) in rules)
        assertTrue(SignalRule(SignalKind.LESSON_START, 1) in rules)
    }

    @Test
    fun `rule list is filtered sorted deduplicated and capped`() {
        val settings = AppSettings(
            lessonEndOffsets = setOf(10, 1, 1, 70, 0),
            lessonStartOffsets = setOf(3, 2),
            breakStartOffsets = setOf(5, 4),
            breakEndOffsets = setOf(7, 6),
        )
        val rules = settings.signalRules

        assertEquals(8, rules.size)
        assertEquals(rules.sortedWith(compareBy({ it.kind.ordinal }, { it.offsetMinutes })), rules)
        assertEquals(listOf(1, 10), rules.filter { it.kind == SignalKind.LESSON_END }.map { it.offsetMinutes })
        assertFalse(rules.any { it.offsetMinutes == 70 || it.offsetMinutes == 0 })

        val tooMany = AppSettings(
            lessonEndOffsets = setOf(1, 2, 3, 4, 5),
            lessonStartOffsets = setOf(6, 7, 8, 9, 10),
            breakStartOffsets = setOf(11, 12, 13, 14, 15),
            breakEndOffsets = setOf(16, 17, 18, 19, 20),
        )
        assertEquals(16, tooMany.signalRules.size)
    }

    @Test
    fun `window padding covers the largest warning offset`() {
        val settings = AppSettings(
            windowPaddingMinutes = 15,
            lessonStartOffsets = setOf(10),
            lessonEndOffsets = setOf(1),
        )
        assertEquals(15, settings.effectiveWindowPaddingMinutes)

        val larger = settings.copy(windowPaddingMinutes = 30)
        assertEquals(30, larger.effectiveWindowPaddingMinutes)

        val clamped = AppSettings(
            windowPaddingMinutes = 15,
            lessonStartOffsets = setOf(59),
        )
        assertEquals(61, clamped.effectiveWindowPaddingMinutes)
    }

    @Test
    fun `timer preview defaults to one hour and treats zero as always`() {
        val settings = AppSettings()
        assertEquals(60, settings.timerPreviewMinutes)
        assertFalse(settings.timerPreviewAlways)
        assertEquals(60, settings.timerPreviewThresholdMinutes)
        assertTrue(settings.copy(timerPreviewMinutes = 0).timerPreviewAlways)
        assertEquals(0, AppSettings(timerPreviewMinutes = 0).timerPreviewThresholdMinutes)
    }

    @Test
    fun `parallel homework reminders default to enabled`() {
        assertTrue(AppSettings().parallelHomeworkRemindersEnabled)
    }

    @Test
    fun `battery optimization confirmation defaults to false and copies`() {
        assertFalse(AppSettings().batteryOptimizationConfirmed)
        assertTrue(AppSettings(batteryOptimizationConfirmed = true).batteryOptimizationConfirmed)
        assertTrue(AppSettings().copy(batteryOptimizationConfirmed = true).batteryOptimizationConfirmed)
    }

    @Test
    fun `signal duration is hard capped at ten seconds`() {
        assertEquals(1, AppSettings(signalDurationSeconds = -10).effectiveSignalDurationSeconds)
        assertEquals(10, AppSettings(signalDurationSeconds = 99).effectiveSignalDurationSeconds)
        assertEquals(8, AppSettings().effectiveSignalDurationSeconds)
    }

    @Test
    fun `silent mode disables all signals regardless of vibration`() {
        assertTrue(
            AppSettings(
                signalMode = SignalMode.SILENT,
                vibrationEnabled = false,
            ).signalsFullyDisabled,
        )
        assertTrue(
            AppSettings(
                signalMode = SignalMode.SILENT,
                vibrationEnabled = true,
            ).signalsFullyDisabled,
        )
        assertTrue(
            AppSettings(
                signalMode = SignalMode.VIBRATION_ONLY,
                vibrationEnabled = false,
            ).signalsFullyDisabled,
        )
        assertFalse(
            AppSettings(
                signalMode = SignalMode.VIBRATION_ONLY,
                vibrationEnabled = true,
            ).signalsFullyDisabled,
        )
        assertFalse(
            AppSettings(
                signalMode = SignalMode.SOUND_AND_VIBRATION,
                vibrationEnabled = false,
            ).signalsFullyDisabled,
        )
    }
}
