package ru.school.timetable.core

/**
 * Жёсткие пределы энергетического контракта §0.
 *
 * Значения собраны в одном Android-free месте, чтобы код и unit-тесты
 * проверяли один и тот же бюджет пробуждений: короткие wake lock'и, ровно один
 * boundary-alarm, не более 16 signal-alarm'ов, ежедневный неточный reminder,
 * а все UI-циклы тикают только в RESUMED.
 */
object EnergyContract {
    /** Потолок любого wake lock'а: мост receiver→сервис и сигнал — не дольше 10 с. */
    const val MAX_WAKE_LOCK_MS = 10_000L

    /** Максимальная длительность звукового сигнала; совпадает с потолком wake lock. */
    const val MAX_SIGNAL_DURATION_SECONDS = 10

    /** Сколько broadcast-receiver ждёт подтверждения входа сервиса в foreground. */
    const val RECEIVER_START_WAIT_MS = 400L

    /** Троттлинг восстановления по экрану/часам: не чаще раза в 60 с. */
    const val UNLOCK_RECOVERY_THROTTLE_MS = 60_000L

    /** Троттлинг подъёма FGS watchdog'ом и системными событиями. */
    const val SERVICE_RAISE_THROTTLE_SECONDS = 60L

    /** Watchdog живого сервиса на главном экране: только пока экран RESUMED. */
    const val UI_WATCHDOG_INTERVAL_MS = 30_000L

    /** Период обновления часов/даты на экране: только пока экран RESUMED. */
    const val UI_CLOCK_TICK_MS = 1_000L

    /** Потолок числа signal-правил и соответствующих signal-PendingIntent'ов. */
    const val MAX_SIGNAL_RULES = 16
}
