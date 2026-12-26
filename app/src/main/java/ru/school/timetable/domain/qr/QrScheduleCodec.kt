package ru.school.timetable.domain.qr

import kotlinx.serialization.json.Json
import ru.school.timetable.data.BackupLessonDto
import ru.school.timetable.data.BackupWeekdayDto
import ru.school.timetable.data.BellTimeDto
import ru.school.timetable.data.LessonDto
import ru.school.timetable.data.ScheduleCodec
import ru.school.timetable.data.WeekTemplatePayload
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Timetable
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Офлайн-кодек расписания для QR-кодов.
 *
 * Внутри — компактный JSON [WeekTemplatePayload] (значения по умолчанию не
 * пишутся), сжатый Deflater и закодированный URL-safe Base64 без padding.
 * Префикс [PREFIX] отличает код Timetable от любых других QR-кодов.
 *
 * В QR попадает только активная смена: уроки по дням недели, звонки и
 * выходные. Каникулы, разовые замены, домашние задания и настройки не
 * передаются. Для больших расписаний внутренние id уроков заменяются
 * короткими номерами, чтобы код оставался компактным и читаемым.
 */
object QrScheduleCodec {

    const val PREFIX = "TT1:"

    /** Верхний предел распакованного JSON: защита от zip-бомб. */
    const val MAX_DECOMPRESSED_BYTES = 64 * 1024

    /**
     * Если исходные id уроков не раздувают QR, они сохраняются. Иначе id
     * заменяются последовательными короткими метками q1, q2, ...
     */
    private const val PREFERRED_MAX_PAYLOAD_CHARS = 1_500

    private val compactJson = Json {
        encodeDefaults = false
        explicitNulls = false
        prettyPrint = false
    }

    /**
     * Сериализует активную смену [timetable] в строку для QR-кода.
     */
    fun encode(timetable: Timetable): String {
        val preferred = encodePayload(timetable.toWeekTemplatePayload(compactIds = false))
        if (preferred.length <= PREFERRED_MAX_PAYLOAD_CHARS) return preferred
        val compact = encodePayload(timetable.toWeekTemplatePayload(compactIds = true))
        return if (compact.length < preferred.length) compact else preferred
    }

    /**
     * Проверяет префикс, распаковывает данные с лимитом
     * [MAX_DECOMPRESSED_BYTES] и валидирует их через
     * [ScheduleCodec.decodeWeekTemplate].
     */
    fun decode(payload: String): WeekTemplatePayload {
        require(payload.startsWith(PREFIX)) { "Unsupported QR payload prefix" }
        val encoded = payload.substring(PREFIX.length)
        require(encoded.isNotBlank()) { "QR payload is empty" }
        val compressed = try {
            Base64.getUrlDecoder().decode(encoded)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid QR payload encoding", error)
        }
        val raw = decompress(compressed).toString(Charsets.UTF_8)
        return ScheduleCodec.decodeWeekTemplate(raw)
    }

    private fun encodePayload(payload: WeekTemplatePayload): String {
        val json = compactJson
            .encodeToString(WeekTemplatePayload.serializer(), payload)
            .toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val compressed = ByteArrayOutputStream()
        try {
            DeflaterOutputStream(compressed, deflater).use { output ->
                output.write(json)
            }
        } finally {
            deflater.end()
        }
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(compressed.toByteArray())
        return PREFIX + encoded
    }

    private fun decompress(compressed: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(4 * 1024)
            var total = 0
            InflaterInputStream(ByteArrayInputStream(compressed), inflater).use { input ->
                var read = input.read(buffer)
                while (read >= 0) {
                    total += read
                    require(total <= MAX_DECOMPRESSED_BYTES) { "QR payload is too large" }
                    result.write(buffer, 0, read)
                    read = input.read(buffer)
                }
            }
            require(inflater.finished()) { "Truncated QR payload" }
            return result.toByteArray()
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid QR payload compression", error)
        } finally {
            inflater.end()
        }
    }

    private fun Timetable.toWeekTemplatePayload(compactIds: Boolean): WeekTemplatePayload {
        val shift = this.activeShift
        val weekdays = DayOfWeek.values().map { day ->
            val schedule = days[day] ?: DaySchedule(dayOfWeek = day, isDayOff = true)
            BackupWeekdayDto(
                dayOfWeek = day.value,
                isDayOff = schedule.isDayOff,
            )
        }
        var compactId = 0
        val lessons = DayOfWeek.values().flatMap { day ->
            val schedule = days[day] ?: return@flatMap emptyList()
            schedule.lessons
                .asSequence()
                .filter { it.shift == shift }
                .sortedWith(
                    compareBy<Lesson>(
                        { it.number },
                        { it.startMinute },
                        { it.title },
                        { it.room },
                        { it.id },
                    ),
                )
                .map { lesson ->
                    compactId += 1
                    val id = if (compactIds) "q$compactId" else lesson.id
                    BackupLessonDto(
                        dayOfWeek = day.value,
                        lesson = LessonDto(
                            id = id,
                            number = lesson.number,
                            title = lesson.title,
                            room = lesson.room,
                            startMinute = lesson.startMinute,
                            endMinute = lesson.endMinute,
                            shift = lesson.shift.name,
                            parity = lesson.parity.name,
                        ),
                    )
                }
                .toList()
        }
        val bells = bellTimes
            .asSequence()
            .filter { it.shift == shift }
            .sortedWith(
                compareBy(
                    { it.number },
                    { it.dayOfWeek },
                    { it.startMinute },
                    { it.endMinute },
                ),
            )
            .map { bell ->
                BellTimeDto(
                    shift = bell.shift.name,
                    number = bell.number,
                    startMinute = bell.startMinute,
                    endMinute = bell.endMinute,
                    dayOfWeek = bell.dayOfWeek,
                )
            }
            .toList()
        return WeekTemplatePayload(
            weekdays = weekdays,
            lessons = lessons,
            bellTimes = bells,
        )
    }
}
