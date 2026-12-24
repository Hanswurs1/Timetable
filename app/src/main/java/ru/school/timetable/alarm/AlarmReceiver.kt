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
import ru.school.timetable.core.EnergyContract
import ru.school.timetable.service.ServiceSupervisor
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
            AlarmContract.ACTION_MINUTE_FALLBACK -> {
                val supervisor =
                    (context.applicationContext as TimetableApp).container.serviceSupervisor
                // Wake lock-мост: процессор не должен уснуть между onReceive()
                // и TimetableService.onStartCommand() на агрессивных прошивках.
                // Снимается сервисом после подъёма foreground; если сервис не
                // стартовал — в finally перепланирования; потолок по timeout.
                supervisor.acquireWakeLock()
                startTimetableService(context, action, intent, supervisor)
            }
        }
    }

    private fun startTimetableService(
        context: Context,
        action: String,
        source: Intent,
        supervisor: ServiceSupervisor,
    ) {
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
        val startVersion = supervisor.currentServiceStartVersion()
        val started = runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }.onFailure {
            AppLog.w(TAG, "Service start failed: exception", it)
        }.isSuccess

        if (started) {
            // На холодном старте не отдаём broadcast-окно сразу после
            // startForegroundService(): процесс может быть заморожен до входа
            // в TimetableService.onStartCommand(). Ждём сигнал onServiceStarted
            // либо короткий таймаут, чтобы не держать receiver дольше нужного.
            awaitServiceStart(supervisor, startVersion)
        } else {
            // OEM заблокировал старт FGS. Планируем следующую границу из receiver'а,
            // но БЕЗ immediate-повтора: иначе запрет на старт FGS превратился бы
            // в цикл пробуждений каждые 2 секунды.
            rescheduleInBackground(supervisor)
        }
    }

    private fun awaitServiceStart(supervisor: ServiceSupervisor, startVersion: Long) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                supervisor.awaitServiceStart(startVersion, SERVICE_START_WAIT_MS)
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private fun rescheduleInBackground(supervisor: ServiceSupervisor) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch {
            try {
                supervisor.rescheduleAlarmsAfterFailure()
            } finally {
                supervisor.releaseWakeLock()
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    private companion object {
        const val TAG = "AlarmReceiver"

        /** Максимальное удержание broadcast-окна до входа сервиса в onStartCommand. */
        const val SERVICE_START_WAIT_MS = EnergyContract.RECEIVER_START_WAIT_MS
    }
}
