package ru.school.timetable.core

import android.util.Log
import java.time.Instant

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogEntry(
    val timeMillis: Long,
    val level: LogLevel,
    val tag: String,
    val message: String,
)

/**
 * Единая точка логирования. Приложение не отправляет логи наружу: запись
 * дублируется в logcat и в кольцевой буфер в памяти (последние [MAX_ENTRIES]
 * событий), который можно посмотреть и экспортировать из диагностики.
 *
 * В буфер попадают только уровень, тег, время и текст сообщения — без
 * stack trace, данных расписания и пользовательских строк. Android ограничивает
 * tag 23 символами — обрезаем здесь, чтобы не получить исключение из-за
 * длинного имени класса.
 */
object AppLog {

    const val MAX_ENTRIES = 200

    private const val MAX_TAG_LENGTH = 23

    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)

    fun d(tag: String, message: String) {
        val safeTag = safeTag(tag)
        Log.d(safeTag, message)
        record(LogLevel.DEBUG, safeTag, message)
    }

    fun i(tag: String, message: String) {
        val safeTag = safeTag(tag)
        Log.i(safeTag, message)
        record(LogLevel.INFO, safeTag, message)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        val safeTag = safeTag(tag)
        if (throwable == null) {
            Log.w(safeTag, message)
        } else {
            Log.w(safeTag, message, throwable)
        }
        record(LogLevel.WARN, safeTag, message)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        val safeTag = safeTag(tag)
        if (throwable == null) {
            Log.e(safeTag, message)
        } else {
            Log.e(safeTag, message, throwable)
        }
        record(LogLevel.ERROR, safeTag, message)
    }

    /** Снимок буфера в хронологическом порядке (от старых к новым). */
    fun entries(): List<LogEntry> = synchronized(lock) { buffer.toList() }

    /** Текст для экспорта/шаринга: по строке на событие, без лишних данных. */
    fun exportText(): String = entries().joinToString("\n") { entry ->
        "${Instant.ofEpochMilli(entry.timeMillis)} ${entry.level.name} ${entry.tag}: ${entry.message}"
    }

    internal fun clear() = synchronized(lock) { buffer.clear() }

    private fun record(level: LogLevel, tag: String, message: String) {
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(
                LogEntry(
                    timeMillis = System.currentTimeMillis(),
                    level = level,
                    tag = tag,
                    message = message,
                ),
            )
        }
    }

    private fun safeTag(tag: String): String = tag.take(MAX_TAG_LENGTH)
}
