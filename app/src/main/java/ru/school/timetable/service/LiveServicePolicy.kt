package ru.school.timetable.service

import ru.school.timetable.domain.model.ActiveWindow
import java.time.Duration
import java.time.Instant

/** Решение о судьбе живого FGS, вычисленное без зависимостей от Android. */
internal enum class LiveServiceAction { RAISE, STOP, WAIT }

/**
 * Чистая политика живого сервиса: «поднять / остановить / подождать».
 *
 * - вне активного окна FGS не имеет права жить → STOP;
 * - попытка поднять сервис была меньше [throttle] назад → WAIT (защита от
 *   шторма startForegroundService, если OEM блокирует старт или watchdog
 *   дёргается чаще, чем нужно);
 * - иначе → RAISE.
 */
internal fun decideLiveServiceAction(
    now: Instant,
    window: ActiveWindow?,
    lastRaiseAt: Instant?,
    throttle: Duration,
): LiveServiceAction {
    if (window?.contains(now) != true) return LiveServiceAction.STOP
    if (lastRaiseAt != null) {
        val elapsed = Duration.between(lastRaiseAt, now)
        if (!elapsed.isNegative && elapsed < throttle) return LiveServiceAction.WAIT
    }
    return LiveServiceAction.RAISE
}

/**
 * Троттлинг восстановления по монотонным часам: true, пока с прошлой попытки
 * прошло меньше [throttleMs]. Отрицательная разница (сбой/сброс часов) не
 * считается троттлингом.
 */
internal fun isThrottled(nowMs: Long, lastMs: Long, throttleMs: Long): Boolean {
    val elapsed = nowMs - lastMs
    return elapsed >= 0L && elapsed < throttleMs
}
