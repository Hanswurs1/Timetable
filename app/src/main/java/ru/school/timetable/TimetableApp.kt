package ru.school.timetable

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.school.timetable.alarm.AlarmScheduler
import ru.school.timetable.alarm.HomeworkReminderScheduler
import ru.school.timetable.core.AppLog
import ru.school.timetable.core.SnapshotRepository
import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.local.TimetableDatabase
import ru.school.timetable.data.prefs.AppLocale
import ru.school.timetable.data.prefs.SettingsRepository
import ru.school.timetable.notifications.LiveNotificationFactory
import ru.school.timetable.notifications.NotificationChannels
import ru.school.timetable.notifications.NotificationPublisher
import ru.school.timetable.service.SignalPlayer

/**
 * Ручной DI-контейнер. Hilt намеренно не используется: приложение маленькое,
 * а явные зависимости проще проверить и невозможно случайно запустить сетевой
 * или фоновый компонент.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    val database: TimetableDatabase = TimetableDatabase.create(appContext)
    val timetableRepository = TimetableRepository(
        db = database,
        dao = database.timetableDao(),
        ioDispatcher = ioDispatcher,
    )
    val settingsRepository = SettingsRepository(appContext)
    val snapshotRepository = SnapshotRepository(timetableRepository, settingsRepository)
    val notificationFactory = LiveNotificationFactory(appContext)
    val notificationPublisher = NotificationPublisher(
        context = appContext,
        snapshotRepository = snapshotRepository,
        factory = notificationFactory,
    )
    val alarmScheduler = AlarmScheduler(appContext, snapshotRepository)
    val homeworkReminderScheduler = HomeworkReminderScheduler(
        appContext,
        settingsRepository,
        timetableRepository,
    )
    val signalPlayer = SignalPlayer(appContext)
}

class TimetableApp : Application() {
    lateinit var container: AppContainer
        private set

    /**
     * Динамический receiver разблокировки экрана: манифестный на Android 8+
     * событие USER_PRESENT не получает. Регистрация в onCreate сама ничего не
     * планирует — scheduleAll вызывается только по событию, с троттлингом
     * 60 секунд, чтобы оживший процесс не перепланировал alarm'ы на каждый
     * unlock. Так восстанавливаются будильники, если OEM-прошивка убила
     * процесс или очистила AlarmManager в глубоком сне.
     */
    @Volatile
    private var lastUnlockRescheduleElapsedMs: Long = 0L

    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            val now = SystemClock.elapsedRealtime()
            synchronized(this) {
                if (now - lastUnlockRescheduleElapsedMs < UNLOCK_THROTTLE_MS) return
                lastUnlockRescheduleElapsedMs = now
            }
            container.applicationScope.launch {
                runCatching { container.alarmScheduler.scheduleAll(immediateIfActive = true) }
                    .onFailure { AppLog.w(TAG, "Unlock reschedule failed", it) }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLocale.applyDefault(this)
        registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                AppLocale.invalidateCache()
            }

            override fun onLowMemory() = Unit
        })
        container = AppContainer(this)
        NotificationChannels.ensure(this)
        ContextCompat.registerReceiver(
            this,
            userPresentReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Планирование здесь намеренно НЕ выполняется. Процесс может стартовать
        // сразу из AlarmReceiver/SystemEventReceiver, и параллельный scheduleAll()
        // из Application затёр бы их immediate-alarm, оставив пользователя без
        // уведомления до следующей границы. Каждая точка входа планирует сама.
    }

    private companion object {
        const val TAG = "TimetableApp"
        const val UNLOCK_THROTTLE_MS = 60_000L
    }
}
