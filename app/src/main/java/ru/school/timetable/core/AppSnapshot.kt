package ru.school.timetable.core

import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SettingsRepository
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.Timetable

data class AppSnapshot(
    val timetable: Timetable,
    val settings: AppSettings,
) {
    fun engine(): ScheduleEngine = ScheduleEngine(timetable)
}

class SnapshotRepository(
    private val timetableRepository: TimetableRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun load(): AppSnapshot = AppSnapshot(
        timetable = timetableRepository.snapshot(),
        settings = settingsRepository.snapshot(),
    )
}
