package ru.school.timetable.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import ru.school.timetable.R

object NotificationChannels {
    /**
     * Канал обязан быть IMPORTANCE_HIGH, чтобы локскрин не понижал уведомление.
     * При этом звук и вибрация канала ВЫКЛЮЧЕНЫ: уведомление перестраивается на
     * каждой границе урока, и оно не должно звучать. Звонки — отдельный MediaPlayer.
     */
    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            NotificationContract.LIVE_CHANNEL_ID,
            context.getString(R.string.channel_live_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_live_description)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            setBypassDnd(false)
        }
        manager.createNotificationChannel(channel)
    }
}
