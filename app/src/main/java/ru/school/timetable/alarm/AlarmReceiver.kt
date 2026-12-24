package ru.school.timetable.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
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
            AlarmContract.ACTION_MINUTE_FALLBACK -> {
                // Wake lock-мост: процессор не должен уснуть между onReceive()
                // и TimetableService.onStartCommand() на агрессивных прошивках.
                // Снимается сервисом после подъёма foreground; если сервис не
                // стартовал — в finally перепланирования; потолок по timeout.
                acquireWakeLock(context.applicationContext)
                startTimetableService(context, action, intent)
            }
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
                releaseWakeLock()
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmReceiver"
        private const val WAKE_LOCK_TAG = "ru.school.timetable:alarm"

        /** Жёсткий потолок §0: мост между receiver и сервисом — не дольше 10 секунд. */
        private const val WAKE_LOCK_TIMEOUT_MS = 10_000L

        private var wakeLock: PowerManager.WakeLock? = null

        /**
         * Захватывает общий wake lock перед стартом сервиса. Повторный захват
         * перезапускает таймаут (release + acquire), множество alarm'ов в одну
         * границу не плодят отдельных блокировок. Снимается
         * [releaseWakeLock] из TimetableService или по истечении timeout.
         */
        @Synchronized
        fun acquireWakeLock(context: Context) {
            runCatching {
                val lock = wakeLock ?: context.getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                    ?.apply { setReferenceCounted(false) }
                    ?.also { wakeLock = it }
                    ?: return
                if (lock.isHeld) lock.release()
                lock.acquire(WAKE_LOCK_TIMEOUT_MS)
            }.onFailure { AppLog.w(TAG, "Alarm wake lock acquire failed", it) }
        }

        /** Идемпотентно снимает мост-блокировку; вызывается сервисом и при отмене. */
        @Synchronized
        fun releaseWakeLock() {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            }
        }
    }
}
