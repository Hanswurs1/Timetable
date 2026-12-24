package ru.school.timetable.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.school.timetable.AppContainer
import ru.school.timetable.TimetableApp
import ru.school.timetable.alarm.AlarmContract
import ru.school.timetable.alarm.AlarmReceiver
import ru.school.timetable.core.AppLog
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.SignalMode
import ru.school.timetable.domain.model.SignalKind
import ru.school.timetable.notifications.NotificationContract
import java.time.Instant
import java.time.ZoneId

/**
 * Единственный foreground service приложения.
 *
 * Живёт только внутри активного окна учебного дня. На каждой границе сегмента
 * пересобирает системное уведомление с Chronometer (процесс при этом не тикает),
 * а по signal-alarm проигрывает короткий звонок. Вне окна сервис немедленно
 * останавливается — ночью и на выходных FGS не существует.
 */
class TimetableService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val operationMutex = Mutex()
    private lateinit var container: AppContainer
    private var foregroundStarted = false
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        container = (application as TimetableApp).container
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_REFRESH
        if (action == ACTION_STOP) {
            stopLiveAndSelf()
            return START_NOT_STICKY
        }
        val signalKind = intent?.getStringExtra(AlarmContract.EXTRA_SIGNAL_KIND)
        val signalOffset = intent?.getIntExtra(AlarmContract.EXTRA_SIGNAL_OFFSET, -1) ?: -1

        // Обязательный вызов в первые 5 секунд. Загружать Room до этого нельзя:
        // система убивает сервис, не дождавшись startForeground. Если сервис уже
        // в foreground (например, пришёл signal-alarm во время урока), не
        // подменяем живое уведомление на «загрузку».
        if (!foregroundStarted) {
            if (!showForeground(container.notificationPublisher.loadingNotification())) {
                // Manifest/тип FGS сломан или OEM запретил foreground. Не оставляем
                // consumes-нутую границу: планируем следующую из application scope.
                container.applicationScope.launch {
                    runCatching { container.alarmScheduler.scheduleAll() }
                }
                AlarmReceiver.releaseWakeLock()
                stopSelf()
                return START_NOT_STICKY
            }
            foregroundStarted = true
        }
        // Сообщаем AlarmReceiver, что сервис реально вошёл в onStartCommand и
        // поднял foreground: broadcast-окно можно закрывать, не дожидаясь 400 мс.
        AlarmReceiver.onServiceStarted()

        stopping = false
        scope.launch {
            operationMutex.withLock {
                handle(action, signalKind, signalOffset)
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun handle(action: String, signalKind: String?, signalOffset: Int) {
        try {
            // Пробуждение сервиса — факт для диагностики (без ADB видно, что
            // setAlarmClock сработал в фоне и с каким action).
            recordWakeup(action)
            val snapshot = container.snapshotRepository.load()
            val engine = snapshot.combinedEngine()
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val window = engine.nextActiveWindow(
                after = now,
                zone = zone,
                paddingMinutes = snapshot.settings.effectiveWindowPaddingMinutes,
            )
            val insideWindow = window?.contains(now) == true

            // Планируем следующую границу и сигналы в любом случае: если окно
            // закончилось или пришёл стоп, именно этот вызов поставит alarm на
            // следующую границу и не оборвёт цепочку будильников.
            container.alarmScheduler.scheduleAll(now)

            // Проверяем остановку только ПОСЛЕ scheduleAll: ранний выход до
            // планирования мог оборвать цепочку AlarmManager при гонке stop/start.
            if (stopping || !insideWindow) {
                stopLiveAndSelf()
                return
            }

            // Сначала обновляем Chronometer-уведомление, затем играем сигнал:
            // восьмисекундное аудио не должно задерживать смену фазы на локскрине.
            val prepared = container.notificationPublisher.prepare(now)
            if (!showForeground(prepared.notification)) {
                stopLiveAndSelf()
                return
            }

            val configuredSignal = signalKind != null && signalOffset > 0 &&
                isConfiguredSignal(snapshot.settings, signalKind, signalOffset)
            if (action == ACTION_SIGNAL && configuredSignal) {
                // Ошибка MediaPlayer не должна убивать живое уведомление.
                runCatching { playSignal(snapshot.settings) }
                    .onFailure { AppLog.w(TAG, "Signal playback failed", it) }
            }
        } catch (error: Throwable) {
            // Не оставляем «вечный» FGS и висящее уведомление при повреждённых
            // данных или отзыве разрешения. Следующая точная граница повторит
            // попытку.
            AppLog.w(TAG, "Service refresh failed", error)
            stopLiveAndSelf()
        } finally {
            // Мост-блокировка из AlarmReceiver живёт до конца handle(): между
            // startForeground() и scheduleAll()/обновлением уведомления на
            // Dispatchers.Default CPU не должен успеть уйти в глубокий сон,
            // иначе следующий точный alarm не запланируется вовремя.
            AlarmReceiver.releaseWakeLock()
        }
    }

    private fun recordWakeup(action: String) {
        getSharedPreferences(DIAG_PREFS, MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_WAKEUP_MS, System.currentTimeMillis())
            .putString(KEY_LAST_WAKEUP_ACTION, action)
            .apply()
    }

    /**
     * Смахивание задачи из недавних на ColorOS/MIUI может выгрузить процесс без
     * вызова handle(). Перепланируем из applicationScope: если сейчас активно
     * окно, scheduleAll(immediateIfActive = true) поставит setAlarmClock через
     * 2 секунды, и сервис перезапустится уже по alarm'у.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        runCatching {
            AlarmReceiver.acquireWakeLock(applicationContext)
            container.applicationScope.launch {
                try {
                    container.alarmScheduler.scheduleAll(immediateIfActive = true)
                } catch (error: Throwable) {
                    AppLog.w(TAG, "Reschedule after task removal failed", error)
                } finally {
                    AlarmReceiver.releaseWakeLock()
                }
            }
        }.onFailure {
            AppLog.w(TAG, "Task removal wake lock failed", it)
        }
    }

    private fun isConfiguredSignal(
        settings: AppSettings,
        kindName: String,
        offset: Int,
    ): Boolean {
        val kind = runCatching { SignalKind.valueOf(kindName) }.getOrNull() ?: return false
        return offset in 1..59 &&
            settings.signalRules.any { it.kind == kind && it.offsetMinutes == offset }
    }

    private suspend fun playSignal(settings: AppSettings) {
        if (settings.signalMode == SignalMode.SILENT ||
            !container.signalPlayer.willPlay(settings)
        ) {
            return
        }
        val powerManager = getSystemService(PowerManager::class.java)
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ru.school.timetable:signal",
        )
        try {
            // Жёсткий предел §0: не более 10 секунд. timeout гарантирует снятие
            // блокировки даже при сбое MediaPlayer.
            wakeLock.acquire(MAX_SIGNAL_WAKE_LOCK_MS)
            container.signalPlayer.play(settings)
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    private fun showForeground(notification: Notification): Boolean =
        runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NotificationContract.LIVE_NOTIFICATION_ID,
                notification,
                type,
            )
            foregroundStarted = true
            true
        }.getOrDefault(false)

    private fun stopLiveAndSelf() {
        stopping = true
        foregroundStarted = false
        AlarmReceiver.releaseWakeLock()
        container.notificationPublisher.cancelLive()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    override fun onDestroy() {
        // stopService() не обязан сам убирать foreground-уведомление на всех
        // OEM-прошивках, поэтому чистим явно.
        foregroundStarted = false
        AlarmReceiver.releaseWakeLock()
        runCatching { container.notificationPublisher.cancelLive() }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_REFRESH = "ru.school.timetable.service.REFRESH"
        const val ACTION_SIGNAL = "ru.school.timetable.service.SIGNAL"
        const val ACTION_STOP = "ru.school.timetable.service.STOP"
        const val DIAG_PREFS = "service_diag"
        const val KEY_LAST_WAKEUP_MS = "last_wakeup_ms"
        const val KEY_LAST_WAKEUP_ACTION = "last_wakeup_action"
        private const val MAX_SIGNAL_WAKE_LOCK_MS = 10_000L
        private const val TAG = "TimetableService"

        fun intent(context: Context, action: String): Intent =
            Intent(context, TimetableService::class.java).setAction(action)
    }
}
