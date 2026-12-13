package ru.school.timetable.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import ru.school.timetable.TimetableApp
import ru.school.timetable.core.AppLog
import ru.school.timetable.service.TimetableService

/**
 * Единственная точка входа всех alarm'ов. Здесь нет бизнес-логики: решение
 * «показывать ли FGS» принимает сервис по текущему активному окну. Поэтому
 * опоздавший/лишний alarm не может разбудить сервис на всю ночь.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (val action = intent.action) {
            AlarmContract.ACTION_BOUNDARY,
            AlarmContract.ACTION_SIGNAL,
            AlarmContract.ACTION_MINUTE_FALLBACK -> startTimetableService(context, action, intent)
        }
    }

    private fun startTimetableService(context: Context, action: String, source: Intent) {
        val serviceAction = if (action == AlarmContract.ACTION_SIGNAL) {
            TimetableService.ACTION_SIGNAL
        } else {
            TimetableService.ACTION_REFRESH
        }
        val serviceIntent = TimetableService.intent(context, serviceAction).apply {
            if (action == AlarmContract.ACTION_SIGNAL) {
                putExtra(
                    AlarmContract.EXTRA_SIGNAL_KIND,
                    source.getStringExtra(AlarmContract.EXTRA_SIGNAL_KIND),
                )
                putExtra(
                    AlarmContract.EXTRA_SIGNAL_OFFSET,
                    source.getIntExtra(AlarmContract.EXTRA_SIGNAL_OFFSET, -1),
                )
            }
        }
        val started = runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
            true
        }.getOrDefault(false)

        if (!started) {
            // OEM заблокировал старт FGS. Планируем следующую границу из receiver'а,
            // но БЕЗ immediate-повтора: иначе запрет на старт FGS превратился бы
            // в цикл пробуждений каждые 2 секунды.
            rescheduleInBackground(context)
        }
    }

    private fun rescheduleInBackground(context: Context) {
        val pendingResult = goAsync()
        val app = context.applicationContext as TimetableApp
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                app.container.alarmScheduler.scheduleAll(immediateIfActive = false)
            } catch (error: Throwable) {
                // В receiver'е больше нечего сделать: следующий alarm или
                // запуск приложения повторит планирование.
                AppLog.w(TAG, "Alarm reschedule failed", error)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "AlarmReceiver"
    }
}
