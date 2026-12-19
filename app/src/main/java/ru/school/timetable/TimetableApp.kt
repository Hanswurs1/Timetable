package ru.school.timetable

import android.app.Application
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ru.school.timetable.alarm.AlarmScheduler
import ru.school.timetable.alarm.HomeworkReminderScheduler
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
        // Планирование здесь намеренно НЕ выполняется. Процесс может стартовать
        // сразу из AlarmReceiver/SystemEventReceiver, и параллельный scheduleAll()
        // из Application затёр бы их immediate-alarm, оставив пользователя без
        // уведомления до следующей границы. Каждая точка входа планирует сама.
    }
}
