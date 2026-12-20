package ru.school.timetable.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import ru.school.timetable.R
import ru.school.timetable.data.prefs.localized

object NotificationChannels {
    const val HOMEWORK_CHANNEL_ID = "homework_reminders_v1"

    /**
     * Канал обязан быть IMPORTANCE_HIGH, чтобы локскрин не понижал уведомление.
     * При этом звук и вибрация канала ВЫКЛЮЧЕНЫ: уведомление перестраивается на
     * каждой границе урока, и оно не должно звучать. Звонки — отдельный MediaPlayer.
     */
    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val localized = context.localized()
        val channel = NotificationChannel(
            NotificationContract.LIVE_CHANNEL_ID,
            localized.getString(R.string.channel_live_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = localized.getString(R.string.channel_live_description)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setBypassDnd(false)
        }
        manager.createNotificationChannel(channel)

        val homework = NotificationChannel(
            HOMEWORK_CHANNEL_ID,
            localized.getString(R.string.channel_homework_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = localized.getString(R.string.channel_homework_description)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setShowBadge(true)
        }
        manager.createNotificationChannel(homework)
    }
}
