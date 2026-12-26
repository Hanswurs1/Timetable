package ru.school.timetable.domain.qr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Генератор растрового QR-кода для показа на экране.
 *
 * Использует только ZXing core (без сетевых зависимостей): чёрные модули на
 * белом фоне, коррекция ошибок M и белая рамка в 2 модуля. Возвращаемый
 * Bitmap имеет точный размер [sizePx], если он достаточен для матрицы кода.
 */
object QrBitmapGenerator {

    fun generate(content: String, sizePx: Int): Bitmap {
        require(content.isNotEmpty()) { "QR content must not be empty" }
        require(sizePx > 0) { "QR size must be positive" }

        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 2,
        )
        val matrix = QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx,
            hints,
        )
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height) { Color.WHITE }
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (matrix.get(x, y)) {
                    pixels[rowOffset + x] = Color.BLACK
                }
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
