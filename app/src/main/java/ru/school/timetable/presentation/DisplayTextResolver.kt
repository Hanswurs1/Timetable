package ru.school.timetable.presentation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import ru.school.timetable.R
import ru.school.timetable.data.prefs.localized
import java.time.DayOfWeek

/** Разрешение [DisplayText] для Android-контекста (уведомления, сервис). */
fun DisplayText.resolve(context: Context): String = resolveLocalized(context.localized())

/** Разрешение [DisplayText] для уже локализованного контекста (например, виджет). */
fun DisplayText.resolveLocalized(localized: Context): String =
    resolve(localized, localized.resources.getStringArray(R.array.weekdays_short))

/** Разрешение [DisplayText] внутри Compose-экрана. */
@Composable
fun DisplayText.resolveComposable(): String {
    val weekdays = stringArrayResource(R.array.weekdays_short)
    return when (this) {
        is DisplayText.Raw -> value
        is DisplayText.WeekdayShort -> weekdayLabel(weekdays, day)
        is DisplayText.Res -> {
            val resolvedArgs = ArrayList<Any>(args.size)
            for (arg in args) {
                resolvedArgs.add(if (arg is DisplayText) arg.resolveComposable() else arg)
            }
            stringResource(id, *resolvedArgs.toTypedArray())
        }
    }
}

private fun DisplayText.resolve(localized: Context, weekdays: Array<String>): String =
    when (this) {
        is DisplayText.Raw -> value
        is DisplayText.WeekdayShort -> weekdayLabel(weekdays, day)
        is DisplayText.Res -> {
            val resolvedArgs = ArrayList<Any>(args.size)
            for (arg in args) {
                resolvedArgs.add(
                    if (arg is DisplayText) arg.resolve(localized, weekdays) else arg,
                )
            }
            localized.getString(id, *resolvedArgs.toTypedArray())
        }
    }

private fun weekdayLabel(weekdays: Array<String>, day: DayOfWeek): String =
    weekdays.getOrElse(day.value - 1) { day.name.take(2) }
