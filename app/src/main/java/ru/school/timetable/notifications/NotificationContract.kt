package ru.school.timetable.notifications

object NotificationContract {
    const val LIVE_CHANNEL_ID = "lesson_live_v1"
    const val LIVE_NOTIFICATION_ID = 1001
    const val GROUP_KEY = "ru.school.timetable.LIVE"

    const val ACTION_MARK_DAY_OFF = "ru.school.timetable.action.MARK_DAY_OFF"
    const val ACTION_CANCEL_LESSON = "ru.school.timetable.action.CANCEL_LESSON"
    const val ACTION_OPEN_SCHEDULE = "ru.school.timetable.action.OPEN_SCHEDULE"

    const val EXTRA_EPOCH_DAY = "epoch_day"
    const val EXTRA_LESSON_ID = "lesson_id"
    const val EXTRA_PROFILE_ID = "profile_id"
}
