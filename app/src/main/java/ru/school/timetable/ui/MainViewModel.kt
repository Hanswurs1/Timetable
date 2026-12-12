package ru.school.timetable.ui

import android.content.Intent
import android.os.PowerManager
import androidx.core.content.ContextCompat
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
import ru.school.timetable.core.AppSnapshot
import ru.school.timetable.data.DayTemplate
import ru.school.timetable.data.ProfileTimetable
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.AppLanguage
import ru.school.timetable.data.prefs.AppLocale
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SignalMode
import ru.school.timetable.data.prefs.ThemeMode
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.LessonNote
import ru.school.timetable.domain.model.ScheduleProfile
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Teacher
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.service.TimetableService
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
class MainViewModel(private val app: TimetableApp) : ViewModel() {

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

    init {
        viewModelScope.launch {
            runCatching { timetableRepository.ensureInitialized() }
        }
        // Любое изменение расписания или настроек пересобирает alarm-план и
        // приводит FGS в соответствие с актуальным окном. Collect идёт только
        // пока процесс/VM живы; это не фоновый цикл.
        viewModelScope.launch {
            combine(
                timetableRepository.timetable,
                settingsRepository.settings,
            ) { _, _ -> Unit }.collect {
                runCatching {
                    container.alarmScheduler.scheduleAll(immediateIfActive = false)
                    container.homeworkReminderScheduler.schedule()
                    reconcileLiveService()
                }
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
            runCatching {
                timetableRepository.ensureInitialized()
                timetableRepository.resetOnboardingSchedule(
                    firstLessonMinute = firstLessonMinute,
                    lessonDurationMinutes = lessonDurationMinutes,
                    breakDurationMinutes = breakDurationMinutes,
                )
                settingsRepository.setOnboardingCompleted(true)
                container.alarmScheduler.scheduleAll(immediateIfActive = false)
                reconcileLiveService()
            }.onSuccess { onComplete() }
        }
    }

    fun ensureLiveService() {
        viewModelScope.launch {
            runCatching { reconcileLiveService() }
        }
    }

    /**
     * FGS существует только внутри активного окна. Этот метод вызывается после
     * любого изменения данных, потому что пользователь мог закрыть текущий день
     * (выходной/отмена уроков) — тогда старый сервис обязан остановиться сразу,
     * а не ждать следующей границы, которая уже перенесена на завтра.
     */
    private suspend fun reconcileLiveService() {
        val snapshot = container.snapshotRepository.load()
        val now = Instant.now()
        val window = snapshot.engine().nextActiveWindow(
            after = now,
            zone = ZoneId.systemDefault(),
            paddingMinutes = snapshot.settings.effectiveWindowPaddingMinutes,
        )
        if (window?.contains(now) == true) {
            runCatching {
                ContextCompat.startForegroundService(
                    app,
                    TimetableService.intent(app, TimetableService.ACTION_REFRESH),
                )
            }
        } else {
            runCatching { app.stopService(Intent(app, TimetableService::class.java)) }
            container.notificationPublisher.cancelLive()
        }
    }

    fun saveLesson(dayOfWeek: DayOfWeek, lesson: Lesson) = viewModelScope.launch {
        runCatching { timetableRepository.saveLesson(dayOfWeek, lesson) }
    }

    fun deleteLesson(lessonId: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteLesson(lessonId) }
    }

    fun deleteLessons(lessonIds: Set<String>) = viewModelScope.launch {
        runCatching { timetableRepository.deleteLessons(lessonIds) }
    }

    fun swapLessons(firstId: String, secondId: String) = viewModelScope.launch {
        runCatching { timetableRepository.swapLessons(firstId, secondId) }
    }

    fun reorderLessons(dayOfWeek: DayOfWeek, orderedIds: List<String>) = viewModelScope.launch {
        runCatching { timetableRepository.reorderLessons(dayOfWeek, orderedIds) }
    }

    fun setDayOff(dayOfWeek: DayOfWeek, isDayOff: Boolean) = viewModelScope.launch {
        runCatching { timetableRepository.setDayOff(dayOfWeek, isDayOff) }
    }

    fun copyDay(source: DayOfWeek, targets: Set<DayOfWeek>, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { timetableRepository.copyDay(source, targets) }
                .getOrDefault(false)
            onResult(result)
        }
    }

    fun saveBellTime(bell: BellTime) = viewModelScope.launch {
        runCatching { timetableRepository.saveBellTime(bell) }
    }

    fun saveTemplate(name: String, dayOfWeek: DayOfWeek) = viewModelScope.launch {
        runCatching { timetableRepository.saveTemplate(name, dayOfWeek) }
    }

    fun applyTemplate(templateId: String, target: DayOfWeek) = viewModelScope.launch {
        runCatching { timetableRepository.applyTemplate(templateId, target) }
    }

    fun deleteTemplate(templateId: String) = viewModelScope.launch {
        runCatching { timetableRepository.removeTemplate(templateId) }
    }

    fun setActiveProfile(profileId: String) = viewModelScope.launch {
        runCatching { timetableRepository.setActiveProfile(profileId) }
    }

    fun createProfile(name: String, colorArgb: Int) = viewModelScope.launch {
        runCatching { timetableRepository.createProfile(name, colorArgb) }
    }

    fun updateProfile(profile: ScheduleProfile) = viewModelScope.launch {
        runCatching { timetableRepository.updateProfile(profile) }
    }

    fun deleteProfile(profileId: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            onResult(runCatching { timetableRepository.deleteProfile(profileId) }.getOrDefault(false))
        }
    }

    fun saveHomework(item: Homework) = viewModelScope.launch {
        runCatching { timetableRepository.saveHomework(item) }
    }

    fun setHomeworkDone(id: String, done: Boolean) = viewModelScope.launch {
        runCatching { timetableRepository.setHomeworkDone(id, done) }
    }

    fun deleteHomework(id: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteHomework(id) }
    }

    fun saveNote(note: LessonNote) = viewModelScope.launch {
        runCatching { timetableRepository.saveNote(note) }
    }

    fun deleteNote(id: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteNote(id) }
    }

    fun saveTeacher(teacher: Teacher) = viewModelScope.launch {
        runCatching { timetableRepository.saveTeacher(teacher) }
    }

    fun deleteTeacher(subject: String) = viewModelScope.launch {
        runCatching { timetableRepository.deleteTeacher(subject) }
    }

    fun saveHoliday(range: HolidayRange) = viewModelScope.launch {
        runCatching { timetableRepository.setHoliday(range) }
    }

    fun deleteHoliday(id: String) = viewModelScope.launch {
        runCatching { timetableRepository.removeHoliday(id) }
    }

    fun markDateOff(date: LocalDate, note: String) = viewModelScope.launch {
        runCatching { timetableRepository.markDateOff(date, note) }
    }

    fun markDate(date: LocalDate, override: DateOverride) = viewModelScope.launch {
        runCatching { timetableRepository.markDate(date, override) }
    }

    fun removeDateOverride(date: LocalDate) = viewModelScope.launch {
        runCatching { timetableRepository.removeDateOverride(date) }
    }

    fun cancelLessonOnDate(date: LocalDate, lessonId: String) = viewModelScope.launch {
        runCatching { timetableRepository.cancelLessonOnDate(date, lessonId) }
    }

    fun saveCustomDay(
        date: LocalDate,
        note: String,
        lessons: List<Lesson>,
        previousDate: LocalDate? = null,
    ) = viewModelScope.launch {
        runCatching {
            timetableRepository.saveCustomDay(date, note, lessons, previousDate)
        }
    }

    fun setActiveShift(shift: Shift) = viewModelScope.launch {
        runCatching { timetableRepository.setActiveShift(shift) }
    }

    fun setAlternatingWeeks(enabled: Boolean) = viewModelScope.launch {
        runCatching {
            val current = timetableRepository.snapshot().weekAStartMonday
            timetableRepository.setAlternatingWeeks(enabled, current)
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

    suspend fun buildDiagnostics(now: Instant = Instant.now()): DiagnosticsUiData =
        withContext(Dispatchers.IO) {
            val snapshot = container.snapshotRepository.load()
            val engine = snapshot.engine()
            val plan = container.alarmScheduler.plan(now)
            val schoolDate = plan.activeWindow?.date
                ?: engine.nextSchoolStart(now, ZoneId.systemDefault())
                    ?.atZone(ZoneId.systemDefault())
                    ?.toLocalDate()
            val lessonCount = schoolDate?.let { engine.effectiveDay(it).lessons.size } ?: 0
            val rules = snapshot.settings.signalRules.size
            val estimate = if (lessonCount == 0) 0 else lessonCount * (2 + rules) + 2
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

    suspend fun importBackup(raw: String): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) { timetableRepository.importBackup(raw) }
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
            wakeLock.acquire(10_000L)
            container.signalPlayer.play(settings)
            true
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
}
