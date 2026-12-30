package ru.school.timetable.ui

import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.school.timetable.TimetableApp
import ru.school.timetable.alarm.AlarmPlan
import ru.school.timetable.core.AppLog
import ru.school.timetable.core.AppSnapshot
import ru.school.timetable.core.EnergyContract
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.DayTemplate
import ru.school.timetable.data.ProfileTimetable
import ru.school.timetable.data.WeekTemplatePayload
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.AppLanguage
import ru.school.timetable.data.prefs.AppLocale
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SignalMode
import ru.school.timetable.data.prefs.ThemeMode
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.HolidayScope
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.ImportLesson
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.LessonNote
import ru.school.timetable.domain.model.ScheduleProfile
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Teacher
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekTemplate
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

data class DiagnosticsUiData(
    val snapshot: AppSnapshot,
    val plan: AlarmPlan,
    val schoolDate: LocalDate?,
    val lessonCount: Int,
    val estimatedWakeupsPerDay: Int,
)

/**
 * Единственная ViewModel приложения. Энергетический контракт реализуется не
 * здесь, а в AlarmScheduler/TimetableService; эта VM только сохраняет данные и
 * пересобирает план после изменений. Никаких таймеров в фоне нет.
 */
class MainViewModel(
    private val app: TimetableApp,
    val timeProvider: TimeProvider = app.container.timeProvider,
) : ViewModel() {

    private val container = app.container
    private val timetableRepository = container.timetableRepository
    private val settingsRepository = container.settingsRepository

    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        // Язык читается синхронно, чтобы не мигнуть системным языком до первого
        // emission из DataStore и не вызвать лишний recreate Activity.
        initialValue = AppSettings(language = AppLocale.read(app)),
    )

    val timetable: StateFlow<Timetable?> = timetableRepository.timetable.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    val templates: StateFlow<List<DayTemplate>> = timetableRepository.templates.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val profiles: StateFlow<List<ScheduleProfile>> = timetableRepository.profiles.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val allTimetables: StateFlow<List<ProfileTimetable>> = timetableRepository.allTimetables.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val homework: StateFlow<List<Homework>> = timetableRepository.homework.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val notes: StateFlow<List<LessonNote>> = timetableRepository.notes.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val teachers: StateFlow<List<Teacher>> = timetableRepository.teachers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    val weekTemplates: StateFlow<List<WeekTemplate>> = timetableRepository.weekTemplates.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList(),
    )

    init {
        viewModelScope.launch {
            runCatching { timetableRepository.ensureInitialized() }
                .onFailure { AppLog.w(TAG, "Timetable initialization failed", it) }
        }
        // Любое изменение расписания или настроек пересобирает alarm-план и
        // приводит FGS в соответствие с актуальным окном. Collect идёт только
        // пока процесс/VM живы; это не фоновый цикл. immediate=false: UI-флаги
        // (тема, язык и т.п.) не должны перезаписывать
        // активный setAlarmClock на now + 2s; immediate=true остаётся у явных
        // правок расписания (mutateSchedule) и импорта резервной копии.
        viewModelScope.launch {
            combine(
                timetableRepository.timetable,
                settingsRepository.settings,
            ) { _, _ -> Unit }.collect {
                runCatching { refreshLiveState(immediate = false) }
                    .onFailure { AppLog.w(TAG, "Live refresh after flow change failed", it) }
            }
        }
    }

    fun completeOnboarding(
        firstLessonMinute: Int,
        lessonDurationMinutes: Int,
        breakDurationMinutes: Int,
        onComplete: () -> Unit,
    ) {
        viewModelScope.launch {
            val result = mutateSchedule("complete onboarding") {
                timetableRepository.ensureInitialized()
                timetableRepository.resetOnboardingSchedule(
                    firstLessonMinute = firstLessonMinute,
                    lessonDurationMinutes = lessonDurationMinutes,
                    breakDurationMinutes = breakDurationMinutes,
                )
                settingsRepository.setOnboardingCompleted(true)
            }
            if (result.isSuccess) onComplete()
        }
    }

    fun ensureLiveService() {
        viewModelScope.launch {
            runCatching { container.serviceSupervisor.ensureLiveService() }
                .onFailure { AppLog.w(TAG, "Live service reconciliation failed", it) }
        }
    }

    /**
     * Централизованная точка для всех правок расписания. Flow из Room обновит
     * UI сам, но план alarm'ов и живое уведомление должны быть пересобраны
     * сразу, не дожидаясь очередной границы урока.
     */
    private suspend fun <T> mutateSchedule(label: String, block: suspend () -> T): Result<T> {
        val result = runCatching { block() }
        result.exceptionOrNull()?.let { AppLog.w(TAG, "Schedule mutation failed: $label", it) }
        if (result.isSuccess) {
            runCatching { refreshLiveState(immediate = true) }
                .onFailure { AppLog.w(TAG, "Live refresh failed after $label", it) }
        }
        return result
    }

    private suspend fun refreshLiveState(immediate: Boolean) {
        container.serviceSupervisor.onScheduleChanged(immediate = immediate)
    }

    fun saveLesson(dayOfWeek: DayOfWeek, lesson: Lesson) = viewModelScope.launch {
        mutateSchedule("save lesson") { timetableRepository.saveLesson(dayOfWeek, lesson) }
    }

    fun deleteLesson(lessonId: String) = viewModelScope.launch {
        mutateSchedule("delete lesson") { timetableRepository.deleteLesson(lessonId) }
    }

    fun deleteLessons(lessonIds: Set<String>) = viewModelScope.launch {
        mutateSchedule("delete lessons") { timetableRepository.deleteLessons(lessonIds) }
    }

    fun swapLessons(firstId: String, secondId: String) = viewModelScope.launch {
        mutateSchedule("swap lessons") { timetableRepository.swapLessons(firstId, secondId) }
    }

    fun reorderLessons(dayOfWeek: DayOfWeek, orderedIds: List<String>) = viewModelScope.launch {
        mutateSchedule("reorder lessons") {
            timetableRepository.reorderLessons(dayOfWeek, orderedIds)
        }
    }

    fun setDayOff(dayOfWeek: DayOfWeek, isDayOff: Boolean) = viewModelScope.launch {
        mutateSchedule("set day off") { timetableRepository.setDayOff(dayOfWeek, isDayOff) }
    }

    fun copyDay(source: DayOfWeek, targets: Set<DayOfWeek>, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = mutateSchedule("copy day") {
                timetableRepository.copyDay(source, targets)
            }
            onResult(result.getOrDefault(false))
        }
    }

    fun saveBellTime(
        bell: BellTime,
        days: Set<DayOfWeek> = emptySet(),
        originalDayOfWeek: Int? = null,
    ) = viewModelScope.launch {
        mutateSchedule("save bell") {
            timetableRepository.saveBellTime(bell, days, originalDayOfWeek)
        }
    }

    fun saveTemplate(name: String, dayOfWeek: DayOfWeek) = viewModelScope.launch {
        mutateSchedule("save template") { timetableRepository.saveTemplate(name, dayOfWeek) }
    }

    fun applyTemplate(templateId: String, target: DayOfWeek) = viewModelScope.launch {
        mutateSchedule("apply template") {
            timetableRepository.applyTemplate(templateId, target)
        }
    }

    fun deleteTemplate(templateId: String) = viewModelScope.launch {
        mutateSchedule("delete template") { timetableRepository.removeTemplate(templateId) }
    }

    fun setActiveProfile(profileId: String) = viewModelScope.launch {
        mutateSchedule("set active profile") { timetableRepository.setActiveProfile(profileId) }
    }

    fun createProfile(name: String, colorArgb: Int) = viewModelScope.launch {
        mutateSchedule("create profile") { timetableRepository.createProfile(name, colorArgb) }
    }

    fun updateProfile(profile: ScheduleProfile) = viewModelScope.launch {
        mutateSchedule("update profile") { timetableRepository.updateProfile(profile) }
    }

    fun deleteProfile(profileId: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val result = mutateSchedule("delete profile") {
                timetableRepository.deleteProfile(profileId)
            }
            val deleted = result.getOrDefault(false)
            if (deleted) {
                runCatching { settingsRepository.removeParallelProfileId(profileId) }
                    .onFailure { AppLog.w(TAG, "Cleaning parallel profile failed", it) }
                rescheduleHomeworkReminder()
            }
            onResult(deleted)
        }
    }

    fun saveHomework(item: Homework) = viewModelScope.launch {
        runCatching { timetableRepository.saveHomework(item) }
            .onSuccess { rescheduleHomeworkReminder() }
            .onFailure { AppLog.w(TAG, "Saving homework failed", it) }
    }

    fun setHomeworkDone(id: String, done: Boolean) = viewModelScope.launch {
        runCatching { timetableRepository.setHomeworkDone(id, done) }
            .onSuccess { rescheduleHomeworkReminder() }
            .onFailure { AppLog.w(TAG, "Updating homework failed", it) }
    }

    fun deleteHomework(id: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteHomework(id) }
            .onSuccess { rescheduleHomeworkReminder() }
            .onFailure { AppLog.w(TAG, "Deleting homework failed", it) }
    }

    fun saveNote(note: LessonNote) = viewModelScope.launch {
        runCatching { timetableRepository.saveNote(note) }
            .onFailure { AppLog.w(TAG, "Saving note failed", it) }
    }

    fun deleteNote(id: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteNote(id) }
            .onFailure { AppLog.w(TAG, "Deleting note failed", it) }
    }

    fun saveTeacher(teacher: Teacher) = viewModelScope.launch {
        runCatching { timetableRepository.saveTeacher(teacher) }
            .onFailure { AppLog.w(TAG, "Saving teacher failed", it) }
    }

    fun deleteTeacher(subject: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteTeacher(subject) }
            .onFailure { AppLog.w(TAG, "Deleting teacher failed", it) }
    }

    fun saveHoliday(range: HolidayRange, scope: HolidayScope = HolidayScope.ACTIVE) =
        viewModelScope.launch {
            mutateSchedule("save holiday") { timetableRepository.setHoliday(range, scope) }
        }

    fun deleteHoliday(id: String) = viewModelScope.launch {
        mutateSchedule("delete holiday") { timetableRepository.removeHoliday(id) }
    }

    fun markDateOff(date: LocalDate, note: String) = viewModelScope.launch {
        mutateSchedule("mark date off") { timetableRepository.markDateOff(date, note) }
    }

    fun markDate(date: LocalDate, override: DateOverride) = viewModelScope.launch {
        mutateSchedule("mark date") { timetableRepository.markDate(date, override) }
    }

    fun removeDateOverride(date: LocalDate) = viewModelScope.launch {
        mutateSchedule("remove date override") {
            timetableRepository.removeDateOverride(date)
        }
    }

    fun cancelLessonOnDate(date: LocalDate, lessonId: String) = viewModelScope.launch {
        mutateSchedule("cancel lesson on date") {
            timetableRepository.cancelLessonOnDate(date, lessonId)
        }
    }

    fun saveCustomDay(
        date: LocalDate,
        note: String,
        lessons: List<Lesson>,
        previousDate: LocalDate? = null,
    ) = viewModelScope.launch {
        mutateSchedule("save custom day") {
            timetableRepository.saveCustomDay(date, note, lessons, previousDate)
        }
    }

    fun setActiveShift(shift: Shift) = viewModelScope.launch {
        mutateSchedule("set active shift") { timetableRepository.setActiveShift(shift) }
    }

    fun setAlternatingWeeks(enabled: Boolean) = viewModelScope.launch {
        mutateSchedule("set alternating weeks") {
            val current = timetableRepository.snapshot().weekAStartMonday
            timetableRepository.setAlternatingWeeks(enabled, current)
        }
    }

    /**
     * Импорт уроков из текста. Заменяет уроки перечисленных дней и сразу
     * пересобирает план/уведомление; колбэк получает число сохранённых уроков.
     */
    fun importTextSchedule(
        lessonsByDay: Map<DayOfWeek, List<ImportLesson>>,
        onResult: (Int) -> Unit,
    ) {
        viewModelScope.launch {
            val result = mutateSchedule("import text schedule") {
                timetableRepository.importLessons(lessonsByDay)
            }
            onResult(result.getOrDefault(0))
        }
    }

    /**
     * Импорт текста на конкретную дату: создаётся разовая замена дня, неделя
     * не меняется. Колбэк получает число сохранённых уроков (0 — ничего не
     * найдено или ошибка, сообщение покажет вызывающая сторона).
     */
    fun importTextScheduleForDate(
        date: LocalDate,
        lessonsByDay: Map<DayOfWeek, List<ImportLesson>>,
        onResult: (Int) -> Unit,
    ) {
        viewModelScope.launch {
            val result = mutateSchedule("import lessons for date") {
                timetableRepository.importLessonsForDate(date, lessonsByDay)
            }
            onResult(result.getOrDefault(0))
        }
    }

    /**
     * Импорт текста на зафиксированные даты из превью: для каждой даты
     * создаётся разовая замена дня, неделя не меняется.
     */
    fun importTextScheduleForDates(
        lessonsByDate: Map<LocalDate, List<ImportLesson>>,
        onResult: (Int) -> Unit,
    ) {
        viewModelScope.launch {
            val result = mutateSchedule("import lessons for dates") {
                var total = 0
                lessonsByDate.forEach { (date, lessons) ->
                    if (lessons.isNotEmpty()) {
                        total += timetableRepository.importLessonsForDate(
                            date,
                            mapOf(date.dayOfWeek to lessons),
                        )
                    }
                }
                total
            }
            onResult(result.getOrDefault(0))
        }
    }

    /** Сохраняет снимок текущей недели активного профиля как шаблон. */
    fun saveWeekTemplate(name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = mutateSchedule("save week template") {
                timetableRepository.saveWeekTemplate(name)
            }
            onResult(result.isSuccess)
        }
    }

    /** Заменяет уроки/звонки/выходные активного профиля данными шаблона. */
    fun applyWeekTemplate(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = mutateSchedule("apply week template") {
                timetableRepository.applyWeekTemplate(id)
            }
            onResult(result.isSuccess)
        }
    }

    /** Применяет расписание, полученное из QR-кода, к активному профилю. */
    fun applyQrSchedule(payload: WeekTemplatePayload, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = mutateSchedule("apply QR schedule") {
                timetableRepository.applyWeekTemplatePayload(payload)
            }
            onResult(result.isSuccess)
        }
    }

    fun deleteWeekTemplate(id: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { timetableRepository.deleteWeekTemplate(id) }
            if (result.isFailure) {
                AppLog.w(TAG, "Delete week template failed", result.exceptionOrNull())
            }
            onResult(result.isSuccess)
        }
    }

    fun updateLanguage(value: AppLanguage) = viewModelScope.launch {
        settingsRepository.setLanguage(value)
    }

    fun updateThemeMode(value: ThemeMode) = viewModelScope.launch {
        settingsRepository.setThemeMode(value)
    }

    fun updateAmoled(value: Boolean) = viewModelScope.launch {
        settingsRepository.setAmoled(value)
    }

    fun updateAccent(value: AccentChoice) = viewModelScope.launch {
        settingsRepository.setAccent(value)
    }

    fun updateMinuteStepFive(value: Boolean) = viewModelScope.launch {
        settingsRepository.setMinuteStepFive(value)
    }

    fun updateMinuteFallback(value: Boolean) = viewModelScope.launch {
        settingsRepository.setMinuteFallback(value)
    }

    fun updateWindowPadding(minutes: Int) = viewModelScope.launch {
        settingsRepository.setWindowPadding(minutes)
    }

    fun updateTimerPreview(minutes: Int) = viewModelScope.launch {
        settingsRepository.setTimerPreviewMinutes(minutes)
    }

    /** Дополнительные профили, которые видны на главном вместе с активным. */
    fun updateParallelProfiles(ids: Set<String>) = viewModelScope.launch {
        settingsRepository.setParallelProfileIds(ids)
        rescheduleHomeworkReminder()
    }

    fun updateLessonEndOffsets(values: Set<Int>) = viewModelScope.launch {
        settingsRepository.setLessonEndOffsets(values)
    }

    fun updateLessonStartOffsets(values: Set<Int>) = viewModelScope.launch {
        settingsRepository.setLessonStartOffsets(values)
    }

    fun updateBreakStartOffsets(values: Set<Int>) = viewModelScope.launch {
        settingsRepository.setBreakStartOffsets(values)
    }

    fun updateBreakEndOffsets(values: Set<Int>) = viewModelScope.launch {
        settingsRepository.setBreakEndOffsets(values)
    }

    fun updateSignalMode(value: SignalMode) = viewModelScope.launch {
        settingsRepository.setSignalMode(value)
    }

    fun updateRingtone(uri: String?) = viewModelScope.launch {
        settingsRepository.setRingtoneUri(uri)
    }

    fun updateVibration(value: Boolean) = viewModelScope.launch {
        settingsRepository.setVibrationEnabled(value)
    }

    fun updateRampVolume(value: Boolean) = viewModelScope.launch {
        settingsRepository.setRampVolume(value)
    }

    fun updateIgnoreDnd(value: Boolean) = viewModelScope.launch {
        settingsRepository.setIgnoreDnd(value)
    }

    fun updateSignalDuration(seconds: Int) = viewModelScope.launch {
        settingsRepository.setSignalDurationSeconds(seconds)
    }

    fun updateHomeworkReminders(value: Boolean) = viewModelScope.launch {
        settingsRepository.setHomeworkRemindersEnabled(value)
        container.homeworkReminderScheduler.schedule()
    }

    fun updateHomeworkReminderMinutes(minutes: Int) = viewModelScope.launch {
        settingsRepository.setHomeworkReminderMinutes(minutes)
        container.homeworkReminderScheduler.schedule()
    }

    fun updateParallelHomeworkReminders(value: Boolean) = viewModelScope.launch {
        settingsRepository.setParallelHomeworkRemindersEnabled(value)
        rescheduleHomeworkReminder()
    }

    /**
     * Открывает системные настройки батареи. Реальное исключение из оптимизации
     * не подменяется ручным флагом: UI читает только системный
     * PowerManager.isIgnoringBatteryOptimizations при каждом возврате в приложение.
     */
    fun openBatteryOptimizationSettings(context: Context): Boolean =
        container.serviceSupervisor.openBatteryOptimizationSettings(context)

    fun openApplicationDetailsSettings(context: Context): Boolean =
        container.serviceSupervisor.openApplicationDetailsSettings(context)

    fun isAggressiveOem(): Boolean = container.serviceSupervisor.isAggressiveOem()

    private suspend fun rescheduleHomeworkReminder() {
        runCatching { container.homeworkReminderScheduler.schedule() }
            .onFailure { AppLog.w(TAG, "Rescheduling homework reminder failed", it) }
    }

    suspend fun buildDiagnostics(now: Instant = timeProvider.now()): DiagnosticsUiData =
        withContext(Dispatchers.IO) {
            val snapshot = container.snapshotRepository.load()
            val engine = snapshot.engine()
            val zone = timeProvider.zone()
            val plan = container.alarmScheduler.plan(now)
            val schoolDate = plan.activeWindow?.date
                ?: engine.nextSchoolStart(now, zone)
                    ?.atZone(zone)
                    ?.toLocalDate()
            val lessonCount = schoolDate?.let { engine.effectiveDay(it).lessons.size } ?: 0
            val settings = snapshot.settings
            val rules = settings.signalRules.size
            // Совпадающие моменты схлопываются dedupeSignalsByTime в один сигнал:
            // LESSON_START(x) и BREAK_END(x), а также LESSON_END(x) и BREAK_START(x)
            // при одинаковом оффсете не дают двух пробуждений. Вычитаем такие пары.
            val effectiveRules = (
                rules -
                    settings.lessonStartOffsets.intersect(settings.breakEndOffsets).size -
                    settings.lessonEndOffsets.intersect(settings.breakStartOffsets).size
                ).coerceAtLeast(0)
            val estimate = if (lessonCount == 0) 0 else lessonCount * (2 + effectiveRules) + 2
            DiagnosticsUiData(
                snapshot = snapshot,
                plan = plan,
                schoolDate = schoolDate,
                lessonCount = lessonCount,
                estimatedWakeupsPerDay = estimate,
            )
        }

    suspend fun exportBackup(): Result<String> = runCatching {
        withContext(Dispatchers.IO) { timetableRepository.exportBackup() }
    }

    suspend fun importBackup(raw: String): Result<Unit> {
        val result = runCatching {
            withContext(Dispatchers.IO) { timetableRepository.importBackup(raw) }
        }
        result.exceptionOrNull()?.let { AppLog.w(TAG, "Backup import failed", it) }
        if (result.isSuccess) {
            runCatching { refreshLiveState(immediate = true) }
                .onFailure { AppLog.w(TAG, "Live refresh after backup import failed", it) }
        }
        return result
    }

    suspend fun playTestSignal(): Boolean = withContext(Dispatchers.Default) {
        val settings = settingsRepository.snapshot()
        if (!container.signalPlayer.willPlay(settings)) return@withContext false
        val powerManager = app.getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ru.school.timetable:test-signal-ui",
        )
        try {
            wakeLock.acquire(EnergyContract.MAX_WAKE_LOCK_MS)
            container.signalPlayer.play(settings)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    class Factory(private val app: TimetableApp) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java)) {
                "Unsupported ViewModel: ${modelClass.name}"
            }
            @Suppress("UNCHECKED_CAST")
            return MainViewModel(app) as T
        }
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
