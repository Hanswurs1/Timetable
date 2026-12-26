package ru.school.timetable.domain.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.school.timetable.data.ScheduleCodec
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Base64
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class QrScheduleCodecTest {

    private val timetable = Timetable(
        days = mapOf(
            DayOfWeek.MONDAY to DaySchedule(
                dayOfWeek = DayOfWeek.MONDAY,
                isDayOff = false,
                lessons = listOf(
                    Lesson(
                        id = "second-1",
                        number = 1,
                        title = "Алгебра",
                        room = "101",
                        startMinute = 540,
                        endMinute = 585,
                        shift = Shift.SECOND,
                        parity = WeekParity.A,
                    ),
                    Lesson(
                        id = "first-1",
                        number = 1,
                        title = "Другая смена",
                        room = "999",
                        startMinute = 480,
                        endMinute = 525,
                        shift = Shift.FIRST,
                    ),
                    Lesson(
                        id = "second-2",
                        number = 2,
                        title = "Геометрия",
                        room = "102",
                        startMinute = 595,
                        endMinute = 640,
                        shift = Shift.SECOND,
                    ),
                ),
            ),
            DayOfWeek.TUESDAY to DaySchedule(
                dayOfWeek = DayOfWeek.TUESDAY,
                isDayOff = true,
            ),
            DayOfWeek.WEDNESDAY to DaySchedule(
                dayOfWeek = DayOfWeek.WEDNESDAY,
                isDayOff = false,
                lessons = listOf(
                    Lesson(
                        id = "second-3",
                        number = 1,
                        title = "Физика",
                        room = "201",
                        startMinute = 540,
                        endMinute = 585,
                        shift = Shift.SECOND,
                    ),
                ),
            ),
        ),
        holidays = listOf(
            HolidayRange(
                id = "holiday-1",
                title = "Осенние каникулы",
                start = LocalDate.of(2026, 11, 1),
                end = LocalDate.of(2026, 11, 8),
            ),
        ),
        activeShift = Shift.SECOND,
        bellTimes = listOf(
            BellTime(number = 1, startMinute = 540, endMinute = 585, shift = Shift.SECOND),
            BellTime(
                number = 1,
                startMinute = 545,
                endMinute = 590,
                shift = Shift.SECOND,
                dayOfWeek = 1,
            ),
            BellTime(number = 2, startMinute = 595, endMinute = 640, shift = Shift.SECOND),
            BellTime(number = 1, startMinute = 480, endMinute = 525, shift = Shift.FIRST),
        ),
        profileId = "main",
    )

    @Test
    fun `encode uses TT1 prefix and URL-safe base64`() {
        val encoded = QrScheduleCodec.encode(timetable)
        assertTrue(encoded.startsWith(QrScheduleCodec.PREFIX))
        val body = encoded.removePrefix(QrScheduleCodec.PREFIX)
        assertTrue(body.isNotBlank())
        assertTrue(body.matches(Regex("[A-Za-z0-9_-]+")))
    }

    @Test
    fun `round trip keeps active shift lessons bells and weekends only`() {
        val payload = QrScheduleCodec.decode(QrScheduleCodec.encode(timetable))

        assertEquals(7, payload.weekdays.size)
        assertEquals((1..7).toSet(), payload.weekdays.map { it.dayOfWeek }.toSet())
        val dayOff = payload.weekdays.associate { it.dayOfWeek to it.isDayOff }
        assertEquals(false, dayOff[1])
        assertEquals(true, dayOff[2])
        assertEquals(false, dayOff[3])
        assertEquals(true, dayOff[4])
        assertEquals(true, dayOff[5])
        assertEquals(true, dayOff[6])
        assertEquals(true, dayOff[7])

        assertEquals(3, payload.lessons.size)
        assertTrue(payload.lessons.all { it.lesson.shift == "SECOND" })
        assertTrue(payload.lessons.none { it.lesson.title == "Другая смена" })

        val monday = payload.lessons.filter { it.dayOfWeek == 1 }.sortedBy { it.lesson.number }
        assertEquals(listOf(1, 2), monday.map { it.lesson.number })
        assertEquals("Алгебра", monday[0].lesson.title)
        assertEquals("101", monday[0].lesson.room)
        assertEquals(540, monday[0].lesson.startMinute)
        assertEquals(585, monday[0].lesson.endMinute)
        assertEquals("A", monday[0].lesson.parity)
        assertEquals("EVERY", monday[1].lesson.parity)
        assertEquals("Геометрия", monday[1].lesson.title)

        val wednesday = payload.lessons.single { it.dayOfWeek == 3 }
        assertEquals("Физика", wednesday.lesson.title)
        assertEquals("201", wednesday.lesson.room)

        assertEquals(3, payload.bellTimes.size)
        assertTrue(payload.bellTimes.all { it.shift == "SECOND" })
        assertNotNull(payload.bellTimes.firstOrNull { it.dayOfWeek == 1 && it.startMinute == 545 })
        assertTrue(payload.bellTimes.none { it.shift == "FIRST" })
    }

    @Test
    fun `large schedule uses compact ids and fits into a QR code`() {
        val subjects = listOf(
            "Алгебра",
            "Геометрия",
            "Физика",
            "Химия",
            "Биология",
            "Русский язык",
            "Литература",
            "История",
            "Обществознание",
            "Английский язык",
            "Информатика",
            "География",
        )
        val days = DayOfWeek.values().take(5).associateWith { day ->
            DaySchedule(
                dayOfWeek = day,
                lessons = (1..7).map { number ->
                    Lesson(
                        id = UUID.randomUUID().toString(),
                        number = number,
                        title = subjects[(day.value * 3 + number) % subjects.size],
                        room = (100 + day.value * 10 + number).toString(),
                        startMinute = 480 + (number - 1) * 55,
                        endMinute = 525 + (number - 1) * 55,
                    )
                },
            )
        }
        val large = Timetable(
            days = days,
            activeShift = Shift.FIRST,
            bellTimes = (1..7).map { number ->
                BellTime(
                    number = number,
                    startMinute = 480 + (number - 1) * 55,
                    endMinute = 525 + (number - 1) * 55,
                    shift = Shift.FIRST,
                )
            },
        )

        val encoded = QrScheduleCodec.encode(large)
        // Ёмкость QR версии 40 при коррекции M в байтовом режиме — 2331 байт.
        assertTrue(
            "QR payload is ${encoded.length} chars, must fit 2331",
            encoded.length <= 2331,
        )
        val decoded = QrScheduleCodec.decode(encoded)
        assertEquals(35, decoded.lessons.size)
        assertEquals(7, decoded.bellTimes.size)
        assertTrue(decoded.lessons.all { it.lesson.id.startsWith("q") })
    }

    @Test
    fun `garbage prefix base64 and compression are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode("TT2:AAAA")
        }
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode("not-a-qr-payload")
        }
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode("TT1:")
        }
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode("TT1:%%%not-base64%%%")
        }
        val notDeflated = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("plain text, not deflated".toByteArray(Charsets.UTF_8))
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode(QrScheduleCodec.PREFIX + notDeflated)
        }
    }

    @Test
    fun `truncated payload and invalid content are rejected`() {
        val encoded = QrScheduleCodec.encode(timetable)
        val compressed = Base64.getUrlDecoder()
            .decode(encoded.removePrefix(QrScheduleCodec.PREFIX))
        val truncated = compressed.copyOf(compressed.size - 3)
        val truncatedPayload = QrScheduleCodec.PREFIX + Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(truncated)
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode(truncatedPayload)
        }

        val invalidJson = """{"weekdays":[{"dayOfWeek":99,"isDayOff":false}]}"""
        val invalidPayload = QrScheduleCodec.PREFIX + Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(deflate(invalidJson.toByteArray(Charsets.UTF_8)))
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode(invalidPayload)
        }

        // Валидный JSON шаблона, но с недопустимым временем звонка.
        val invalidBell = """
            {
              "weekdays": [{"dayOfWeek": 1, "isDayOff": false}],
              "lessons": [],
              "bellTimes": [{"number": 1, "startMinute": 600, "endMinute": 500}]
            }
        """.trimIndent()
        val invalidBellPayload = QrScheduleCodec.PREFIX + Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(deflate(invalidBell.toByteArray(Charsets.UTF_8)))
        assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode(invalidBellPayload)
        }
    }

    @Test
    fun `decompression is limited to 64 KiB`() {
        val hugeJson = buildString {
            append("""{"weekdays":[{"dayOfWeek":1,"isDayOff":false,"profileId":"""")
            append("\"")
            append("x".repeat(QrScheduleCodec.MAX_DECOMPRESSED_BYTES + 1024))
            append("\"}]}")
        }
        val compressed = deflate(hugeJson.toByteArray(Charsets.UTF_8))
        assertTrue(compressed.size < QrScheduleCodec.MAX_DECOMPRESSED_BYTES)
        val payload = QrScheduleCodec.PREFIX + Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(compressed)
        val error = assertThrows(IllegalArgumentException::class.java) {
            QrScheduleCodec.decode(payload)
        }
        assertTrue(error.message.orEmpty().contains("too large"))
    }

    @Test
    fun `encoded payload stays compatible with week template json validation`() {
        val encoded = QrScheduleCodec.encode(timetable)
        val payload = QrScheduleCodec.decode(encoded)
        // Повторное применение к активному профилю ожидает валидный шаблон.
        assertEquals(
            payload.lessons.size,
            ScheduleCodec.decodeWeekTemplate(ScheduleCodec.encodeWeekTemplate(payload))
                .lessons.size,
        )
    }

    private fun deflate(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            DeflaterOutputStream(output, deflater).use { stream -> stream.write(bytes) }
        } finally {
            deflater.end()
        }
        return output.toByteArray()
    }
}
