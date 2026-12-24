package ru.school.timetable.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppLogTest {

    @Before
    fun setUp() {
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.clear()
    }

    @Test
    fun `buffer keeps at least 200 entries and drops the oldest on overflow`() {
        assertTrue(AppLog.MAX_ENTRIES >= 200)

        for (index in 0 until AppLog.MAX_ENTRIES + 5) {
            AppLog.i("OverflowTag", "message-$index")
        }

        val entries = AppLog.entries()
        assertEquals(AppLog.MAX_ENTRIES, entries.size)
        assertEquals("message-5", entries.first().message)
        assertEquals("message-${AppLog.MAX_ENTRIES + 4}", entries.last().message)
        assertEquals(LogLevel.INFO, entries.first().level)
        assertEquals("OverflowTag", entries.last().tag)
        assertTrue(entries.first().timeMillis > 0L)
    }

    @Test
    fun `entries preserve call order and levels`() {
        AppLog.d("DebugTag", "first")
        AppLog.i("InfoTag", "second")
        AppLog.w("WarnTag", "third")
        AppLog.e("ErrorTag", "fourth")

        val entries = AppLog.entries()

        assertEquals(4, entries.size)
        assertEquals(
            listOf("first", "second", "third", "fourth"),
            entries.map { it.message },
        )
        assertEquals(
            listOf(LogLevel.DEBUG, LogLevel.INFO, LogLevel.WARN, LogLevel.ERROR),
            entries.map { it.level },
        )
        assertEquals(
            listOf("DebugTag", "InfoTag", "WarnTag", "ErrorTag"),
            entries.map { it.tag },
        )
        assertTrue(entries.zipWithNext().all { (a, b) -> a.timeMillis <= b.timeMillis })
    }

    @Test
    fun `export contains only level tag message and time without throwable text`() {
        AppLog.w("SafeTag", "Service stop: outside window", IllegalStateException("private-data"))
        AppLog.e("OtherTag", "Service stop: exception", IllegalStateException("lesson-title"))

        val exported = AppLog.exportText()

        assertTrue(exported.contains("WARN SafeTag: Service stop: outside window"))
        assertTrue(exported.contains("ERROR OtherTag: Service stop: exception"))
        assertFalse(exported.contains("private-data"))
        assertFalse(exported.contains("lesson-title"))
        assertEquals(2, exported.lines().size)
    }

    @Test
    fun `long tags are truncated for logcat and buffer alike`() {
        AppLog.i("VeryLongTagNameExceeding23", "message")

        assertEquals("VeryLongTagNameExceedin", AppLog.entries().single().tag)
    }
}
