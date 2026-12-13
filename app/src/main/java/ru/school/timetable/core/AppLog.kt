package ru.school.timetable.core

import android.util.Log

/**
 * Единая точка логирования. Приложение не отправляет логи наружу: это только
 * logcat для отладки на устройстве, без аналитики и сетевых вызовов.
 *
 * Android ограничивает tag 23 символами — обрезаем здесь, чтобы не получить
 * исключение из-за длинного имени класса.
 */
object AppLog {

    private const val MAX_TAG_LENGTH = 23

    fun d(tag: String, message: String) = Log.d(safeTag(tag), message)

    fun i(tag: String, message: String) = Log.i(safeTag(tag), message)

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.w(safeTag(tag), message)
        } else {
            Log.w(safeTag(tag), message, throwable)
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable == null) {
            Log.e(safeTag(tag), message)
        } else {
            Log.e(safeTag(tag), message, throwable)
        }
    }

    private fun safeTag(tag: String): String = tag.take(MAX_TAG_LENGTH)
}
