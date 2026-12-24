package ru.school.timetable

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ru.school.timetable.alarm.AlarmScheduler
import ru.school.timetable.alarm.HomeworkReminderScheduler
import ru.school.timetable.core.SnapshotRepository
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.TimetableRepository
import ru.school.timetable.data.local.TimetableDatabase
import ru.school.timetable.data.prefs.AppLocale
import ru.school.timetable.data.prefs.SettingsRepository
import ru.school.timetable.notifications.LiveNotificationFactory
import ru.school.timetable.notifications.NotificationChannels
import ru.school.timetable.notifications.NotificationPublisher
import ru.school.timetable.service.ServiceSupervisor
import ru.school.timetable.service.SignalPlayer

/**
 * Ручной DI-контейнер. Hilt намеренно не используется: приложение маленькое,
 * а явные зависимости проще проверить и невозможно случайно запустить сетевой
 * или фоновый компонент.
 */
class AppContainer(
    context: Context,
    val timeProvider: TimeProvider = SystemTimeProvider,
) {
    private val appContext = context.applicationContext
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    val database: TimetableDatabase = TimetableDatabase.create(appContext)
    val timetableRepository = TimetableRepository(
        db = database,
        dao = database.timetableDao(),
        ioDispatcher = ioDispatcher,
        timeProvider = timeProvider,
    )
    val settingsRepository = SettingsRepository(appContext)
    val snapshotRepository = SnapshotRepository(timetableRepository, settingsRepository)
    val notificationFactory = LiveNotificationFactory(appContext, timeProvider)
    val notificationPublisher = NotificationPublisher(
        context = appContext,
        snapshotRepository = snapshotRepository,
        factory = notificationFactory,
        timeProvider = timeProvider,
    )
    val alarmScheduler = AlarmScheduler(appContext, snapshotRepository, timeProvider)
    val homeworkReminderScheduler = HomeworkReminderScheduler(
        appContext,
        settingsRepository,
        timetableRepository,
        timeProvider,
    )
    val signalPlayer = SignalPlayer(appContext)
    val serviceSupervisor = ServiceSupervisor(
        context = appContext,
        applicationScope = applicationScope,
        snapshotRepository = snapshotRepository,
        settingsRepository = settingsRepository,
        timetableRepository = timetableRepository,
        alarmScheduler = alarmScheduler,
        homeworkReminderScheduler = homeworkReminderScheduler,
        notificationPublisher = notificationPublisher,
        timeProvider = timeProvider,
    )
}

class TimetableApp : Application() {
    lateinit var container: AppContainer
        private set

    /**
     * Динамический receiver разблокировки экрана: манифестный на Android 8+
     * событие USER_PRESENT не получает. Регистрация в onCreate сама ничего не
     * планирует — троттлинг и восстановление alarm'ов живут в ServiceSupervisor
     * и срабатывают только по событию.
     */
    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            container.serviceSupervisor.onUserPresent()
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
}
