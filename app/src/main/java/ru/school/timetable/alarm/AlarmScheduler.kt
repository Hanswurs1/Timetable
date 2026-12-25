package ru.school.timetable.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.school.timetable.MainActivity
import ru.school.timetable.core.AppSnapshot
import ru.school.timetable.core.SnapshotRepository
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.domain.model.ActiveWindow
import ru.school.timetable.domain.model.SignalOccurrence
import ru.school.timetable.domain.model.SignalRule
import ru.school.timetable.service.TimetableService
import java.time.Instant

data class PlannedSignal(
    val slot: Int,
    val rule: SignalRule,
    val occurrence: SignalOccurrence,
)

data class AlarmPlan(
    val boundaryAt: Instant?,
    val fallbackAt: Instant?,
    val signals: List<PlannedSignal>,
    val activeWindow: ActiveWindow?,
    val exactAllowed: Boolean,
)

/**
 * Конец перемены и начало следующего урока — одна и та же граница, как и
 * конец урока с началом перемены. Если пользователь включил оба правила с
 * одинаковым оффсетом, ставить два точных alarm'а и играть два сигнала нельзя:
 * оставляем одно срабатывание на момент времени. При разных оффсетах времена
 * различаются, поэтому оба предупреждения сохраняются.
 */
internal fun dedupeSignalsByTime(signals: List<PlannedSignal>): List<PlannedSignal> =
    signals
        .sortedWith(
            compareBy<PlannedSignal>(
                { it.occurrence.time },
                { it.rule.kind.ordinal },
                { it.rule.offsetMinutes },
            ),
        )
        .distinctBy { it.occurrence.time }

/**
 * Единственный владелец точных alarm'ов.
 *
 * Инвариант §0: на границу сегмента существует ровно один boundary-PendingIntent,
 * а на каждое включённое правило предупреждения — не более одного
 * signal-PendingIntent. Правила, попадающие на один момент, схлопываются в один
 * alarm (см. dedupeSignalsByTime). Все операции идемпотентны: cancel по
 * стабильному requestCode + постановка заново.
 */
class AlarmScheduler(
    private val context: Context,
    private val snapshotRepository: SnapshotRepository,
    private val timeProvider: TimeProvider = SystemTimeProvider,
) {
    private val alarmManager: AlarmManager =
        context.getSystemService(AlarmManager::class.java)

    private val scheduleMutex = Mutex()

    fun canScheduleExactAlarms(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }

    suspend fun plan(now: Instant = timeProvider.now()): AlarmPlan =
        buildPlan(now, snapshotRepository.load())

    private fun buildPlan(now: Instant, snapshot: AppSnapshot): AlarmPlan {
        val engine = snapshot.engine()
        val combined = snapshot.combinedEngine()
        val zone = timeProvider.zone()
        val padding = snapshot.settings.effectiveWindowPaddingMinutes
        val activeWindow = combined.nextActiveWindow(now, zone, padding)
        val boundary = combined.nextNotificationBoundary(now, zone, padding)
        val signalRules = snapshot.settings.signalRules
        val signals = dedupeSignalsByTime(
            signalRules.mapIndexedNotNull { index, rule ->
                engine.nextSignalOccurrence(rule, now, zone)?.let { occurrence ->
                    PlannedSignal(slot = index, rule = rule, occurrence = occurrence)
                }
            },
        )

        val fallback = if (snapshot.settings.useMinuteFallback &&
            activeWindow != null && activeWindow.contains(now)
        ) {
            val currentState = combined.stateAt(now, zone).state
            val nextMinute = nextMinuteBoundary(now)
            if (nextMinute.isBefore(currentState.segmentEnd) && nextMinute.isBefore(activeWindow.end)) {
                nextMinute
            } else {
                null
            }
        } else {
            null
        }

        return AlarmPlan(
            boundaryAt = boundary,
            fallbackAt = fallback,
            signals = signals,
            activeWindow = activeWindow,
            exactAllowed = canScheduleExactAlarms(),
        )
    }

    suspend fun scheduleAll(
        now: Instant = timeProvider.now(),
        immediateIfActive: Boolean = false,
    ): AlarmPlan = scheduleMutex.withLock {
        val plan = buildPlan(now, snapshotRepository.load())
        cancelBoundary()
        cancelFallback()
        for (slot in 0 until AlarmContract.MAX_SIGNAL_RULES) {
            cancelSignal(slot)
        }

        plan.signals.forEach { planned ->
            scheduleSignal(planned.slot, planned.rule, planned.occurrence.time, now)
        }

        val boundaryTrigger = when {
            immediateIfActive && plan.activeWindow?.contains(now) == true -> now.plusSeconds(2)
            else -> plan.boundaryAt
        }
        if (boundaryTrigger != null) {
            scheduleBoundary(boundaryTrigger, now)
        }
        plan.fallbackAt?.let { scheduleFallback(it, now) }
        return plan.copy(boundaryAt = boundaryTrigger ?: plan.boundaryAt)
    }

    fun cancelBoundary() = cancel(AlarmContract.ACTION_BOUNDARY, AlarmContract.BOUNDARY_REQUEST)

    fun cancelSignal(slot: Int) = cancel(
        AlarmContract.ACTION_SIGNAL,
        AlarmContract.SIGNAL_REQUEST_BASE + slot,
    )

    fun cancelFallback() = cancel(
        AlarmContract.ACTION_MINUTE_FALLBACK,
        AlarmContract.FALLBACK_REQUEST,
    )

    private fun scheduleBoundary(trigger: Instant, now: Instant) {
        val safeTrigger = safeTriggerMillis(trigger, now)
        val pending = pendingAlarm(AlarmContract.ACTION_BOUNDARY, AlarmContract.BOUNDARY_REQUEST)
        if (canScheduleExactAlarms()) {
            // Граница — самая важная точка: от неё зависит старт/обновление
            // живого уведомления. setAlarmClock прошивки не имеют права
            // задерживать в Doze, в отличие от setExactAndAllowWhileIdle,
            // который ColorOS/MIUI массово откладывают при выключенном экране.
            scheduleAlarmClockOrExact(
                safeTrigger,
                pending,
                AlarmContract.BOUNDARY_REQUEST,
            )
        } else {
            // Без разрешения точность не гарантируется; деградируем и показываем
            // статус в диагностике, а не падаем.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pending)
        }
    }

    private fun scheduleSignal(
        slot: Int,
        rule: SignalRule,
        trigger: Instant,
        now: Instant,
    ) {
        val safeTrigger = safeTriggerMillis(trigger, now)
        val pending = pendingAlarm(
            action = AlarmContract.ACTION_SIGNAL,
            requestCode = AlarmContract.SIGNAL_REQUEST_BASE + slot,
            extras = {
                putExtra(AlarmContract.EXTRA_SIGNAL_KIND, rule.kind.name)
                putExtra(AlarmContract.EXTRA_SIGNAL_OFFSET, rule.offsetMinutes)
            },
        )
        if (canScheduleExactAlarms()) {
            scheduleAlarmClockOrExact(
                safeTrigger,
                pending,
                AlarmContract.SIGNAL_REQUEST_BASE + slot,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pending)
        }
    }

    private fun scheduleFallback(trigger: Instant, now: Instant) {
        val safeTrigger = safeTriggerMillis(trigger, now)
        val pending = pendingAlarm(
            action = AlarmContract.ACTION_MINUTE_FALLBACK,
            requestCode = AlarmContract.FALLBACK_REQUEST,
        )
        if (canScheduleExactAlarms()) {
            // Fallback существует именно для проблемных прошивок, поэтому и он
            // идёт через AlarmClock — иначе страховочная сетка задержится так же,
            // как основная граница.
            scheduleAlarmClockOrExact(
                safeTrigger,
                pending,
                AlarmContract.FALLBACK_REQUEST,
            )
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pending)
        }
    }

    /**
     * Точная постановка с деградацией: AlarmClock → exact → inexact.
     * AlarmClock не зависит от Doze-отсрочек OEM, но на части прошивок может
     * падать (SecurityException) — тогда пробуем оставшиеся варианты с тем
     * же PendingIntent: количество alarm'ов по §0 не меняется.
     */
    private fun scheduleAlarmClockOrExact(safeTrigger: Long, pending: PendingIntent, showRequestCode: Int) {
        runCatching {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(safeTrigger, showIntent(showRequestCode)),
                pending,
            )
        }.onFailure {
            runCatching {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pending)
            }.onFailure {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pending)
            }
        }
    }

    private fun safeTriggerMillis(trigger: Instant, now: Instant): Long {
        val safe = if (trigger.isAfter(now.plusMillis(500))) trigger else now.plusSeconds(1)
        return safe.toEpochMilli()
    }

    /**
     * PendingIntent напрямую на TimetableService: на Android 12+ агрессивные
     * прошивки могут замораживать broadcast-receiver, тогда как foreground-service
     * PendingIntent в setAlarmClock имеет системный иммунитет уровня будильника.
     * Legacy-broadcast остаётся только для отмены старых pending-интентов.
     */
    private fun cancel(action: String, requestCode: Int) {
        runCatching { alarmManager.cancel(pendingAlarm(action, requestCode)) }
        val legacyIntent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
        }
        val legacyPending = PendingIntent.getBroadcast(
            context,
            requestCode,
            legacyIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (legacyPending != null) {
            runCatching { alarmManager.cancel(legacyPending) }
        }
    }

    private fun pendingAlarm(
        action: String,
        requestCode: Int,
        extras: Intent.() -> Unit = {},
    ): PendingIntent {
        val serviceAction = if (action == AlarmContract.ACTION_SIGNAL) {
            TimetableService.ACTION_SIGNAL
        } else {
            TimetableService.ACTION_REFRESH
        }
        val intent = TimetableService.intent(context, serviceAction).apply {
            extras()
        }
        return PendingIntent.getForegroundService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showIntent(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            50_000 + requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun nextMinuteBoundary(now: Instant): Instant {
        val seconds = now.epochSecond
        val next = (seconds / 60 + 1) * 60
        return Instant.ofEpochSecond(next)
    }

}
