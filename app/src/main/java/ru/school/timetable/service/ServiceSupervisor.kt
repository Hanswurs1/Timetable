package ru.school.timetable.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ru.school.timetable.alarm.AlarmScheduler
import ru.school.timetable.alarm.HomeworkReminderScheduler
import ru.school.timetable.core.AppLog
import ru.school.timetable.core.AppSnapshot
import ru.school.timetable.core.SnapshotRepository
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.core.EnergyContract
import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.prefs.SettingsRepository
import ru.school.timetable.domain.model.ActiveWindow
import ru.school.timetable.notifications.NotificationPublisher
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Единственный владелец решения о живом FGS, его фактического состояния и
 * политики восстановления.
 *
 * Ожидаемое состояние (внутри ли активное окно) всегда выводится из снимка
 * расписания и [ru.school.timetable.domain.CombinedScheduleEngine]. Фактическое
 * состояние обновляется сигналами сервиса ([onServiceStarted],
 * [markStopping], [onServiceDestroyed]) и записью последнего пробуждения.
 * Все точки входа (UI-watchdog, изменение расписания, unlock, системные
 * события, alarm'ы, снятие задачи) делегируют решение сюда, а троттлинг,
 * handshake старта и флаг stopping живут внутри супервизора.
 */
class ServiceSupervisor(
    private val context: Context,
    private val applicationScope: CoroutineScope,
    private val snapshotRepository: SnapshotRepository,
    private val settingsRepository: SettingsRepository,
    private val timetableRepository: TimetableRepository,
    private val alarmScheduler: AlarmScheduler,
    private val homeworkReminderScheduler: HomeworkReminderScheduler,
    private val notificationPublisher: NotificationPublisher,
    private val timeProvider: TimeProvider = SystemTimeProvider,
    private val elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val lock = Any()
    private var lastRaiseAt: Instant? = null
    private var lastUnlockRecoveryElapsedMs: Long = 0L
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var stopping: Boolean = false

    @Volatile
    private var serviceRunning: Boolean = false

    private val serviceStartedVersion = MutableStateFlow(0L)

    /** Сервис получил стоп-команду и не должен продолжать обработку. */
    val isStopping: Boolean get() = stopping

    /** Последнее известное фактическое состояние сервиса. */
    val isServiceRunning: Boolean get() = serviceRunning

    // --- Ожидаемое состояние: активное окно по снимку и движку ---

    fun activeWindow(
        snapshot: AppSnapshot,
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
    ): ActiveWindow? = snapshot.combinedEngine().nextActiveWindow(
        after = now,
        zone = zone,
        paddingMinutes = snapshot.settings.effectiveWindowPaddingMinutes,
    )

    fun isInsideWindow(
        snapshot: AppSnapshot,
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
    ): Boolean = activeWindow(snapshot, now, zone)?.contains(now) == true

    // --- Политика восстановления и приведения сервиса к окну ---

    /**
     * Watchdog главного экрана и возврат приложения на передний план: сверяет
     * FGS с активным окном, не пересобирая alarm-план.
     */
    suspend fun ensureLiveService(
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
    ) = reconcile(now = now, zone = zone)

    /**
     * Любое изменение расписания или настроек: пересобрать alarm-план, напоминание
     * о ДЗ и привести сервис к актуальному окну. [immediate] — явная правка
     * пользователя: она сразу поднимает/обновляет сервис внутри окна, не
     * дожидаясь троттлинга watchdog'а.
     */
    suspend fun onScheduleChanged(
        immediate: Boolean,
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
    ) {
        alarmScheduler.scheduleAll(now = now, immediateIfActive = immediate)
        homeworkReminderScheduler.schedule()
        reconcile(now = now, zone = zone, forceStart = immediate)
    }

    /**
     * Приводит FGS к активному окну. Вне окна — останавливает и убирает
     * уведомление; внутри окна — поднимает сервис, если не сработал троттлинг
     * (или [forceStart] для явного действия пользователя).
     */
    suspend fun reconcile(
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
        forceStart: Boolean = false,
    ) {
        val snapshot = snapshotRepository.load()
        val window = activeWindow(snapshot, now, zone)
        val decision = synchronized(lock) {
            val action = if (forceStart && window?.contains(now) == true) {
                LiveServiceAction.RAISE
            } else {
                decideLiveServiceAction(
                    now = now,
                    window = window,
                    lastRaiseAt = lastRaiseAt,
                    throttle = RAISE_THROTTLE,
                )
            }
            if (action == LiveServiceAction.RAISE) lastRaiseAt = now
            action
        }
        when (decision) {
            LiveServiceAction.STOP -> stopLiveService()
            LiveServiceAction.RAISE -> requestServiceStart()
            LiveServiceAction.WAIT -> Unit
        }
    }

    /**
     * BOOT/TIME/POWER/QUICKBOOT и другие системные события: восстанавливает
     * alarm'ы с immediate-триггером (сам FGS стартует только по alarm'у, не
     * отсюда) и гасит сервис, если окно уже закрыто.
     */
    suspend fun onSystemEvent(
        now: Instant = timeProvider.now(),
        zone: ZoneId = timeProvider.zone(),
    ) {
        timetableRepository.ensureInitialized()
        alarmScheduler.scheduleAll(now = now, immediateIfActive = true)
        homeworkReminderScheduler.schedule()
        val snapshot = snapshotRepository.load()
        if (!isInsideWindow(snapshot, now, zone)) stopLiveService()
    }

    /**
     * Разблокировка экрана: восстанавливает alarm'ы с immediate-триггером, но
     * не чаще раза в 60 секунд, чтобы оживший процесс не перепланировал
     * alarm'ы на каждый unlock.
     */
    fun onUserPresent() {
        val nowElapsed = elapsedRealtime()
        val allowed = synchronized(lock) {
            if (isThrottled(nowElapsed, lastUnlockRecoveryElapsedMs, UNLOCK_THROTTLE_MS)) {
                false
            } else {
                lastUnlockRecoveryElapsedMs = nowElapsed
                true
            }
        }
        if (!allowed) return
        applicationScope.launch {
            runCatching { alarmScheduler.scheduleAll(immediateIfActive = true) }
                .onFailure { AppLog.w(TAG, "Unlock reschedule failed", it) }
        }
    }

    /**
     * Смахивание задачи из недавних: перепланирует alarm'ы вне окна receiver'а,
     * удерживая короткий wake lock до завершения планирования.
     */
    fun onTaskRemoved() {
        runCatching {
            acquireWakeLock()
            applicationScope.launch {
                try {
                    alarmScheduler.scheduleAll(immediateIfActive = true)
                } catch (error: Throwable) {
                    AppLog.w(TAG, "Reschedule after task removal failed", error)
                } finally {
                    releaseWakeLock()
                }
            }
        }.onFailure {
            AppLog.w(TAG, "Task removal wake lock failed", it)
        }
    }

    /**
     * OEM запретил foreground-старт: перепланируем без immediate-повтора, иначе
     * запрет превратился бы в цикл пробуждений каждые 2 секунды.
     */
    suspend fun rescheduleAlarmsAfterFailure() {
        runCatching { alarmScheduler.scheduleAll(immediateIfActive = false) }
            .onFailure { AppLog.w(TAG, "Alarm reschedule failed", it) }
    }

    /** Сбой showForeground в onStartCommand: снять мост-блокировку и перепланировать. */
    fun onForegroundStartFailed() {
        releaseWakeLock()
        applicationScope.launch { rescheduleAlarmsAfterFailure() }
    }

    private fun requestServiceStart() {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                TimetableService.intent(context, TimetableService.ACTION_REFRESH),
            )
        }.onFailure { AppLog.w(TAG, "Live service start failed: exception", it) }
    }

    private fun stopLiveService() {
        synchronized(lock) {
            lastRaiseAt = null
            serviceRunning = false
        }
        runCatching { context.stopService(Intent(context, TimetableService::class.java)) }
            .onFailure { AppLog.w(TAG, "Stopping live service failed", it) }
        notificationPublisher.cancelLive()
    }

    // --- Фактическое состояние сервиса, handshake и stopping ---

    fun currentServiceStartVersion(): Long = serviceStartedVersion.value

    /**
     * Сервис вошёл в onStartCommand и поднял foreground. Новая команда старта
     * отменяет прежнюю остановку, отмечает фактический запуск и будит
     * ожидающие broadcast'ы AlarmReceiver.
     */
    fun onServiceStarted(now: Instant = timeProvider.now()) {
        stopping = false
        serviceRunning = true
        synchronized(lock) { lastRaiseAt = now }
        serviceStartedVersion.update { it + 1L }
    }

    suspend fun awaitServiceStart(startVersion: Long, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) {
            serviceStartedVersion.first { it != startVersion }
            true
        } ?: false

    /** Сервис уходит в остановку: выставить флаг и снять мост-блокировку. */
    fun markStopping() {
        stopping = true
        serviceRunning = false
        releaseWakeLock()
    }

    fun onServiceDestroyed() {
        serviceRunning = false
        releaseWakeLock()
    }

    /** Фиксирует факт пробуждения сервиса для диагностики (без ADB). */
    fun recordWakeup(action: String) {
        context.getSharedPreferences(DIAG_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_WAKEUP_MS, timeProvider.now().toEpochMilli())
            .putString(KEY_LAST_WAKEUP_ACTION, action)
            .apply()
    }

    // --- Wake lock-мост между alarm-receiver и сервисом ---

    /**
     * Захватывает общий wake lock перед стартом сервиса. Повторный захват
     * перезапускает таймаут (release + acquire), множество alarm'ов в одну
     * границу не плодят отдельных блокировок. Снимается [releaseWakeLock] из
     * сервиса или по истечении timeout.
     */
    @Synchronized
    fun acquireWakeLock() {
        runCatching {
            val heldLock = wakeLock ?: context.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                ?.apply { setReferenceCounted(false) }
                ?.also { wakeLock = it }
                ?: return
            if (heldLock.isHeld) heldLock.release()
            heldLock.acquire(WAKE_LOCK_TIMEOUT_MS)
        }.onFailure { AppLog.w(TAG, "Alarm wake lock acquire failed", it) }
    }

    /** Идемпотентно снимает мост-блокировку; вызывается сервисом и при отмене. */
    @Synchronized
    fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    // --- OEM-политика: батарея и переходы в настройки прошивки ---

    fun isAggressiveOem(): Boolean =
        isAggressiveOemBrand(Build.MANUFACTURER, Build.BRAND)

    /** Пользователь подтвердил исключение из оптимизации батареи. */
    suspend fun confirmBatteryOptimization(value: Boolean = true) {
        settingsRepository.setBatteryOptimizationConfirmed(value)
    }

    /**
     * Синхронно фиксирует подтверждение в SharedPreferences до открытия
     * системных настроек: OEM может убить процесс сразу после startActivity.
     */
    fun confirmBatteryOptimizationSync(value: Boolean = true) {
        settingsRepository.persistBatteryOptimizationConfirmedSync(value)
    }

    /**
     * Открывает системные настройки батареи с деградацией по цепочке.
     * На чистых Android/Pixel/Samsung первым идёт системный диалог Doze (именно
     * он меняет PowerManager.isIgnoringBatteryOptimizations), затем список
     * оптимизации и карточка приложения. На агрессивных OEM (ColorOS, MIUI/HyperOS,
     * Funtouch, EMUI) прямой запрос молча закрывается без UI, поэтому первыми
     * открываем список оптимизации и карточку приложения — там находятся реальные
     * OEM-тумблеры «Не экономить / Автозапуск». Возвращает true, если экран
     * настроек удалось открыть.
     */
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val intents = if (isAggressiveOem()) {
            listOf(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                applicationDetailsIntent(context),
                batteryOptimizationIntent(context),
            )
        } else {
            listOf(
                batteryOptimizationIntent(context),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                applicationDetailsIntent(context),
            )
        }
        return intents.any { intent ->
            runCatching { context.startActivity(intent) }.isSuccess
        }
    }

    /** Прямая ссылка на карточку приложения — для OEM-тумблеров автозапуска и фона. */
    fun openApplicationDetailsSettings(context: Context): Boolean =
        runCatching { context.startActivity(applicationDetailsIntent(context)) }.isSuccess

    private fun applicationDetailsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )

    private fun batteryOptimizationIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        )

    companion object {
        const val DIAG_PREFS = "service_diag"
        const val KEY_LAST_WAKEUP_MS = "last_wakeup_ms"
        const val KEY_LAST_WAKEUP_ACTION = "last_wakeup_action"

        private const val TAG = "ServiceSupervisor"
        private const val WAKE_LOCK_TAG = "ru.school.timetable:alarm"
        /** Жёсткий потолок §0: мост между receiver и сервисом — не дольше 10 секунд. */
        private const val WAKE_LOCK_TIMEOUT_MS = EnergyContract.MAX_WAKE_LOCK_MS
        private const val UNLOCK_THROTTLE_MS = EnergyContract.UNLOCK_RECOVERY_THROTTLE_MS
        private val RAISE_THROTTLE: Duration =
            Duration.ofSeconds(EnergyContract.SERVICE_RAISE_THROTTLE_SECONDS)
    }
}
