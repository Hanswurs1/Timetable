package ru.school.timetable.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import ru.school.timetable.core.AppSnapshot
import ru.school.timetable.core.SnapshotRepository
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.domain.model.DayState
import java.time.Instant

data class PreparedLiveNotification(
    val notification: Notification,
    val state: DayState,
    val snapshot: AppSnapshot,
    val profileId: String,
)

class NotificationPublisher(
    private val context: Context,
    private val snapshotRepository: SnapshotRepository,
    private val factory: LiveNotificationFactory,
    private val timeProvider: TimeProvider = SystemTimeProvider,
) {
    suspend fun prepare(now: Instant = timeProvider.now()): PreparedLiveNotification {
        val snapshot = snapshotRepository.load()
        val display = snapshot.combinedEngine().stateAt(now, timeProvider.zone())
        return PreparedLiveNotification(
            factory.buildLive(
                state = display.state,
                settings = snapshot.settings,
                now = now,
                homework = snapshot.timetable.homework,
                profileId = display.profileId,
            ),
            display.state,
            snapshot,
            display.profileId,
        )
    }

    suspend fun publishLatest(now: Instant = timeProvider.now()): PreparedLiveNotification {
        val prepared = prepare(now)
        post(prepared.notification)
        return prepared
    }

    fun post(notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // Пользователь отказал в уведомлениях. FGS может стартовать, но
            // пользователь его не увидит; не падаем и продолжаем расписание.
            return false
        }
        return runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            manager.notify(NotificationContract.LIVE_NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    fun cancelLive() {
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(NotificationContract.LIVE_NOTIFICATION_ID)
        }
    }

    fun loadingNotification(): Notification = factory.buildLoading()
}
