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
import ru.school.timetable.domain.model.DayState
import java.time.Instant
import java.time.ZoneId

data class PreparedLiveNotification(
    val notification: Notification,
    val state: DayState,
    val snapshot: AppSnapshot,
)

class NotificationPublisher(
    private val context: Context,
    private val snapshotRepository: SnapshotRepository,
    private val factory: LiveNotificationFactory,
) {
    suspend fun prepare(now: Instant = Instant.now()): PreparedLiveNotification {
        val snapshot = snapshotRepository.load()
        val state = snapshot.engine().stateAt(now, ZoneId.systemDefault())
        return PreparedLiveNotification(
            factory.buildLive(
                state = state,
                settings = snapshot.settings,
                now = now,
                homework = snapshot.timetable.homework,
                profileId = snapshot.timetable.profileId,
            ),
            state,
            snapshot,
        )
    }

    suspend fun publishLatest(now: Instant = Instant.now()): PreparedLiveNotification {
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
