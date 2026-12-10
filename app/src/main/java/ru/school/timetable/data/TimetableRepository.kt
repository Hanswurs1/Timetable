package ru.school.timetable.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.school.timetable.data.local.BellTimeEntity
import ru.school.timetable.data.local.DateOverrideEntity
import ru.school.timetable.data.local.HolidayEntity
import ru.school.timetable.data.local.LessonEntity
import ru.school.timetable.data.local.ScheduleMetaEntity
import ru.school.timetable.data.local.TemplateEntity
import ru.school.timetable.data.local.TimetableDao
import ru.school.timetable.data.local.TimetableDatabase
import ru.school.timetable.data.local.WeekdayEntity
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

data class DayTemplate(
    val id: String,
    val name: String,
    val isDayOff: Boolean,
    val lessons: List<Lesson>,
    val createdAtEpochMillis: Long,
)

class TimetableRepository(
    private val db: TimetableDatabase,
    private val dao: TimetableDao,
    private val ioDispatcher: CoroutineDispatcher,
) {

    val timetable: Flow<Timetable> = combine(
        dao.observeWeekdays(),
        dao.observeLessons(),
        dao.observeHolidays(),
        dao.observeOverrides(),
        combine(dao.observeMeta(), dao.observeBellTimes()) { meta, bells -> meta to bells },
    ) { weekdays, lessons, holidays, overrides, metaAndBells ->
        buildTimetable(
            weekdays = weekdays,
            lessons = lessons,
            holidays = holidays,
            overrides = overrides,
            meta = metaAndBells.first,
            bells = metaAndBells.second,
        )
    }.distinctUntilChanged()

    val templates: Flow<List<DayTemplate>> = combine(
        dao.observeTemplates(),
        dao.observeBellTimes(),
    ) { entities, bells ->
        val bellMap = bellMap(bells)
        entities.map { toTemplate(it, bellMap) }
    }.distinctUntilChanged()

    suspend fun ensureInitialized() = withContext(ioDispatcher) {
        val meta = dao.getMeta()
        if (meta == null) {
            dao.upsertMeta(defaultMeta())
        }
        if (dao.getWeekdays().isEmpty()) {
            val defaults = defaultWeekdays()
            dao.upsertWeekdays(defaults)
            if (dao.getLessons().isEmpty()) {
                dao.upsertLessons(buildDefaultLessons())
            }
        }
        if (dao.getBellTimes().isEmpty()) {
            dao.upsertBellTimes(defaultBellTimes(Shift.FIRST))
        }
    }

    suspend fun snapshot(): Timetable = withContext(ioDispatcher) {
        buildTimetable(
            weekdays = dao.getWeekdays(),
            lessons = dao.getLessons(),
            holidays = dao.getHolidays(),
            overrides = dao.getOverrides(),
            meta = dao.getMeta(),
            bells = dao.getBellTimes(),
        )
    }

    suspend fun saveLesson(dayOfWeek: DayOfWeek, lesson: Lesson) = withContext(ioDispatcher) {
        db.withTransaction {
            dao.upsertWeekday(WeekdayEntity(dayOfWeek.value, isDayOff = false))
            if (dao.getBellTimes().none { it.shift == lesson.shift.name && it.number == lesson.number }) {
                dao.upsertBellTime(defaultBellEntity(lesson.shift, lesson.number))
            }
            dao.upsertLesson(lesson.toEntity(dayOfWeek))
        }
    }

    suspend fun deleteLesson(lessonId: String) = withContext(ioDispatcher) {
        dao.deleteLesson(lessonId)
    }

    suspend fun restoreLesson(dayOfWeek: DayOfWeek, lesson: Lesson) = withContext(ioDispatcher) {
        dao.upsertLesson(lesson.toEntity(dayOfWeek))
    }

    suspend fun setDayOff(dayOfWeek: DayOfWeek, isDayOff: Boolean) = withContext(ioDispatcher) {
        dao.upsertWeekday(WeekdayEntity(dayOfWeek.value, isDayOff))
    }

    suspend fun copyDay(source: DayOfWeek, targets: Set<DayOfWeek>): Boolean = withContext(ioDispatcher) {
        if (targets.isEmpty() || targets == setOf(source)) return@withContext false
        val sourceWeekday = dao.getWeekdays().firstOrNull { it.dayOfWeek == source.value }
            ?: WeekdayEntity(source.value, isDayOff = false)
        val sourceLessons = dao.getLessonsForDay(source.value)
        db.withTransaction {
            targets.forEach { target ->
                dao.deleteLessonsForDay(target.value)
                dao.upsertWeekday(
                    WeekdayEntity(target.value, sourceWeekday.isDayOff),
                )
                if (sourceLessons.isNotEmpty()) {
                    dao.upsertLessons(
                        sourceLessons.map { entity ->
                            entity.copy(id = UUID.randomUUID().toString(), dayOfWeek = target.value)
                        },
                    )
                }
            }
        }
        true
    }

    suspend fun saveBellTime(bell: BellTime) = withContext(ioDispatcher) {
        require(bell.isValid) { "Invalid bell time" }
        dao.upsertBellTime(bell.toEntity())
    }

    /** Нельзя удалить звонок, пока на него ссылается хотя бы один урок. */
    suspend fun deleteBellTime(shift: Shift, number: Int): Boolean = withContext(ioDispatcher) {
        val usedInWeekly = dao.countLessonsUsingBell(shift.name, number) > 0
        val usedInOverrides = dao.getOverrides().any { entity ->
            ScheduleCodec.decodeLessons(entity.customLessonsJson).any {
                it.shift == shift.name && it.number == number
            }
        }
        val usedInTemplates = dao.getTemplates().any { entity ->
            ScheduleCodec.decodeLessons(entity.lessonsJson).any {
                it.shift == shift.name && it.number == number
            }
        }
        if (usedInWeekly || usedInOverrides || usedInTemplates) return@withContext false
        dao.deleteBellTime(shift.name, number)
        true
    }

    suspend fun setActiveShift(shift: Shift) = withContext(ioDispatcher) {
        val current = dao.getMeta() ?: defaultMeta()
        dao.upsertMeta(current.copy(activeShift = shift.name))
        if (dao.getBellTimes().none { it.shift == shift.name }) {
            dao.upsertBellTimes(defaultBellTimes(shift))
        }
    }

    suspend fun setAlternatingWeeks(enabled: Boolean, weekAAnchor: LocalDate) = withContext(ioDispatcher) {
        val current = dao.getMeta() ?: defaultMeta()
        dao.upsertMeta(
            current.copy(
                alternatingWeeksEnabled = enabled,
                weekAAnchorEpochDay = weekAAnchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay(),
            ),
        )
    }

    suspend fun setHoliday(range: HolidayRange) = withContext(ioDispatcher) {
        require(!range.end.isBefore(range.start)) { "Holiday end is before start" }
        dao.upsertHoliday(
            HolidayEntity(
                id = range.id,
                title = range.title,
                startEpochDay = range.start.toEpochDay(),
                endEpochDay = range.end.toEpochDay(),
            ),
        )
    }

    suspend fun removeHoliday(id: String) = withContext(ioDispatcher) {
        dao.deleteHoliday(id)
    }

    suspend fun markDate(date: LocalDate, override: DateOverride) = withContext(ioDispatcher) {
        dao.upsertOverride(override.toEntity())
    }

    /**
     * Расписание на одну дату. Неделя не меняется: override живёт только в
     * таблице исключений. Если дата перенесена, старая запись удаляется в той же
     * транзакции, чтобы не осталось двух версий.
     */
    suspend fun saveCustomDay(
        date: LocalDate,
        note: String,
        lessons: List<Lesson>,
        previousDate: LocalDate? = null,
    ) = withContext(ioDispatcher) {
        require(lessons.isNotEmpty()) { "Custom day needs at least one lesson" }
        require(lessons.all { it.isValid }) { "Invalid custom lesson" }
        db.withTransaction {
            if (previousDate != null && previousDate != date) {
                dao.deleteOverride(previousDate.toEpochDay())
            }
            dao.upsertOverride(
                DateOverride(
                    date = date,
                    kind = DateOverrideKind.CUSTOM_DAY,
                    note = note,
                    lessons = lessons,
                ).toEntity(),
            )
        }
    }

    suspend fun removeDateOverride(date: LocalDate) = withContext(ioDispatcher) {
        dao.deleteOverride(date.toEpochDay())
    }

    suspend fun markDateOff(date: LocalDate, note: String = "") = withContext(ioDispatcher) {
        dao.upsertOverride(
            DateOverrideEntity(
                dateEpochDay = date.toEpochDay(),
                kind = DateOverrideKind.DAY_OFF.name,
                note = note,
                canceledLessonIds = "",
                customLessonsJson = "",
            ),
        )
    }

    suspend fun cancelLessonOnDate(date: LocalDate, lessonId: String) = withContext(ioDispatcher) {
        val existing = dao.getOverrides().firstOrNull { it.dateEpochDay == date.toEpochDay() }
        if (existing?.kind == DateOverrideKind.DAY_OFF.name) return@withContext
        if (existing?.kind == DateOverrideKind.CUSTOM_DAY.name) {
            dao.upsertOverride(existing.copy(canceledLessonIds = existing.canceledLessonIds.appendCsv(lessonId)))
        } else {
            val canceled = existing?.canceledLessonIds.orEmpty().appendCsv(lessonId)
            dao.upsertOverride(
                existing?.copy(kind = DateOverrideKind.CANCEL_LESSONS.name, canceledLessonIds = canceled)
                    ?: DateOverrideEntity(
                        dateEpochDay = date.toEpochDay(),
                        kind = DateOverrideKind.CANCEL_LESSONS.name,
                        note = "",
                        canceledLessonIds = canceled,
                        customLessonsJson = "",
                    ),
            )
        }
    }

    suspend fun saveTemplate(name: String, dayOfWeek: DayOfWeek) = withContext(ioDispatcher) {
        val weekday = dao.getWeekdays().firstOrNull { it.dayOfWeek == dayOfWeek.value }
        val bells = bellMap(dao.getBellTimes())
        val lessons = dao.getLessonsForDay(dayOfWeek.value).map { it.toDto(bells) }
        dao.upsertTemplate(
            TemplateEntity(
                id = UUID.randomUUID().toString(),
                name = name.trim().ifBlank { "Шаблон" },
                isDayOff = weekday?.isDayOff ?: false,
                lessonsJson = ScheduleCodec.encodeLessons(lessons),
                createdAtEpochMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun applyTemplate(templateId: String, target: DayOfWeek) = withContext(ioDispatcher) {
        val template = dao.getTemplates().firstOrNull { it.id == templateId } ?: return@withContext
        val dtoLessons = ScheduleCodec.decodeLessons(template.lessonsJson)
        db.withTransaction {
            dao.deleteLessonsForDay(target.value)
            dao.upsertWeekday(WeekdayEntity(target.value, template.isDayOff))
            dao.upsertLessons(
                dtoLessons.map { dto ->
                    dto.toEntity(target).copy(id = UUID.randomUUID().toString())
                },
            )
        }
    }

    suspend fun removeTemplate(id: String) = withContext(ioDispatcher) {
        dao.deleteTemplate(id)
    }

    suspend fun resetOnboardingSchedule(
        firstLessonMinute: Int,
        lessonDurationMinutes: Int,
        breakDurationMinutes: Int,
    ) = withContext(ioDispatcher) {
        val start = firstLessonMinute.coerceIn(0, 22 * 60)
        val duration = lessonDurationMinutes.coerceIn(10, 240)
        val breakMinutes = breakDurationMinutes.coerceIn(0, 120)
        val bells = buildList {
            var minute = start
            repeat(7) { index ->
                add(
                    BellTime(
                        number = index + 1,
                        startMinute = minute,
                        endMinute = (minute + duration).coerceAtMost(1440),
                    ),
                )
                minute += duration + breakMinutes
            }
        }.filter { it.isValid }

        db.withTransaction {
            dao.clearWeekdays()
            dao.clearLessons()
            dao.clearBellTimes()
            dao.upsertWeekdays(defaultWeekdays())
            dao.upsertBellTimes(bells.map { it.toEntity() })
            defaultWeekdays().filterNot { it.isDayOff }.forEach { day ->
                dao.upsertLessons(
                    bells.map { bell ->
                        Lesson(
                            id = UUID.randomUUID().toString(),
                            number = bell.number,
                            startMinute = bell.startMinute,
                            endMinute = bell.endMinute,
                            shift = bell.shift,
                        ).toEntity(DayOfWeek.of(day.dayOfWeek))
                    },
                )
            }
            dao.upsertMeta(defaultMeta())
        }
    }

    suspend fun exportBackup(): String = withContext(ioDispatcher) {
        val bellEntities = dao.getBellTimes()
        val bells = bellMap(bellEntities)
        val weekdays = dao.getWeekdays().map { BackupWeekdayDto(it.dayOfWeek, it.isDayOff) }
        val lessons = dao.getLessons().map { BackupLessonDto(it.dayOfWeek, it.toDto(bells)) }
        val holidays = dao.getHolidays().map {
            BackupHolidayDto(it.id, it.title, it.startEpochDay, it.endEpochDay)
        }
        val overrides = dao.getOverrides().map {
            BackupOverrideDto(
                dateEpochDay = it.dateEpochDay,
                kind = it.kind,
                note = it.note,
                canceledLessonIds = it.canceledLessonIds.split(',').filter(String::isNotBlank),
                customLessons = ScheduleCodec.decodeLessons(it.customLessonsJson)
                    .map { dto -> dto.toDomain(bells).toDto() },
            )
        }
        val meta = dao.getMeta() ?: defaultMeta()
        val templates = dao.getTemplates().map {
            BackupTemplateDto(
                id = it.id,
                name = it.name,
                isDayOff = it.isDayOff,
                lessons = ScheduleCodec.decodeLessons(it.lessonsJson)
                    .map { dto -> dto.toDomain(bells).toDto() },
                createdAtEpochMillis = it.createdAtEpochMillis,
            )
        }
        ScheduleCodec.encode(
            ScheduleBackup(
                schemaVersion = 2,
                exportedAtEpochMillis = System.currentTimeMillis(),
                weekdays = weekdays,
                lessons = lessons,
                bellTimes = bellEntities.map {
                    BellTimeDto(it.shift, it.number, it.startMinute, it.endMinute)
                },
                holidays = holidays,
                overrides = overrides,
                meta = BackupMetaDto(
                    activeShift = meta.activeShift,
                    alternatingWeeksEnabled = meta.alternatingWeeksEnabled,
                    weekAAnchorEpochDay = meta.weekAAnchorEpochDay,
                ),
                templates = templates,
            ),
        )
    }

    suspend fun importBackup(raw: String) = withContext(ioDispatcher) {
        val backup = ScheduleCodec.decode(raw)
        require(backup.weekdays.all { it.dayOfWeek in 1..7 }) { "Invalid weekday in backup" }
        require(backup.lessons.all { it.dayOfWeek in 1..7 }) { "Invalid lesson day in backup" }

        val bellDtos = backup.bellTimes.ifEmpty {
            val allLessons = buildList {
                addAll(backup.lessons.map { it.lesson })
                addAll(backup.overrides.flatMap { it.customLessons })
                addAll(backup.templates.flatMap { it.lessons })
            }
            deriveBellDtos(allLessons).ifEmpty {
                defaultBellTimes(Shift.FIRST).map {
                    BellTimeDto(it.shift, it.number, it.startMinute, it.endMinute)
                }
            }
        }
        val bells = bellMap(
            bellDtos.map {
                BellTimeEntity(it.shift, it.number, it.startMinute, it.endMinute)
            },
        )

        db.withTransaction {
            dao.clearWeekdays()
            dao.clearLessons()
            dao.clearBellTimes()
            dao.clearHolidays()
            dao.clearOverrides()
            dao.clearTemplates()
            dao.clearMeta()
            dao.upsertWeekdays(backup.weekdays.map { WeekdayEntity(it.dayOfWeek, it.isDayOff) })
            dao.upsertBellTimes(
                bellDtos.map {
                    BellTimeEntity(it.shift, it.number, it.startMinute, it.endMinute)
                },
            )
            dao.upsertLessons(
                backup.lessons.map { value ->
                    value.lesson.toEntity(DayOfWeek.of(value.dayOfWeek))
                },
            )
            dao.upsertHolidays(
                backup.holidays.map {
                    HolidayEntity(it.id, it.title, it.startEpochDay, it.endEpochDay)
                },
            )
            backup.overrides.forEach { item ->
                dao.upsertOverride(
                    DateOverrideEntity(
                        dateEpochDay = item.dateEpochDay,
                        kind = item.kind,
                        note = item.note,
                        canceledLessonIds = item.canceledLessonIds.joinToString(","),
                        customLessonsJson = ScheduleCodec.encodeLessons(
                            item.customLessons.map { it.toDomain(bells).toDto() },
                        ),
                    ),
                )
            }
            dao.upsertMeta(
                ScheduleMetaEntity(
                    activeShift = backup.meta.activeShift,
                    alternatingWeeksEnabled = backup.meta.alternatingWeeksEnabled,
                    weekAAnchorEpochDay = backup.meta.weekAAnchorEpochDay,
                ),
            )
            dao.upsertTemplates(
                backup.templates.map {
                    TemplateEntity(
                        id = it.id,
                        name = it.name,
                        isDayOff = it.isDayOff,
                        lessonsJson = ScheduleCodec.encodeLessons(
                            it.lessons.map { lesson -> lesson.toDomain(bells).toDto() },
                        ),
                        createdAtEpochMillis = it.createdAtEpochMillis,
                    )
                },
            )
        }
    }

    private fun buildTimetable(
        weekdays: List<WeekdayEntity>,
        lessons: List<LessonEntity>,
        holidays: List<HolidayEntity>,
        overrides: List<DateOverrideEntity>,
        meta: ScheduleMetaEntity?,
        bells: List<BellTimeEntity>,
    ): Timetable {
        val bellMap = bellMap(bells)
        val lessonsByDay = lessons.groupBy { it.dayOfWeek }
        val daySchedules = DayOfWeek.values().associateWith { dayOfWeek ->
            val weekday = weekdays.firstOrNull { it.dayOfWeek == dayOfWeek.value }
            DaySchedule(
                dayOfWeek = dayOfWeek,
                isDayOff = weekday?.isDayOff ?: true,
                lessons = lessonsByDay[dayOfWeek.value].orEmpty()
                    .map { it.toDomain(bellMap) },
            )
        }
        val holidayRanges = holidays.map {
            HolidayRange(
                id = it.id,
                title = it.title,
                start = LocalDate.ofEpochDay(it.startEpochDay),
                end = LocalDate.ofEpochDay(it.endEpochDay),
            )
        }
        val dateOverrides = overrides.associate { entity ->
            val date = LocalDate.ofEpochDay(entity.dateEpochDay)
            date to DateOverride(
                date = date,
                kind = runCatching { DateOverrideKind.valueOf(entity.kind) }
                    .getOrDefault(DateOverrideKind.DAY_OFF),
                note = entity.note,
                canceledLessonIds = entity.canceledLessonIds
                    .split(',')
                    .filter(String::isNotBlank)
                    .toSet(),
                lessons = ScheduleCodec.decodeLessons(entity.customLessonsJson)
                    .map { it.toDomain(bellMap) },
            )
        }
        return Timetable(
            days = daySchedules,
            holidays = holidayRanges,
            overrides = dateOverrides,
            activeShift = meta?.activeShift
                ?.let { runCatching { Shift.valueOf(it) }.getOrNull() }
                ?: Shift.FIRST,
            alternatingWeeksEnabled = meta?.alternatingWeeksEnabled ?: false,
            weekAStartMonday = meta?.weekAAnchorEpochDay
                ?.let(LocalDate::ofEpochDay)
                ?: LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
            bellTimes = bells.mapNotNull { it.toDomain() }
                .sortedWith(compareBy({ it.shift.ordinal }, { it.number })),
        )
    }

    private fun defaultWeekdays(): List<WeekdayEntity> = DayOfWeek.values().map { day ->
        WeekdayEntity(
            dayOfWeek = day.value,
            isDayOff = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
        )
    }

    private fun defaultMeta(): ScheduleMetaEntity = ScheduleMetaEntity(
        weekAAnchorEpochDay = LocalDate.now()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toEpochDay(),
    )

    private fun defaultBellTimes(shift: Shift): List<BellTimeEntity> {
        val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
        var minute = base
        return (1..7).map { number ->
            val start = minute.coerceIn(0, 23 * 60 + 15)
            val end = (start + 45).coerceAtMost(1440)
            val entity = BellTimeEntity(shift.name, number, start, end)
            minute += 55
            entity
        }
    }

    private fun defaultBellEntity(shift: Shift, number: Int): BellTimeEntity {
        val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
        val start = (base + (number - 1) * 55).coerceIn(0, 23 * 60 + 15)
        return BellTimeEntity(
            shift = shift.name,
            number = number,
            startMinute = start,
            endMinute = (start + 45).coerceAtMost(1440),
        )
    }

    private fun deriveBellDtos(lessons: List<LessonDto>): List<BellTimeDto> {
        val variants = linkedMapOf<Pair<String, Int>, MutableMap<Pair<Int, Int>, Int>>()
        lessons.forEach { lesson ->
            val key = lesson.shift to lesson.number
            val counts = variants.getOrPut(key) { mutableMapOf() }
            val time = lesson.startMinute to lesson.endMinute
            counts[time] = (counts[time] ?: 0) + 1
        }
        return variants.mapNotNull { (key, counts) ->
            val best = counts.maxByOrNull { it.value }?.key ?: return@mapNotNull null
            BellTimeDto(key.first, key.second, best.first, best.second)
        }
    }

    private fun buildDefaultLessons(): List<LessonEntity> {
        val bells = defaultBellTimes(Shift.FIRST)
        return buildList {
            DayOfWeek.values()
                .filter { it != DayOfWeek.SATURDAY && it != DayOfWeek.SUNDAY }
                .forEach { day ->
                    bells.forEach { bell ->
                        add(
                            LessonEntity(
                                id = UUID.randomUUID().toString(),
                                dayOfWeek = day.value,
                                number = bell.number,
                                title = "",
                                room = "",
                                shift = bell.shift,
                                parity = WeekParity.EVERY.name,
                            ),
                        )
                    }
                }
        }
    }

    private fun toTemplate(entity: TemplateEntity, bells: Map<Pair<Shift, Int>, BellTime>): DayTemplate =
        DayTemplate(
            id = entity.id,
            name = entity.name,
            isDayOff = entity.isDayOff,
            lessons = ScheduleCodec.decodeLessons(entity.lessonsJson)
                .map { it.toDomain(bells) },
            createdAtEpochMillis = entity.createdAtEpochMillis,
        )

    private fun String.appendCsv(value: String): String =
        (split(',').filter(String::isNotBlank) + value).distinct().joinToString(",")

    private fun bellMap(entities: List<BellTimeEntity>): Map<Pair<Shift, Int>, BellTime> =
        entities.mapNotNull { it.toDomain() }.associateBy { it.shift to it.number }

    private fun BellTimeEntity.toDomain(): BellTime? {
        val shift = runCatching { Shift.valueOf(shift) }.getOrNull() ?: return null
        val bell = BellTime(number, startMinute, endMinute, shift)
        return bell.takeIf { it.isValid }
    }

    private fun BellTime.toEntity(): BellTimeEntity =
        BellTimeEntity(shift.name, number, startMinute, endMinute)

    private fun Lesson.toEntity(day: DayOfWeek): LessonEntity = LessonEntity(
        id = id,
        dayOfWeek = day.value,
        number = number,
        title = title,
        room = room,
        shift = shift.name,
        parity = parity.name,
    )

    private fun resolve(content: Lesson, bells: Map<Pair<Shift, Int>, BellTime>): Lesson {
        val bell = bells[content.shift to content.number]
            ?: defaultBellEntity(content.shift, content.number).toDomain()
            ?: BellTime(content.number, 8 * 60, 8 * 60 + 45, content.shift)
        return content.copy(
            startMinute = bell.startMinute,
            endMinute = bell.endMinute,
        )
    }

    private fun LessonEntity.toDomain(bells: Map<Pair<Shift, Int>, BellTime>): Lesson {
        val shift = runCatching { Shift.valueOf(shift) }.getOrDefault(Shift.FIRST)
        return resolve(
            Lesson(
                id = id,
                number = number,
                title = title,
                room = room,
                startMinute = 0,
                endMinute = 0,
                shift = shift,
                parity = runCatching { WeekParity.valueOf(parity) }
                    .getOrDefault(WeekParity.EVERY),
            ),
            bells,
        )
    }

    private fun Lesson.toDto(): LessonDto = LessonDto(
        id = id,
        number = number,
        title = title,
        room = room,
        startMinute = startMinute,
        endMinute = endMinute,
        shift = shift.name,
        parity = parity.name,
    )

    private fun LessonEntity.toDto(bells: Map<Pair<Shift, Int>, BellTime>): LessonDto =
        toDomain(bells).toDto()

    private fun LessonDto.toDomain(bells: Map<Pair<Shift, Int>, BellTime>): Lesson {
        val shift = runCatching { Shift.valueOf(shift) }.getOrDefault(Shift.FIRST)
        return resolve(
            Lesson(
                id = id,
                number = number,
                title = title,
                room = room,
                startMinute = startMinute,
                endMinute = endMinute,
                shift = shift,
                parity = runCatching { WeekParity.valueOf(parity) }
                    .getOrDefault(WeekParity.EVERY),
            ),
            bells,
        )
    }

    private fun LessonDto.toEntity(day: DayOfWeek): LessonEntity = LessonEntity(
        id = id,
        dayOfWeek = day.value,
        number = number,
        title = title,
        room = room,
        shift = shift,
        parity = parity,
    )

    private fun DateOverride.toEntity(): DateOverrideEntity = DateOverrideEntity(
        dateEpochDay = date.toEpochDay(),
        kind = kind.name,
        note = note,
        canceledLessonIds = canceledLessonIds.joinToString(","),
        customLessonsJson = ScheduleCodec.encodeLessons(lessons.map { it.toDto() }),
    )
}
