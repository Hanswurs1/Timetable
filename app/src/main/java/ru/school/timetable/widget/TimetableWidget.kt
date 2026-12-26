package ru.school.timetable.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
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
 * Офлайн-виджет «Расписание» на рабочий стол (Jetpack Glance).
 *
 * Данные читаются из того же [ru.school.timetable.core.SnapshotRepository], что
 * использует сервис и главный экран, а состояние сегмента — из
 * [ru.school.timetable.domain.CombinedScheduleEngine]. Виджет не запускает
 * собственных таймеров и ничего не обновляет по расписанию: `updatePeriodMillis`
 * в `timetable_widget_info.xml` равен нулю, а перерисовка происходит только по
 * событиям через [TimetableWidgetUpdater.updateAll] (изменение расписания или
 * настроек, границы уроков/перемен, системные события).
 */
class TimetableWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = runCatching { loadData(context) }
            .onFailure { AppLog.w(TAG, "Widget state load failed", it) }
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
        val profileState = snapshot.combinedEngine().stateAt(now, zone)
        val model = buildTimetableWidgetPresentation(
            state = profileState.state,
            now = now,
            timerPreviewMinutes = snapshot.settings.timerPreviewMinutes,
        )
        val localized = context.localized()
        return WidgetData(
            status = model.status.resolveLocalized(localized),
            time = model.time?.resolveLocalized(localized),
            detail = model.detail?.resolveLocalized(localized),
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
        val settings: AppSettings,
    )

    private companion object {
        const val TAG = "TimetableWidget"
    }
}

@Composable
private fun WidgetBody(
    status: String,
    time: String?,
    detail: String?,
) {
    val colors = GlanceTheme.colors
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.widgetBackground)
            .appWidgetBackground()
            .widgetCornerRadius()
            .clickable(actionStartActivity<MainActivity>())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
}

private fun GlanceModifier.widgetCornerRadius(): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        this
    }
