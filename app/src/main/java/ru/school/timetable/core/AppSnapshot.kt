package ru.school.timetable.core

import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SettingsRepository
import ru.school.timetable.domain.CombinedScheduleEngine
import ru.school.timetable.domain.ScheduleEngine
import ru.school.timetable.domain.model.Timetable

data class AppSnapshot(
    val timetable: Timetable,
    val settings: AppSettings,
    val parallelTimetables: List<Timetable> = emptyList(),
) {
    fun engine(): ScheduleEngine = ScheduleEngine(timetable)

    fun combinedEngine(): CombinedScheduleEngine =
        CombinedScheduleEngine(timetable, parallelTimetables)
}

class SnapshotRepository(
    private val timetableRepository: TimetableRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun load(): AppSnapshot {
        val settings = settingsRepository.snapshot()
        val timetable = timetableRepository.snapshot()
        val parallel = timetableRepository.parallelSnapshots(
            parallelProfileIds = settings.parallelProfileIds,
            excludeProfileId = timetable.profileId,
        )
        return AppSnapshot(
            timetable = timetable,
            settings = settings,
            parallelTimetables = parallel,
        )
    }
}
