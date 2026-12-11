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
import ru.school.timetable.data.prefs.AccentChoice
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.domain.model.DayKind
import ru.school.timetable.domain.model.DayState
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Phase
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil

@SuppressLint("InlinedApi") // CATEGORY_STOPWATCH — строковая константа, безопасна на API 26+.
class LiveNotificationFactory(private val context: Context) {

    fun buildLoading(): Notification {
        val builder = platformBuilder()
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.notification_accent))
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.notification_loading))
            .setContentIntent(openScheduleIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSound(null)
            .setVibrate(null)
            .setDefaults(0)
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
        now: Instant = Instant.now(),
        homework: List<Homework> = emptyList(),
    ): Notification {
        val title = buildTitle(state, now)
        val baseText = buildText(state)
        val textWithFallback = if (settings.useMinuteFallback) {
            baseText + buildFallbackSuffix(state, now)
        } else {
            baseText
        }
        val text = listOfNotNull(textWithFallback, lessonDetails(state), homeworkSuffix(homework, state.date))
            .joinToString("\n")
        val subText = buildSubText(state)
        val endForChronometer = state.segmentEnd.takeIf { it.isAfter(now) }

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
            .setSound(null)
            .setVibrate(null)
            .setDefaults(0)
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

        addActions(builder, state)
        return builder.build()
    }

    private fun platformBuilder(): Notification.Builder =
        Notification.Builder(context, NotificationContract.LIVE_CHANNEL_ID)

    private fun addActions(builder: Notification.Builder, state: DayState) {
        if (state.kind == DayKind.SCHOOL_DAY) {
            builder.addAction(
                action(
                    action = NotificationContract.ACTION_MARK_DAY_OFF,
                    requestCode = 2101,
                    title = context.getString(R.string.notification_action_day_off),
                    extras = mapOf(NotificationContract.EXTRA_EPOCH_DAY to state.date.toEpochDay()),
                ),
            )
        }

        val cancellable = cancellableLesson(state)
        if (cancellable != null) {
            builder.addAction(
                action(
                    action = NotificationContract.ACTION_CANCEL_LESSON,
                    requestCode = 2102,
                    title = context.getString(R.string.notification_action_cancel_lesson),
                    extras = mapOf(
                        NotificationContract.EXTRA_EPOCH_DAY to state.date.toEpochDay(),
                        NotificationContract.EXTRA_LESSON_ID to cancellable.id,
                    ),
                ),
            )
        }

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notification),
                context.getString(R.string.notification_action_open),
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

    private fun buildTitle(state: DayState, now: Instant): String = when (state.phase) {
        Phase.LESSON -> state.lesson?.let(::lessonTitle) ?: context.getString(R.string.notif_title_lesson)
        Phase.BEFORE_SCHOOL -> {
            val lesson = state.nextLesson
            if (lesson != null) {
                val minutes = ceil(
                    Duration.between(now, state.segmentEnd).seconds.coerceAtLeast(0) / 60.0,
                ).toInt()
                if (minutes in 1..60) smartLessonTitle(lesson, minutes) else lessonSoonTitle(lesson)
            } else {
                context.getString(R.string.notif_title_school)
            }
        }
        Phase.BREAK -> {
            val minutes = Duration.between(state.segmentStart, state.segmentEnd).toMinutes().toInt()
            context.getString(R.string.notif_title_break, minutes.coerceAtLeast(1))
        }
        Phase.AFTER_SCHOOL -> context.getString(R.string.notif_title_after_school)
        Phase.DAY_OFF -> context.getString(R.string.notif_title_day_off)
        Phase.HOLIDAY -> state.holidayTitle?.takeIf(String::isNotBlank)
            ?.let { context.getString(R.string.notif_title_holiday, it) }
            ?: context.getString(R.string.notif_title_day_off)
    }

    private fun lessonSoonTitle(lesson: Lesson): String = if (lesson.title.isBlank()) {
        context.getString(R.string.notif_title_soon_plain, lesson.number)
    } else {
        context.getString(R.string.notif_title_soon, lesson.number, lesson.title)
    }

    private fun smartLessonTitle(lesson: Lesson, minutes: Int): String {
        val subject = lesson.title.ifBlank {
            context.getString(R.string.notif_subject_plain, lesson.number)
        }
        return if (lesson.room.isNotBlank()) {
            context.getString(R.string.notif_title_smart, minutes, subject, lesson.room)
        } else {
            context.getString(R.string.notif_title_smart_no_room, minutes, subject)
        }
    }

    private fun lessonTitle(lesson: Lesson): String = if (lesson.title.isBlank()) {
        context.getString(R.string.notif_title_lesson_plain, lesson.number)
    } else {
        context.getString(R.string.notif_title_lesson_named, lesson.number, lesson.title)
    }

    private fun buildText(state: DayState): String = when (state.phase) {
        Phase.LESSON -> {
            val lesson = state.lesson
            val next = state.nextLesson?.takeIf { state.nextLessonDate == state.date }
            val end = formatMinute(state.segmentEnd, state.zone)
            when {
                lesson == null -> context.getString(R.string.notif_text_last_lesson, end)
                next == null -> context.getString(R.string.notif_text_last_lesson, end)
                next.startMinute > lesson.endMinute -> {
                    val breakMinutes = next.startMinute - lesson.endMinute
                    context.getString(R.string.notif_text_lesson_to_break, end, breakMinutes)
                }
                next.title.isBlank() -> context.getString(R.string.notif_text_lesson_next, end, next.number)
                else -> context.getString(
                    R.string.notif_text_lesson_next_named,
                    end,
                    next.number,
                    next.title,
                )
            }
        }

        Phase.BEFORE_SCHOOL -> {
            val next = state.nextLesson
            val end = formatMinute(state.segmentEnd, state.zone)
            if (next == null || next.title.isBlank()) {
                context.getString(R.string.notif_text_before_plain, end)
            } else {
                context.getString(R.string.notif_text_before_named, end, next.title)
            }
        }

        Phase.BREAK -> {
            val next = state.nextLesson
            val end = formatMinute(state.segmentEnd, state.zone)
            when {
                next == null -> context.getString(R.string.notif_text_break_end, end)
                next.title.isBlank() -> context.getString(R.string.notif_text_break_next, end, next.number)
                else -> context.getString(
                    R.string.notif_text_break_next_named,
                    end,
                    next.number,
                    next.title,
                )
            }
        }

        Phase.AFTER_SCHOOL, Phase.DAY_OFF, Phase.HOLIDAY -> nextSchoolText(state)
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
                add(context.getString(R.string.notif_lesson_details_room, it))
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
        return context.getString(R.string.notif_homework_suffix, dueToday, dueTomorrow)
    }

    private fun nextSchoolText(state: DayState): String {
        val nextDate = state.nextLessonDate
        val nextLesson = state.nextLesson
        if (nextDate == null || nextLesson == null || state.nextSchoolStart == null) {
            return context.getString(R.string.notif_text_no_next_school)
        }
        val day = weekdayLabel(nextDate.dayOfWeek)
        val time = formatMinute(state.nextSchoolStart, state.zone)
        return if (nextLesson.title.isBlank()) {
            context.getString(R.string.notif_text_next_day, day, time)
        } else {
            context.getString(R.string.notif_text_next_day_named, day, time, nextLesson.title)
        }
    }

    private fun buildSubText(state: DayState): String {
        val day = weekdayLabel(state.date.dayOfWeek)
        return when (state.phase) {
            Phase.LESSON -> {
                val position = (state.lessonIndex ?: 0) + 1
                context.getString(R.string.notif_subtext_position, position, state.totalLessons, day)
            }

            Phase.BEFORE_SCHOOL -> context.getString(
                R.string.notif_subtext_position,
                1,
                state.totalLessons,
                day,
            )

            Phase.BREAK -> context.getString(
                R.string.notif_subtext_after_lesson,
                (state.lessonIndex ?: 0).coerceAtLeast(1),
                state.totalLessons,
                day,
            )

            Phase.AFTER_SCHOOL -> context.getString(R.string.notif_subtext_day, day)
            Phase.DAY_OFF -> context.getString(R.string.notif_subtext_day_off, day)
            Phase.HOLIDAY -> context.getString(R.string.notif_subtext_holiday, day)
        }
    }

    private fun buildFallbackSuffix(state: DayState, now: Instant): String {
        val seconds = Duration.between(now, state.segmentEnd).seconds.coerceAtLeast(0)
        return if (seconds < 60) {
            context.getString(R.string.notif_fallback_less_than_minute)
        } else {
            val minutes = ceil(seconds / 60.0).toInt()
            context.getString(R.string.notif_fallback_minutes, minutes)
        }
    }

    private fun weekdayLabel(day: DayOfWeek): String {
        val values = context.resources.getStringArray(R.array.weekdays_short)
        return values.getOrElse(day.value - 1) { day.name.take(2) }
    }

    private fun formatMinute(instant: Instant, zone: ZoneId): String {
        val time = instant.atZone(zone).toLocalTime()
        return String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute)
    }

    private fun accentArgb(accent: AccentChoice): Int = when (accent) {
        AccentChoice.BLUE -> Color.rgb(46, 91, 255)
        AccentChoice.TEAL -> Color.rgb(0, 137, 123)
        AccentChoice.PURPLE -> Color.rgb(103, 80, 164)
        AccentChoice.ORANGE -> Color.rgb(230, 111, 0)
        AccentChoice.ROSE -> Color.rgb(194, 24, 91)
    }
}
