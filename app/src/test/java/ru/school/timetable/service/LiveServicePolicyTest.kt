package ru.school.timetable.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.domain.model.ActiveWindow
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class LiveServicePolicyTest {

    private val date = LocalDate.of(2026, 12, 24)
    private val windowStart = Instant.parse("2026-12-24T08:00:00Z")
    private val windowEnd = Instant.parse("2026-12-24T14:00:00Z")
    private val window = ActiveWindow(date = date, start = windowStart, end = windowEnd)
    private val throttle = Duration.ofSeconds(60)

    @Test
    fun `no active window stops the service`() {
        val action = decideLiveServiceAction(
            now = Instant.parse("2026-12-24T20:00:00Z"),
            window = null,
            lastRaiseAt = Instant.parse("2026-12-24T19:59:50Z"),
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.STOP, action)
    }

    @Test
    fun `before and after active window stop the service`() {
        val before = decideLiveServiceAction(
            now = windowStart.minusSeconds(1),
            window = window,
            lastRaiseAt = null,
            throttle = throttle,
        )
        val atEnd = decideLiveServiceAction(
            now = windowEnd,
            window = window,
            lastRaiseAt = null,
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.STOP, before)
        assertEquals(LiveServiceAction.STOP, atEnd)
    }

    @Test
    fun `inside window without previous raise raises the service`() {
        val action = decideLiveServiceAction(
            now = Instant.parse("2026-12-24T08:30:00Z"),
            window = window,
            lastRaiseAt = null,
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `raise inside window at the inclusive start boundary`() {
        val action = decideLiveServiceAction(
            now = windowStart,
            window = window,
            lastRaiseAt = null,
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `recent raise inside window waits until throttle passes`() {
        val now = Instant.parse("2026-12-24T08:30:00Z")

        val action = decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = now.minusSeconds(30),
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.WAIT, action)
    }

    @Test
    fun `raise is allowed exactly at throttle boundary`() {
        val now = Instant.parse("2026-12-24T08:30:00Z")

        val action = decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = now.minus(throttle),
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `raise is allowed after throttle elapsed`() {
        val now = Instant.parse("2026-12-24T08:30:00Z")

        val action = decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = now.minusSeconds(61),
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `clock moved backwards does not block recovery forever`() {
        val now = Instant.parse("2026-12-24T08:30:00Z")

        val action = decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = now.plusSeconds(10),
            throttle = throttle,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `zero throttle never delays raise`() {
        val now = Instant.parse("2026-12-24T08:30:00Z")

        val action = decideLiveServiceAction(
            now = now,
            window = window,
            lastRaiseAt = now,
            throttle = Duration.ZERO,
        )

        assertEquals(LiveServiceAction.RAISE, action)
    }

    @Test
    fun `unlock recovery throttle uses non-negative elapsed window`() {
        assertTrue(isThrottled(nowMs = 5_000, lastMs = 0, throttleMs = 60_000))
        assertTrue(isThrottled(nowMs = 64_999, lastMs = 5_000, throttleMs = 60_000))
        assertFalse(isThrottled(nowMs = 65_000, lastMs = 5_000, throttleMs = 60_000))
        assertFalse(isThrottled(nowMs = 65_000, lastMs = 5_000, throttleMs = 59_000))
        assertFalse(isThrottled(nowMs = 4_999, lastMs = 5_000, throttleMs = 60_000))
    }
}
