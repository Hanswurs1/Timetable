package ru.school.timetable.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Единственный источник текущего времени и часового пояса.
 *
 * Компоненты не вызывают Instant.now()/LocalDate.now() напрямую, а получают
 * TimeProvider из AppContainer: в проде это системные часы, в тестах —
 * фиксированный момент и пояс. Так поведение на границе суток и в разных
 * поясах воспроизводимо без ожидания реального времени.
 */
interface TimeProvider {
    fun now(): Instant

    fun zone(): ZoneId

    fun today(): LocalDate = localDateAt(now(), zone())
}

/** Локальная дата момента [instant] в часовом поясе [zone]. */
fun localDateAt(instant: Instant, zone: ZoneId): LocalDate =
    instant.atZone(zone).toLocalDate()

/** Системные часы и системный часовой пояс — реализация по умолчанию. */
object SystemTimeProvider : TimeProvider {
    override fun now(): Instant = Instant.now()

    override fun zone(): ZoneId = ZoneId.systemDefault()
}
