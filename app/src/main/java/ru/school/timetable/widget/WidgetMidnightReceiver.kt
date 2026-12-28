package ru.school.timetable.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school.timetable.core.AppLog

/**
 * Срабатывание единственного alarm виджета (полночь или открытие окна таймера
 * перед первым уроком): только обновляет виджет и переносит следующий alarm,
 * не запускает foreground-сервис и не трогает остальные будильники расписания.
 */
class WidgetMidnightReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WidgetMidnightScheduler.ACTION_WIDGET_MIDNIGHT) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext ?: context
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                TimetableWidgetUpdater.updateAll(appContext)
            } catch (error: Throwable) {
                AppLog.w(TAG, "Widget refresh update failed", error)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "WidgetMidnightReceiver"
    }
}
