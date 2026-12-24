package ru.school.timetable.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import ru.school.timetable.MainActivity
import ru.school.timetable.R
import ru.school.timetable.alarm.NotificationActionReceiver
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.localized
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import ru.school.timetable.presentation.buildDayPresentation
import ru.school.timetable.presentation.resolve
import java.time.Instant
import java.time.LocalDate
import kotlin.math.ceil

@SuppressLint("InlinedApi") // CATEGORY_STOPWATCH — строковая константа, безопасна на API 26+.
class LiveNotificationFactory(
    private val context: Context,
    private val timeProvider: TimeProvider = SystemTimeProvider,
) {

    fun buildLoading(): Notification {
        val builder = platformBuilder()
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(text(R.string.app_name))
            .setContentText(text(R.string.notification_loading))
            .setContentIntent(openScheduleIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setLocalOnly(true)
            .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    fun buildLive(
        state: DayState,
        settings: AppSettings,
        now: Instant = timeProvider.now(),
        homework: List<Homework> = emptyList(),
        profileId: String = "main",
    ): Notification {
        val presentation = buildDayPresentation(
            state = state,
            now = now,
            timerPreviewMinutes = settings.timerPreviewMinutes,
        ).notificationDisplay()
        val title = presentation.title.resolve(context)
        val baseText = presentation.text.resolve(context)
        val textWithFallback = if (settings.useMinuteFallback) {
            baseText + buildFallbackSuffix(state, now)
        } else {
            baseText
        }
        val text = listOfNotNull(textWithFallback, lessonDetails(state), homeworkSuffix(homework, state.date))
            .joinToString("\n")
        val subText = presentation.subText.resolve(context)
        val endForChronometer = presentation.chronometerTarget

        val builder = platformBuilder()
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(accentArgb(settings.accent))
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(subText)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openScheduleIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // STOPWATCH, а не ALARM: это длительное «живое» уведомление с обратным
            // отсчётом, а не событие будильника. Категория не запускает звук.
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setLocalOnly(true)
            .setNumber(state.totalLessons)

        if (endForChronometer != null) {
            // КРИТИЧНО: Notification.when — это WALL CLOCK (epoch millis), а не
            // elapsedRealtime. Системный Chronometer уведомления сам считает разницу
            // до when и тикает без участия процесса. Не путать с View.Chronometer,
            // где base задаётся в elapsedRealtime.
            builder
                .setWhen(endForChronometer.toEpochMilli())
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            builder
                .setWhen(now.toEpochMilli())
                .setUsesChronometer(false)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }

        addActions(builder, state, profileId)
        return builder.build()
    }

    private fun platformBuilder(): Notification.Builder =
        Notification.Builder(context, NotificationContract.LIVE_CHANNEL_ID)

    private fun text(id: Int, vararg formatArgs: Any): String =
        context.localized().getString(id, *formatArgs)

    private fun addActions(builder: Notification.Builder, state: DayState, profileId: String) {
        if (state.kind == DayKind.SCHOOL_DAY) {
            builder.addAction(
                action(
                    action = NotificationContract.ACTION_MARK_DAY_OFF,
                    requestCode = 2101,
                    title = text(R.string.notification_action_day_off),
                    extras = mapOf(
                        NotificationContract.EXTRA_EPOCH_DAY to state.date.toEpochDay(),
                        NotificationContract.EXTRA_PROFILE_ID to profileId,
                    ),
                ),
            )
        }

        val cancellable = cancellableLesson(state)
        if (cancellable != null) {
            builder.addAction(
                action(
                    action = NotificationContract.ACTION_CANCEL_LESSON,
                    requestCode = 2102,
                    title = text(R.string.notification_action_cancel_lesson),
                    extras = mapOf(
                        NotificationContract.EXTRA_EPOCH_DAY to state.date.toEpochDay(),
                        NotificationContract.EXTRA_LESSON_ID to cancellable.id,
                        NotificationContract.EXTRA_PROFILE_ID to profileId,
                    ),
                ),
            )
        }

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notification),
                text(R.string.notification_action_open),
                openScheduleIntent(),
            ).build(),
        )
    }

    private fun cancellableLesson(state: DayState): Lesson? {
        val lesson = when (state.phase) {
            Phase.LESSON -> state.lesson
            Phase.BEFORE_SCHOOL -> state.nextLesson
            Phase.BREAK -> state.nextLesson
            else -> null
        }
        return lesson?.takeIf { state.nextLessonDate == state.date }
    }

    private fun action(
        action: String,
        requestCode: Int,
        title: String,
        extras: Map<String, Any>,
    ): Notification.Action {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            extras.forEach { (key, value) ->
                when (value) {
                    is Long -> putExtra(key, value)
                    is String -> putExtra(key, value)
                }
            }
        }
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            Icon.createWithResource(context, R.drawable.ic_notification),
            title,
            pending,
        ).build()
    }

    private fun openScheduleIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = NotificationContract.ACTION_OPEN_SCHEDULE
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            2100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun lessonDetails(state: DayState): String? {
        val lesson = when (state.phase) {
            Phase.LESSON -> state.lesson
            Phase.BEFORE_SCHOOL, Phase.BREAK -> state.nextLesson
            else -> null
        } ?: return null
        val parts = buildList {
            lesson.teacherName.takeIf(String::isNotBlank)?.let(::add)
            lesson.room.takeIf(String::isNotBlank)?.let {
                add(text(R.string.notif_lesson_details_room, it))
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun homeworkSuffix(homework: List<Homework>, today: LocalDate): String? {
        val pending = homework.filter {
            !it.done && (it.dueDate == today || it.dueDate == today.plusDays(1))
        }
        if (pending.isEmpty()) return null
        val dueToday = pending.count { it.dueDate == today }
        val dueTomorrow = pending.size - dueToday
        return text(R.string.notif_homework_suffix, dueToday, dueTomorrow)
    }

    private fun buildFallbackSuffix(state: DayState, now: Instant): String {
        val seconds = java.time.Duration.between(now, state.segmentEnd).seconds.coerceAtLeast(0)
        return if (seconds < 60) {
            text(R.string.notif_fallback_less_than_minute)
        } else {
            val minutes = ceil(seconds / 60.0).toInt()
            text(R.string.notif_fallback_minutes, minutes)
        }
    }

    private fun accentArgb(accent: AccentChoice): Int = when (accent) {
        AccentChoice.BLUE -> Color.rgb(46, 91, 255)
        AccentChoice.TEAL -> Color.rgb(0, 137, 123)
        AccentChoice.PURPLE -> Color.rgb(103, 80, 164)
        AccentChoice.ORANGE -> Color.rgb(230, 111, 0)
        AccentChoice.ROSE -> Color.rgb(194, 24, 91)
    }
}
