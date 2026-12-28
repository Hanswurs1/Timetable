package ru.school.timetable.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders as materialColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import ru.school.timetable.MainActivity
import ru.school.timetable.R
import ru.school.timetable.TimetableApp
import ru.school.timetable.core.AppLog
import ru.school.timetable.data.prefs.AppSettings
import ru.school.timetable.data.prefs.ThemeMode
import ru.school.timetable.data.prefs.localized
import ru.school.timetable.presentation.resolveLocalized
import ru.school.timetable.ui.theme.timetableColorScheme

/**
 * Офлайн-виджет «Timetable» на рабочий стол (Jetpack Glance).
 *
 * Данные читаются из того же [ru.school.timetable.core.SnapshotRepository], что
 * использует сервис и главный экран, а состояние сегмента — из
 * [ru.school.timetable.domain.CombinedScheduleEngine]. Виджет не запускает
 * собственных таймеров и ничего не обновляет по расписанию: `updatePeriodMillis`
 * в `timetable_widget_info.xml` равен нулю, а перерисовка происходит только по
 * событиям через [TimetableWidgetUpdater.updateAll] (изменение расписания или
 * настроек, границы уроков/перемен, системные события, полночь, открытие окна
 * таймера перед первым уроком).
 *
 * Режимы:
 * - урок идёт — статус и «Далее: …» как раньше плюс крупный таймер до конца
 *   урока с подписью «до конца урока»;
 * - перемена — статус и «Далее: …» плюс крупный таймер до начала следующего
 *   урока с подписью «до начала урока»;
 * - до первого урока сегодня — крупный таймер только в окне
 *   `timerPreviewMinutes` (10/30/60 минут), иначе мелкое «начало в ЧЧ:ММ»;
 * - после уроков, в выходной или каникулы — метка ближайшего учебного дня
 *   («Завтра», «Послезавтра» или ДД.ММ), название первого урока и «начало в
 *   ЧЧ:ММ»; таймера нет, он включится после полуночи в окне перед уроком;
 * - будущих уроков нет — только «Нет предстоящих уроков».
 *
 * Крупный отсчёт — системный `Chronometer` из `RemoteViews` (countdown-режим),
 * вставленный в Glance через [AndroidRemoteViews]: он тикает в процессе
 * лаунчера и не будит приложение. Абсолютная цель пересчитывается в
 * `elapsedRealtime`-базу при каждой перерисовке, поэтому обновления виджета не
 * сбрасывают отсчёт.
 */
class TimetableWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = runCatching { loadData(context) }
            .onFailure {
                AppLog.w(TAG, "Widget state load failed", it)
                WidgetMidnightScheduler.schedule(context)
            }
            .getOrNull()
        val colors = widgetColors(data?.settings ?: AppSettings())
        val localized = context.localized()
        val unavailableStatus = localized.getString(R.string.widget_unavailable)
        val unavailableDetail = localized.getString(R.string.widget_unavailable_hint)
        provideContent {
            GlanceTheme(colors = colors) {
                if (data != null) {
                    WidgetBody(
                        status = data.status,
                        time = data.time,
                        detail = data.detail,
                        timer = data.timer,
                        upcoming = data.upcoming,
                        upcomingEmpty = data.upcomingEmpty,
                    )
                } else {
                    WidgetBody(
                        status = unavailableStatus,
                        time = null,
                        detail = unavailableDetail,
                    )
                }
            }
        }
    }

    private suspend fun loadData(context: Context): WidgetData {
        val app = context.applicationContext as? TimetableApp
            ?: error("TimetableApp application context expected")
        val container = app.container
        val snapshot = container.snapshotRepository.load()
        val now = container.timeProvider.now()
        val zone = container.timeProvider.zone()
        val combined = snapshot.combinedEngine()
        val profileState = combined.stateAt(now, zone)
        val nextLesson = combined.nextSchoolLesson(now, zone)
        val model = buildTimetableWidgetPresentation(
            state = profileState.state,
            now = now,
            timerPreviewMinutes = snapshot.settings.timerPreviewMinutes,
            upcomingLesson = nextLesson,
        )
        // Системное обновление (добавление виджета, onUpdate) не проходит через
        // updateAll, поэтому ближайший alarm переносится здесь же: иначе окно
        // таймера перед первым уроком откроется без перерисовки.
        WidgetMidnightScheduler.schedule(
            context = context,
            now = now,
            zone = zone,
            firstLessonStart = nextLesson?.start,
            timerPreviewMinutes = snapshot.settings.timerPreviewMinutes,
        )
        val localized = context.localized()
        return WidgetData(
            status = model.status.resolveLocalized(localized),
            time = model.time?.resolveLocalized(localized),
            detail = model.detail?.resolveLocalized(localized),
            timer = model.timer?.let { timer ->
                WidgetTimerData(
                    caption = timer.caption.resolveLocalized(localized),
                    targetEpochMillis = timer.target.toEpochMilli(),
                )
            },
            upcoming = model.upcoming?.let { upcoming ->
                WidgetUpcomingData(
                    lessonTitle = upcoming.lessonTitle.resolveLocalized(localized),
                )
            },
            upcomingEmpty = model.upcomingEmpty,
            settings = snapshot.settings,
        )
    }

    private fun widgetColors(settings: AppSettings): ColorProviders {
        val light = timetableColorScheme(
            accent = settings.accent,
            darkTheme = false,
            amoled = false,
        )
        val dark = timetableColorScheme(
            accent = settings.accent,
            darkTheme = true,
            amoled = settings.amoledBlack,
        )
        return when (settings.themeMode) {
            ThemeMode.LIGHT -> materialColorProviders(light)
            ThemeMode.DARK -> materialColorProviders(dark)
            ThemeMode.SYSTEM -> materialColorProviders(light = light, dark = dark)
        }
    }

    private data class WidgetData(
        val status: String,
        val time: String?,
        val detail: String?,
        val timer: WidgetTimerData?,
        val upcoming: WidgetUpcomingData?,
        val upcomingEmpty: Boolean,
        val settings: AppSettings,
    )

    private companion object {
        const val TAG = "TimetableWidget"
    }
}

private data class WidgetTimerData(
    val caption: String,
    val targetEpochMillis: Long,
)

private data class WidgetUpcomingData(
    val lessonTitle: String,
)

@Composable
private fun WidgetBody(
    status: String,
    time: String?,
    detail: String?,
    timer: WidgetTimerData? = null,
    upcoming: WidgetUpcomingData? = null,
    upcomingEmpty: Boolean = false,
) {
    val colors = GlanceTheme.colors
    val compact = timer != null || upcoming != null
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.widgetBackground)
            .appWidgetBackground()
            .widgetCornerRadius()
            .clickable(actionStartActivity<MainActivity>())
            .padding(
                horizontal = 12.dp,
                vertical = if (compact) 2.dp else 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            upcoming != null -> UpcomingContent(status = status, time = time, upcoming = upcoming)
            upcomingEmpty -> Text(
                text = status,
                modifier = GlanceModifier.fillMaxWidth(),
                style = TextStyle(
                    color = colors.onBackground,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 2,
            )
            timer != null -> TimerContent(status = status, detail = detail, timer = timer)
            else -> StatusContent(status = status, time = time, detail = detail)
        }
    }
}

/** Режимы без крупного таймера: «Скоро начало» днём или «нет данных». */
@Composable
private fun StatusContent(
    status: String,
    time: String?,
    detail: String?,
) {
    val colors = GlanceTheme.colors
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = status,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (time != null) {
            Text(
                text = time,
                modifier = GlanceModifier.padding(start = 8.dp),
                style = TextStyle(
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
    if (detail != null) {
        Text(
            text = detail,
            modifier = GlanceModifier.padding(top = 2.dp),
            style = TextStyle(
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
            ),
            maxLines = 1,
        )
    }
}

/**
 * Урок, перемена или окно перед первым уроком: сверху статус и «Далее»,
 * снизу крупный моноширинный Chronometer и мелкая подпись.
 */
@Composable
private fun TimerContent(
    status: String,
    detail: String?,
    timer: WidgetTimerData,
) {
    val colors = GlanceTheme.colors
    val context = LocalContext.current
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = status,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                color = colors.onBackground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (detail != null) {
            Text(
                text = detail,
                modifier = GlanceModifier
                    .defaultWeight()
                    .padding(start = 6.dp),
                style = TextStyle(
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp,
                ),
                maxLines = 1,
            )
        }
    }
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(top = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AndroidRemoteViews(
            remoteViews = timerRemoteViews(
                context = context,
                targetEpochMillis = timer.targetEpochMillis,
                primary = colors.primary,
            ),
            modifier = GlanceModifier.defaultWeight(),
        )
        Text(
            text = timer.caption,
            modifier = GlanceModifier.padding(start = 4.dp),
            style = TextStyle(
                color = colors.onSurfaceVariant,
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
    }
}

/** Будущий учебный день: метка дня не сжимается, название урока обрезается многоточием. */
@Composable
private fun UpcomingContent(
    status: String,
    time: String?,
    upcoming: WidgetUpcomingData,
) {
    val colors = GlanceTheme.colors
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = status,
            modifier = GlanceModifier.padding(end = 4.dp),
            style = TextStyle(
                color = colors.onBackground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Text(
            text = upcoming.lessonTitle,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(
                color = colors.onBackground,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
    if (time != null) {
        Text(
            text = time,
            modifier = GlanceModifier.padding(top = 1.dp),
            style = TextStyle(
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

private fun timerRemoteViews(
    context: Context,
    targetEpochMillis: Long,
    primary: ColorProvider,
): RemoteViews {
    val remoteViews = RemoteViews(context.packageName, R.layout.widget_upcoming_timer)
    val base = SystemClock.elapsedRealtime() + (targetEpochMillis - System.currentTimeMillis())
    remoteViews.setChronometer(
        R.id.widget_upcoming_chronometer,
        base,
        null,
        true,
    )
    remoteViews.setChronometerCountDown(R.id.widget_upcoming_chronometer, true)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        applyDayNightTextColor(
            remoteViews = remoteViews,
            dayArgb = primary.resolveArgb(context, night = false),
            nightArgb = primary.resolveArgb(context, night = true),
        )
    } else {
        remoteViews.setTextColor(
            R.id.widget_upcoming_chronometer,
            primary.getColor(context).toArgb(),
        )
    }
    return remoteViews
}

@RequiresApi(Build.VERSION_CODES.S)
private fun applyDayNightTextColor(
    remoteViews: RemoteViews,
    dayArgb: Int,
    nightArgb: Int,
) {
    remoteViews.setColorInt(
        R.id.widget_upcoming_chronometer,
        "setTextColor",
        dayArgb,
        nightArgb,
    )
}

/**
 * Резолвит цвет [ColorProvider] для дневной или ночной темы лаунчера, не
 * обращаясь к внутреннему `DayNightColorProvider` из Glance. Для фиксированной
 * темы виджета оба значения совпадают.
 */
private fun ColorProvider.resolveArgb(context: Context, night: Boolean): Int {
    val nightMode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    val configuration = Configuration(context.resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
    }
    return getColor(context.createConfigurationContext(configuration)).toArgb()
}

private fun GlanceModifier.widgetCornerRadius(): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        this
    }
