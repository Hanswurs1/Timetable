package ru.school.timetable.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import ru.school.timetable.core.SystemTimeProvider
import ru.school.timetable.core.TimeProvider
import ru.school.timetable.data.local.BellTimeEntity
import ru.school.timetable.data.local.DateOverrideEntity
import ru.school.timetable.data.local.HolidayEntity
import ru.school.timetable.data.local.HomeworkEntity
import ru.school.timetable.data.local.LessonEntity
import ru.school.timetable.data.local.NoteEntity
import ru.school.timetable.data.local.ScheduleMetaEntity
import ru.school.timetable.data.local.ScheduleProfileEntity
import ru.school.timetable.data.local.TeacherEntity
import ru.school.timetable.data.local.TemplateEntity
import ru.school.timetable.data.local.TimetableDao
import ru.school.timetable.data.local.TimetableDatabase
import ru.school.timetable.data.local.WeekdayEntity
import ru.school.timetable.data.local.WeekTemplateEntity
import ru.school.timetable.domain.import.ImportToDate
import ru.school.timetable.domain.model.BellTime
import ru.school.timetable.domain.model.DateOverride
import ru.school.timetable.domain.model.DateOverrideKind
import ru.school.timetable.domain.model.DaySchedule
import ru.school.timetable.domain.model.HolidayRange
import ru.school.timetable.domain.model.HolidayScope
import ru.school.timetable.domain.model.Homework
import ru.school.timetable.domain.model.HomeworkKind
import ru.school.timetable.domain.model.ImportLesson
import ru.school.timetable.domain.model.Lesson
import ru.school.timetable.domain.model.LessonNote
import ru.school.timetable.domain.model.ScheduleProfile
import ru.school.timetable.domain.model.Shift
import ru.school.timetable.domain.model.Teacher
import ru.school.timetable.domain.model.Timetable
import ru.school.timetable.domain.model.WeekParity
import ru.school.timetable.domain.model.WeekTemplate
import ru.school.timetable.domain.model.holidayScopeAppliesTo
import ru.school.timetable.domain.model.resolveBellTime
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

data class ProfileTimetable(
    val profile: ScheduleProfile,
    val timetable: Timetable,
)

/** Домашние задания профиля для ежедневного напоминания. */
data class ReminderProfileHomework(
    val profileId: String,
    val profileName: String,
    val sortOrder: Int,
    val isActive: Boolean,
    val homework: List<Homework>,
)

private const val DEFAULT_PROFILE_ID = "main"
private const val DEFAULT_PROFILE_NAME = "Школа"
private const val DEFAULT_PROFILE_COLOR = 0xFF2E5BFF.toInt()

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableRepository(
    private val db: TimetableDatabase,
    private val dao: TimetableDao,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeProvider: TimeProvider = SystemTimeProvider,
) {

    val profiles: Flow<List<ScheduleProfile>> = dao.observeProfiles()
        .map { entities -> entities.map { it.toDomain() } }
        .distinctUntilChanged()

    val timetable: Flow<Timetable> = dao.observeMeta().flatMapLatest { meta ->
        val profileId = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        combine(
            dao.observeWeekdays(profileId),
            dao.observeLessons(profileId),
            dao.observeHolidays(profileId),
            dao.observeOverrides(profileId),
            combine(
                dao.observeBellTimes(profileId),
                dao.observeTeachers(profileId),
                dao.observeHomework(profileId),
            ) { bells, teachers, homework -> Triple(bells, teachers, homework) },
        ) { weekdays, lessons, holidays, overrides, data ->
            buildTimetable(
                profileId = profileId,
                weekdays = weekdays,
                lessons = lessons,
                holidays = holidays,
                overrides = overrides,
                meta = meta,
                bells = data.first,
                teachers = data.second,
                homework = data.third,
            )
        }
    }.distinctUntilChanged()

    val allTimetables: Flow<List<ProfileTimetable>> = combine(
        dao.observeProfiles(),
        combine(dao.observeAllWeekdays(), dao.observeAllLessons()) { weekdays, lessons ->
            weekdays to lessons
        },
        combine(dao.observeAllHolidays(), dao.observeAllOverrides()) { holidays, overrides ->
            holidays to overrides
        },
        combine(dao.observeAllBellTimes(), dao.observeAllTeachers()) { bells, teachers ->
            bells to teachers
        },
        combine(dao.observeAllHomework(), dao.observeMeta()) { homework, meta ->
            homework to meta
        },
    ) { profileEntities, weekdaysLessons, holidaysOverrides, bellsTeachers, homeworkMeta ->
        val (allHomework, meta) = homeworkMeta
        profileEntities.map { profile ->
            ProfileTimetable(
                profile = profile.toDomain(),
                timetable = buildTimetable(
                    profileId = profile.id,
                    weekdays = weekdaysLessons.first.filter { it.profileId == profile.id },
                    lessons = weekdaysLessons.second.filter { it.profileId == profile.id },
                    holidays = holidaysOverrides.first.filter { holiday ->
                        holidayScopeAppliesTo(
                            scope = if (holiday.applyToAll) HolidayScope.BOTH else HolidayScope.ACTIVE,
                            ownerProfileId = holiday.profileId,
                            targetProfileId = profile.id,
                        )
                    },
                    overrides = holidaysOverrides.second.filter { it.profileId == profile.id },
                    meta = meta,
                    bells = bellsTeachers.first.filter { it.profileId == profile.id },
                    teachers = bellsTeachers.second.filter { it.profileId == profile.id },
                    homework = allHomework.filter { it.profileId == profile.id },
                ),
            )
        }
    }.distinctUntilChanged()

    val templates: Flow<List<DayTemplate>> = dao.observeMeta().flatMapLatest { meta ->
        val profileId = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        combine(
            dao.observeTemplates(profileId),
            dao.observeBellTimes(profileId),
            dao.observeTeachers(profileId),
        ) { entities, bells, teachers ->
            val bellTimes = bells.mapNotNull { it.toDomain() }
            val teacherMap = teacherMap(teachers)
            entities.map { toTemplate(it, bellTimes, teacherMap) }
        }
    }.distinctUntilChanged()

    val notes: Flow<List<LessonNote>> = dao.observeMeta().flatMapLatest { meta ->
        val profileId = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        dao.observeNotes(profileId).map { entities -> entities.map { it.toDomain() } }
    }.distinctUntilChanged()

    val teachers: Flow<List<Teacher>> = dao.observeMeta().flatMapLatest { meta ->
        val profileId = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        dao.observeTeachers(profileId).map { entities -> entities.map { it.toDomain() } }
    }.distinctUntilChanged()

    val homework: Flow<List<Homework>> = dao.observeMeta().flatMapLatest { meta ->
        val profileId = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        dao.observeHomework(profileId).map { entities -> entities.map { it.toDomain() } }
    }.distinctUntilChanged()

    /** Шаблоны недель — общий список, не привязан к активному профилю. */
    val weekTemplates: Flow<List<WeekTemplate>> = dao.observeWeekTemplates()
        .map { entities ->
            entities.map { WeekTemplate(it.id, it.name, it.createdAtEpochMillis) }
        }
        .distinctUntilChanged()

    suspend fun ensureInitialized() = withContext(ioDispatcher) {
        db.withTransaction {
            var profileList = dao.getProfiles()
            if (profileList.isEmpty()) {
                dao.upsertProfile(
                    ScheduleProfileEntity(
                        id = DEFAULT_PROFILE_ID,
                        name = DEFAULT_PROFILE_NAME,
                        colorArgb = DEFAULT_PROFILE_COLOR,
                        sortOrder = 0,
                    ),
                )
                profileList = dao.getProfiles()
            }
            val meta = dao.getMeta() ?: defaultMeta().also { dao.upsertMeta(it) }
            val profileId = meta.activeProfileId.takeIf { id ->
                profileList.any { it.id == id }
            } ?: profileList.first().id
            if (profileId != meta.activeProfileId) {
                dao.upsertMeta(meta.copy(activeProfileId = profileId))
            }
            if (dao.getWeekdays(profileId).isEmpty()) {
                dao.upsertWeekdays(defaultWeekdays(profileId))
                if (dao.getLessons(profileId).isEmpty()) {
                    dao.upsertLessons(buildDefaultLessons(profileId))
                }
            }
            if (dao.getBellTimes(profileId).isEmpty()) {
                dao.upsertBellTimes(defaultBellTimes(profileId, Shift.FIRST))
            }
        }
    }

    suspend fun snapshot(profileId: String? = null): Timetable = withContext(ioDispatcher) {
        val pid = profileId ?: activeProfileId()
        buildTimetable(
            profileId = pid,
            weekdays = dao.getWeekdays(pid),
            lessons = dao.getLessons(pid),
            holidays = dao.getHolidays(pid),
            overrides = dao.getOverrides(pid),
            meta = dao.getMeta(),
            bells = dao.getBellTimes(pid),
            teachers = dao.getTeachers(pid),
            homework = dao.getHomework(pid),
        )
    }

    /**
     * Снимки дополнительных расписаний, выбранных для совместного показа.
     * Активный профиль исключается, порядок — по sortOrder (как в UI).
     */
    suspend fun parallelSnapshots(
        parallelProfileIds: Set<String>,
        excludeProfileId: String,
    ): List<Timetable> = withContext(ioDispatcher) {
        if (parallelProfileIds.isEmpty()) return@withContext emptyList()
        val profiles = dao.getProfiles()
            .filter { it.id != excludeProfileId && it.id in parallelProfileIds }
            .sortedBy { it.sortOrder }
        if (profiles.isEmpty()) return@withContext emptyList()
        val meta = dao.getMeta()
        profiles.map { profile ->
            buildTimetable(
                profileId = profile.id,
                weekdays = dao.getWeekdays(profile.id),
                lessons = dao.getLessons(profile.id),
                holidays = dao.getHolidays(profile.id),
                overrides = dao.getOverrides(profile.id),
                meta = meta,
                bells = dao.getBellTimes(profile.id),
                teachers = dao.getTeachers(profile.id),
                homework = dao.getHomework(profile.id),
            )
        }
    }

    /**
     * Домашние задания активного и выбранных параллельных расписаний.
     * Читает все ДЗ одним запросом и группирует в памяти, без запроса на
     * каждый профиль. Активный профиль всегда первый, остальные — по sortOrder.
     */
    suspend fun reminderProfiles(parallelProfileIds: Set<String>): List<ReminderProfileHomework> =
        withContext(ioDispatcher) {
            val profiles = dao.getProfiles()
            val meta = dao.getMeta()
            val activeId = meta?.activeProfileId
                ?.takeIf { id -> id.isNotBlank() && profiles.any { it.id == id } }
                ?: profiles.firstOrNull()?.id
            val homeworkByProfile = dao.getAllHomework().groupBy { it.profileId }
            val active = profiles.firstOrNull { it.id == activeId }
            val parallel = profiles
                .filter { it.id != activeId && it.id in parallelProfileIds }
                .sortedBy { it.sortOrder }
            (listOfNotNull(active) + parallel).map { profile ->
                ReminderProfileHomework(
                    profileId = profile.id,
                    profileName = profile.name,
                    sortOrder = profile.sortOrder,
                    isActive = profile.id == activeId,
                    homework = homeworkByProfile[profile.id].orEmpty().map { it.toDomain() },
                )
            }
        }

    suspend fun setActiveProfile(profileId: String) = withContext(ioDispatcher) {
        if (dao.getProfiles().none { it.id == profileId }) return@withContext
        val meta = dao.getMeta() ?: defaultMeta()
        dao.upsertMeta(meta.copy(activeProfileId = profileId))
    }

    suspend fun createProfile(name: String, colorArgb: Int): String = withContext(ioDispatcher) {
        val id = UUID.randomUUID().toString()
        val profiles = dao.getProfiles()
        val sortOrder = (profiles.maxOfOrNull { it.sortOrder } ?: -1) + 1
        db.withTransaction {
            dao.upsertProfile(
                ScheduleProfileEntity(
                    id = id,
                    name = name.trim().ifBlank { DEFAULT_PROFILE_NAME },
                    colorArgb = colorArgb,
                    sortOrder = sortOrder,
                ),
            )
            dao.upsertWeekdays(defaultWeekdays(id))
            dao.upsertBellTimes(defaultBellTimes(id, Shift.FIRST))
            val meta = dao.getMeta() ?: defaultMeta()
            dao.upsertMeta(meta.copy(activeProfileId = id))
        }
        id
    }

    suspend fun updateProfile(profile: ScheduleProfile) = withContext(ioDispatcher) {
        dao.upsertProfile(
            ScheduleProfileEntity(
                id = profile.id,
                name = profile.name.trim().ifBlank { DEFAULT_PROFILE_NAME },
                colorArgb = profile.colorArgb,
                sortOrder = profile.sortOrder,
            ),
        )
    }

    suspend fun deleteProfile(profileId: String): Boolean = withContext(ioDispatcher) {
        val profiles = dao.getProfiles()
        if (profiles.size <= 1 || profiles.none { it.id == profileId }) return@withContext false
        db.withTransaction {
            dao.clearWeekdaysForProfile(profileId)
            dao.clearLessonsForProfile(profileId)
            dao.clearBellTimesForProfile(profileId)
            dao.clearHolidaysForProfile(profileId)
            dao.clearOverridesForProfile(profileId)
            dao.clearTemplatesForProfile(profileId)
            dao.clearTeachersForProfile(profileId)
            dao.clearHomeworkForProfile(profileId)
            dao.clearNotesForProfile(profileId)
            dao.deleteProfile(profileId)
            val meta = dao.getMeta()
            if (meta?.activeProfileId == profileId) {
                val remaining = dao.getProfiles()
                dao.upsertMeta((meta ?: defaultMeta()).copy(activeProfileId = remaining.first().id))
            }
        }
        true
    }

    suspend fun saveLesson(dayOfWeek: DayOfWeek, lesson: Lesson) = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        db.withTransaction {
            dao.upsertWeekday(WeekdayEntity(profileId, dayOfWeek.value, isDayOff = false))
            val hasBell = dao.getBellTimes(profileId).any {
                it.shift == lesson.shift.name &&
                    it.number == lesson.number &&
                    (it.dayOfWeek == BellTime.ALL_DAYS || it.dayOfWeek == dayOfWeek.value)
            }
            if (!hasBell) {
                dao.upsertBellTime(defaultBellEntity(profileId, lesson.shift, lesson.number))
            }
            dao.upsertLesson(lesson.toEntity(profileId, dayOfWeek))
        }
    }

    /**
     * Пакетный импорт из текста. Заменяет уроки активной смены в указанных днях
     * и обновляет звонки для использованных номеров. Вся запись атомарна:
     * при ошибке расписание остаётся прежним.
     */
    suspend fun importLessons(lessonsByDay: Map<DayOfWeek, List<ImportLesson>>): Int =
        withContext(ioDispatcher) {
            val entries = lessonsByDay.filterValues { it.isNotEmpty() }
            require(entries.isNotEmpty()) { "Nothing to import" }
            entries.values.flatten().forEach { lesson ->
                require(lesson.number in 1..20) { "Invalid lesson number" }
                require(lesson.title.isNotBlank()) { "Lesson title is blank" }
                require(
                    lesson.startMinute in 0..1439 &&
                        lesson.endMinute in 1..1440 &&
                        lesson.endMinute > lesson.startMinute,
                ) { "Invalid lesson time" }
            }

            val profileId = activeProfileId()
            val shiftName = dao.getMeta()?.activeShift
                ?.let { runCatching { Shift.valueOf(it) }.getOrNull() }
                ?.name
                ?: Shift.FIRST.name
            db.withTransaction {
                val newLessons = mutableListOf<LessonEntity>()
                val bellTimesByNumber = LinkedHashMap<Int, LinkedHashMap<Int, Pair<Int, Int>>>()
                val newWeekdays = mutableListOf<WeekdayEntity>()
                entries.forEach { (day, lessons) ->
                    require(lessons.map { it.number }.distinct().size == lessons.size) {
                        "Duplicate lesson numbers in $day"
                    }
                    dao.deleteLessonsForDayAndShift(profileId, day.value, shiftName)
                    newWeekdays += WeekdayEntity(profileId, day.value, isDayOff = false)
                    lessons.forEach { lesson ->
                        bellTimesByNumber
                            .getOrPut(lesson.number) { LinkedHashMap() }[day.value] =
                            lesson.startMinute to lesson.endMinute
                        newLessons += Lesson(
                            id = UUID.randomUUID().toString(),
                            number = lesson.number,
                            title = lesson.title.trim(),
                            startMinute = lesson.startMinute,
                            endMinute = lesson.endMinute,
                            shift = Shift.valueOf(shiftName),
                            parity = WeekParity.EVERY,
                        ).toEntity(profileId, day)
                    }
                }
                val newBells = mutableListOf<BellTimeEntity>()
                bellTimesByNumber.forEach { (number, timesByDay) ->
                    dao.deleteBellTimesForNumber(profileId, shiftName, number)
                    // Общее время берём из последнего дня импорта, как раньше.
                    val default = timesByDay.values.last()
                    newBells += BellTimeEntity(
                        profileId = profileId,
                        shift = shiftName,
                        number = number,
                        startMinute = default.first,
                        endMinute = default.second,
                        dayOfWeek = BellTime.ALL_DAYS,
                    )
                    timesByDay.forEach { (dayOfWeek, time) ->
                        if (time != default) {
                            newBells += BellTimeEntity(
                                profileId = profileId,
                                shift = shiftName,
                                number = number,
                                startMinute = time.first,
                                endMinute = time.second,
                                dayOfWeek = dayOfWeek,
                            )
                        }
                    }
                }
                // Один вызов на таблицу: меньше round-trip'ов внутри транзакции.
                dao.upsertWeekdays(newWeekdays)
                dao.upsertBellTimes(newBells)
                dao.upsertLessons(newLessons)
            }
            entries.values.sumOf { it.size }
        }

    /**
     * Импорт на конкретную дату (разовая замена, а не неделя). Берутся уроки
     * для дня недели этой даты; если такого дня в тексте нет — первый непустой
     * список. Вся логика сборки — в ImportToDate (чистая, покрыта тестами),
     * запись идёт через saveCustomDay: создаётся DateOverride, неделя и звонки
     * не трогаются.
     */
    suspend fun importLessonsForDate(
        date: LocalDate,
        lessonsByDay: Map<DayOfWeek, List<ImportLesson>>,
    ): Int = withContext(ioDispatcher) {
        val shiftName = dao.getMeta()?.activeShift
            ?.let { runCatching { Shift.valueOf(it) }.getOrNull() }
            ?.name
            ?: Shift.FIRST.name
        val override = ImportToDate.buildOverride(
            date = date,
            lessonsByDay = lessonsByDay,
            shift = Shift.valueOf(shiftName),
        )
        saveCustomDay(
            date = override.date,
            note = override.note,
            lessons = override.lessons,
            previousDate = null,
        )
        override.lessons.size
    }

    suspend fun deleteLesson(lessonId: String) = withContext(ioDispatcher) {
        dao.deleteLesson(lessonId)
    }

    suspend fun deleteLessons(lessonIds: Set<String>) = withContext(ioDispatcher) {
        if (lessonIds.isNotEmpty()) dao.deleteLessons(lessonIds.toList())
    }

    /**
     * Меняет уроки местами. Номер урока определяет звонок, поэтому достаточно
     * обменять номера: время и порядок в дне подтянутся автоматически.
     */
    suspend fun swapLessons(firstId: String, secondId: String) = withContext(ioDispatcher) {
        val first = dao.getLesson(firstId) ?: return@withContext
        val second = dao.getLesson(secondId) ?: return@withContext
        if (first.profileId != second.profileId || first.id == second.id) return@withContext
        db.withTransaction {
            dao.upsertLesson(first.copy(number = second.number))
            dao.upsertLesson(second.copy(number = first.number))
        }
    }

    /**
     * Переставляет уроки в указанном порядке и перенумеровывает их с 1.
     * Если для нового номера нет звонка, создаётся время по умолчанию.
     */
    suspend fun reorderLessons(dayOfWeek: DayOfWeek, orderedIds: List<String>) = withContext(ioDispatcher) {
        if (orderedIds.isEmpty()) return@withContext
        val profileId = activeProfileId()
        val lessons = dao.getLessonsForDay(profileId, dayOfWeek.value)
        val byId = lessons.associateBy { it.id }
        if (orderedIds.any { it !in byId }) return@withContext
        db.withTransaction {
            val bells = dao.getBellTimes(profileId).toMutableList()
            orderedIds.forEachIndexed { index, id ->
                val entity = byId.getValue(id)
                val number = index + 1
                val shift = runCatching { Shift.valueOf(entity.shift) }.getOrDefault(Shift.FIRST)
                if (bells.none {
                        it.shift == entity.shift &&
                            it.number == number &&
                            (it.dayOfWeek == BellTime.ALL_DAYS || it.dayOfWeek == dayOfWeek.value)
                    }
                ) {
                    val bell = defaultBellEntity(profileId, shift, number)
                    dao.upsertBellTime(bell)
                    bells += bell
                }
                dao.upsertLesson(entity.copy(number = number))
            }
        }
    }

    suspend fun setDayOff(dayOfWeek: DayOfWeek, isDayOff: Boolean) = withContext(ioDispatcher) {
        dao.upsertWeekday(WeekdayEntity(activeProfileId(), dayOfWeek.value, isDayOff))
    }

    suspend fun copyDay(source: DayOfWeek, targets: Set<DayOfWeek>): Boolean = withContext(ioDispatcher) {
        if (targets.isEmpty() || targets == setOf(source)) return@withContext false
        val profileId = activeProfileId()
        val sourceWeekday = dao.getWeekdays(profileId).firstOrNull { it.dayOfWeek == source.value }
            ?: WeekdayEntity(profileId, source.value, isDayOff = false)
        val sourceLessons = dao.getLessonsForDay(profileId, source.value)
        db.withTransaction {
            targets.forEach { target ->
                dao.deleteLessonsForDay(profileId, target.value)
                dao.upsertWeekday(
                    WeekdayEntity(profileId, target.value, sourceWeekday.isDayOff),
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

    /**
     * Сохраняет звонок. Если [days] пуст, сохраняется один вариант с
     * dayOfWeek из [bell] (-1 — общий). Если выбраны отдельные дни, создаются
     * записи для каждого дня; выбор всех семи дней заменяет общий звонок.
     *
     * [originalDayOfWeek] — день редактируемой записи. Нужен, чтобы при переносе
     * звонка на другие дни не оставалась его старая копия. При правке дневного
     * звонка выбор всех дней заменяет все записи номера общим временем; правка
     * общего звонка, наоборот, не удаляет отдельные дни.
     */
    suspend fun saveBellTime(
        bell: BellTime,
        days: Set<DayOfWeek> = emptySet(),
        originalDayOfWeek: Int? = null,
    ) = withContext(ioDispatcher) {
        require(bell.isValid) { "Invalid bell time" }
        require(
            originalDayOfWeek == null ||
                originalDayOfWeek == BellTime.ALL_DAYS ||
                originalDayOfWeek in 1..7,
        ) { "Invalid original bell day" }
        val profileId = activeProfileId()
        if (days.isEmpty()) {
            dao.upsertBellTime(bell.toEntity(profileId))
            return@withContext
        }
        db.withTransaction {
            val wasDaySpecific = originalDayOfWeek != null &&
                originalDayOfWeek != BellTime.ALL_DAYS
            if (days.size == DayOfWeek.values().size) {
                // Общий звонок не должен стирать отдельные дни, но если им
                // заменяют дневной звонок, старые записи этого номера уходят.
                if (wasDaySpecific || bell.dayOfWeek != BellTime.ALL_DAYS) {
                    dao.deleteBellTimesForNumber(profileId, bell.shift.name, bell.number)
                }
                dao.upsertBellTime(bell.copy(dayOfWeek = BellTime.ALL_DAYS).toEntity(profileId))
            } else {
                if (
                    originalDayOfWeek != null &&
                    originalDayOfWeek != BellTime.ALL_DAYS &&
                    days.none { it.value == originalDayOfWeek }
                ) {
                    dao.deleteBellTime(profileId, bell.shift.name, bell.number, originalDayOfWeek)
                }
                dao.upsertBellTimes(
                    days.sortedBy { it.value }.map { day ->
                        bell.copy(dayOfWeek = day.value).toEntity(profileId)
                    },
                )
            }
        }
    }

    /** Нельзя удалить звонок, пока на него ссылается хотя бы один урок. */
    suspend fun deleteBellTime(
        shift: Shift,
        number: Int,
        dayOfWeek: Int = BellTime.ALL_DAYS,
    ): Boolean = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        val usedInWeekly = if (dayOfWeek == BellTime.ALL_DAYS) {
            dao.countLessonsUsingBell(profileId, shift.name, number) > 0
        } else {
            dao.getLessons(profileId).any {
                it.dayOfWeek == dayOfWeek && it.shift == shift.name && it.number == number
            }
        }
        val usedInOverrides = dao.getOverrides(profileId).any { entity ->
            ScheduleCodec.decodeLessons(entity.customLessonsJson).any {
                it.shift == shift.name && it.number == number
            }
        }
        val usedInTemplates = dao.getTemplates(profileId).any { entity ->
            ScheduleCodec.decodeLessons(entity.lessonsJson).any {
                it.shift == shift.name && it.number == number
            }
        }
        if (usedInWeekly || usedInOverrides || usedInTemplates) return@withContext false
        dao.deleteBellTime(profileId, shift.name, number, dayOfWeek)
        true
    }

    suspend fun setActiveShift(shift: Shift) = withContext(ioDispatcher) {
        val current = dao.getMeta() ?: defaultMeta()
        val profileId = current.activeProfileId.ifBlank { DEFAULT_PROFILE_ID }
        dao.upsertMeta(current.copy(activeShift = shift.name))
        if (dao.getBellTimes(profileId).none { it.shift == shift.name }) {
            dao.upsertBellTimes(defaultBellTimes(profileId, shift))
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

    suspend fun setHoliday(
        range: HolidayRange,
        scope: HolidayScope = HolidayScope.ACTIVE,
    ) = withContext(ioDispatcher) {
        require(!range.end.isBefore(range.start)) { "Holiday end is before start" }
        dao.upsertHoliday(
            HolidayEntity(
                id = range.id,
                profileId = activeProfileId(),
                title = range.title,
                startEpochDay = range.start.toEpochDay(),
                endEpochDay = range.end.toEpochDay(),
                applyToAll = scope == HolidayScope.BOTH,
            ),
        )
    }

    suspend fun removeHoliday(id: String) = withContext(ioDispatcher) {
        dao.deleteHoliday(id)
    }

    suspend fun markDate(date: LocalDate, override: DateOverride) = withContext(ioDispatcher) {
        dao.upsertOverride(override.toEntity(activeProfileId()))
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
        val profileId = activeProfileId()
        db.withTransaction {
            if (previousDate != null && previousDate != date) {
                dao.deleteOverride(profileId, previousDate.toEpochDay())
            }
            dao.upsertOverride(
                DateOverride(
                    date = date,
                    kind = DateOverrideKind.CUSTOM_DAY,
                    note = note,
                    lessons = lessons,
                ).toEntity(profileId),
            )
        }
    }

    suspend fun removeDateOverride(date: LocalDate) = withContext(ioDispatcher) {
        dao.deleteOverride(activeProfileId(), date.toEpochDay())
    }

    /**
     * profileId приходит из действия в уведомлении: пользователь мог успеть
     * переключить активное расписание, и действие не должно молча изменить
     * чужой профиль. Неизвестный (удалённый) профиль — no-op.
     */
    suspend fun markDateOff(
        date: LocalDate,
        note: String = "",
        profileId: String? = null,
    ) = withContext(ioDispatcher) {
        val pid = resolveProfileId(profileId) ?: return@withContext
        dao.upsertOverride(
            DateOverrideEntity(
                profileId = pid,
                dateEpochDay = date.toEpochDay(),
                kind = DateOverrideKind.DAY_OFF.name,
                note = note,
                canceledLessonIds = "",
                customLessonsJson = "",
            ),
        )
    }

    suspend fun cancelLessonOnDate(
        date: LocalDate,
        lessonId: String,
        profileId: String? = null,
    ) = withContext(ioDispatcher) {
        val pid = resolveProfileId(profileId) ?: return@withContext
        val existing = dao.getOverrides(pid).firstOrNull { it.dateEpochDay == date.toEpochDay() }
        if (existing?.kind == DateOverrideKind.DAY_OFF.name) return@withContext
        if (existing?.kind == DateOverrideKind.CUSTOM_DAY.name) {
            dao.upsertOverride(existing.copy(canceledLessonIds = existing.canceledLessonIds.appendCsv(lessonId)))
        } else {
            val canceled = existing?.canceledLessonIds.orEmpty().appendCsv(lessonId)
            dao.upsertOverride(
                existing?.copy(kind = DateOverrideKind.CANCEL_LESSONS.name, canceledLessonIds = canceled)
                    ?: DateOverrideEntity(
                        profileId = pid,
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
        val profileId = activeProfileId()
        val weekday = dao.getWeekdays(profileId).firstOrNull { it.dayOfWeek == dayOfWeek.value }
        val bells = dao.getBellTimes(profileId).mapNotNull { it.toDomain() }
        val teacherMap = teacherMap(dao.getTeachers(profileId))
        val lessons = dao.getLessonsForDay(profileId, dayOfWeek.value)
            .map { it.toDto(bells, teacherMap, dayOfWeek.value) }
        dao.upsertTemplate(
            TemplateEntity(
                id = UUID.randomUUID().toString(),
                profileId = profileId,
                name = name.trim().ifBlank { "Шаблон" },
                isDayOff = weekday?.isDayOff ?: false,
                lessonsJson = ScheduleCodec.encodeLessons(lessons),
                createdAtEpochMillis = timeProvider.now().toEpochMilli(),
            ),
        )
    }

    suspend fun applyTemplate(templateId: String, target: DayOfWeek) = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        val template = dao.getTemplates(profileId).firstOrNull { it.id == templateId } ?: return@withContext
        val dtoLessons = ScheduleCodec.decodeLessons(template.lessonsJson)
        db.withTransaction {
            dao.deleteLessonsForDay(profileId, target.value)
            dao.upsertWeekday(WeekdayEntity(profileId, target.value, template.isDayOff))
            dao.upsertLessons(
                dtoLessons.map { dto ->
                    dto.toEntity(profileId, target).copy(id = UUID.randomUUID().toString())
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
        val profileId = activeProfileId()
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
            dao.clearWeekdaysForProfile(profileId)
            dao.clearLessonsForProfile(profileId)
            dao.clearBellTimesForProfile(profileId)
            dao.upsertWeekdays(defaultWeekdays(profileId))
            dao.upsertBellTimes(bells.map { it.toEntity(profileId) })
            defaultWeekdays(profileId).filterNot { it.isDayOff }.forEach { day ->
                dao.upsertLessons(
                    bells.map { bell ->
                        Lesson(
                            id = UUID.randomUUID().toString(),
                            number = bell.number,
                            startMinute = bell.startMinute,
                            endMinute = bell.endMinute,
                            shift = bell.shift,
                        ).toEntity(profileId, DayOfWeek.of(day.dayOfWeek))
                    },
                )
            }
            val meta = dao.getMeta() ?: defaultMeta()
            dao.upsertMeta(meta.copy(activeShift = Shift.FIRST.name))
        }
    }

    suspend fun saveHomework(item: Homework) = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        val existing = dao.getHomeworkById(item.id)
        dao.upsertHomework(
            HomeworkEntity(
                id = item.id,
                profileId = profileId,
                dateEpochDay = item.date.toEpochDay(),
                lessonNumber = item.lessonNumber,
                subject = item.subject.trim(),
                title = item.title.trim(),
                dueEpochDay = item.dueDate.toEpochDay(),
                done = item.done,
                kind = item.kind.name,
                createdAtEpochMillis = existing?.createdAtEpochMillis
                    ?: timeProvider.now().toEpochMilli(),
            ),
        )
    }

    suspend fun setHomeworkDone(id: String, done: Boolean) = withContext(ioDispatcher) {
        val entity = dao.getHomeworkById(id) ?: return@withContext
        dao.upsertHomework(entity.copy(done = done))
    }

    suspend fun deleteHomework(id: String) = withContext(ioDispatcher) {
        dao.deleteHomework(id)
    }

    suspend fun saveNote(note: LessonNote) = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        val existing = dao.getNoteById(note.id)
        val now = timeProvider.now().toEpochMilli()
        dao.upsertNote(
            NoteEntity(
                id = note.id,
                profileId = profileId,
                dateEpochDay = note.date.toEpochDay(),
                subject = note.subject.trim(),
                text = note.text.trim(),
                createdAtEpochMillis = existing?.createdAtEpochMillis ?: now,
                updatedAtEpochMillis = maxOf(note.updatedAtEpochMillis, now),
            ),
        )
    }

    suspend fun deleteNote(id: String) = withContext(ioDispatcher) {
        dao.deleteNote(id)
    }

    suspend fun saveTeacher(teacher: Teacher) = withContext(ioDispatcher) {
        val subject = teacher.subject.trim()
        if (subject.isBlank()) return@withContext
        val profileId = activeProfileId()
        if (teacher.name.isBlank() && teacher.contact.isBlank() && teacher.room.isBlank()) {
            dao.deleteTeacher(profileId, subject)
            return@withContext
        }
        dao.upsertTeacher(
            TeacherEntity(
                profileId = profileId,
                subject = subject,
                name = teacher.name.trim(),
                contact = teacher.contact.trim(),
                room = teacher.room.trim(),
                updatedAtEpochMillis = timeProvider.now().toEpochMilli(),
            ),
        )
    }

    suspend fun deleteTeacher(subject: String) = withContext(ioDispatcher) {
        dao.deleteTeacher(activeProfileId(), subject)
    }

    /**
     * Сохраняет снимок текущей недели активного профиля: уроки, звонки и
     * выходные. Каникулы, разовые замены (date_overrides) и домашние задания
     * в шаблон не входят и при применении не трогаются.
     */
    suspend fun saveWeekTemplate(name: String): String = withContext(ioDispatcher) {
        val templateName = name.trim()
        require(templateName.isNotBlank()) { "Week template name is blank" }
        val profileId = activeProfileId()
        val bells = dao.getBellTimes(profileId)
        val bellTimes = bells.mapNotNull { it.toDomain() }
        val teachers = teacherMap(dao.getTeachers(profileId))
        val payload = WeekTemplatePayload(
            weekdays = dao.getWeekdays(profileId).map {
                BackupWeekdayDto(it.dayOfWeek, it.isDayOff, profileId)
            },
            lessons = dao.getLessons(profileId).map {
                BackupLessonDto(
                    dayOfWeek = it.dayOfWeek,
                    lesson = it.toDto(bellTimes, teachers, it.dayOfWeek),
                    profileId = profileId,
                )
            },
            bellTimes = bells.map {
                BellTimeDto(
                    shift = it.shift,
                    number = it.number,
                    startMinute = it.startMinute,
                    endMinute = it.endMinute,
                    profileId = profileId,
                    dayOfWeek = it.dayOfWeek,
                )
            },
        )
        val id = UUID.randomUUID().toString()
        dao.upsertWeekTemplate(
            WeekTemplateEntity(
                id = id,
                name = templateName,
                createdAtEpochMillis = timeProvider.now().toEpochMilli(),
                payloadJson = ScheduleCodec.encodeWeekTemplate(payload),
            ),
        )
        id
    }

    /**
     * Применяет шаблон к активному профилю: в одной транзакции очищаются его
     * уроки, звонки и выходные и вставляются данные шаблона. date_overrides,
     * каникулы и homework не трогаются. Flow из Room сам пересоберёт
     * расписание и alarm-план (см. collector в MainViewModel).
     */
    suspend fun applyWeekTemplate(id: String) = withContext(ioDispatcher) {
        val entity = dao.getWeekTemplate(id) ?: error("Week template not found")
        val payload = ScheduleCodec.decodeWeekTemplate(entity.payloadJson)
        val profileId = activeProfileId()
        db.withTransaction {
            dao.clearWeekdaysForProfile(profileId)
            dao.clearLessonsForProfile(profileId)
            dao.clearBellTimesForProfile(profileId)
            dao.upsertWeekdays(
                payload.weekdays.map { WeekdayEntity(profileId, it.dayOfWeek, it.isDayOff) },
            )
            dao.upsertBellTimes(
                payload.bellTimes.map {
                    BellTimeEntity(
                        profileId = profileId,
                        shift = it.shift,
                        number = it.number,
                        startMinute = it.startMinute,
                        endMinute = it.endMinute,
                        dayOfWeek = it.dayOfWeek,
                    )
                },
            )
            dao.upsertLessons(
                payload.lessons.map { it.lesson.toEntity(profileId, DayOfWeek.of(it.dayOfWeek)) },
            )
        }
    }

    /**
     * Применяет шаблон из QR-кода к активному профилю: в одной транзакции
     * заменяет уроки, звонки и выходные, не трогая разовые замены, каникулы и
     * домашние задания. Урокам выдаются новые id, чтобы исключить конфликт с
     * другими профилями (id уроков — глобальный первичный ключ). Активная
     * смена переключается на смену из QR-кода, если она там указана.
     */
    suspend fun applyWeekTemplatePayload(payload: WeekTemplatePayload) = withContext(ioDispatcher) {
        val profileId = activeProfileId()
        val importedShift = (payload.lessons.firstOrNull()?.lesson?.shift
            ?: payload.bellTimes.firstOrNull()?.shift)
            ?.let { runCatching { Shift.valueOf(it) }.getOrNull() }
        db.withTransaction {
            dao.clearWeekdaysForProfile(profileId)
            dao.clearLessonsForProfile(profileId)
            dao.clearBellTimesForProfile(profileId)
            dao.upsertWeekdays(
                payload.weekdays.map { WeekdayEntity(profileId, it.dayOfWeek, it.isDayOff) },
            )
            dao.upsertBellTimes(
                payload.bellTimes.map {
                    BellTimeEntity(
                        profileId = profileId,
                        shift = it.shift,
                        number = it.number,
                        startMinute = it.startMinute,
                        endMinute = it.endMinute,
                        dayOfWeek = it.dayOfWeek,
                    )
                },
            )
            dao.upsertLessons(
                payload.lessons.map { entry ->
                    entry.lesson.copy(id = UUID.randomUUID().toString())
                        .toEntity(profileId, DayOfWeek.of(entry.dayOfWeek))
                },
            )
            if (importedShift != null) {
                val meta = dao.getMeta() ?: defaultMeta()
                dao.upsertMeta(meta.copy(activeShift = importedShift.name))
            }
        }
    }

    suspend fun deleteWeekTemplate(id: String) = withContext(ioDispatcher) {
        dao.deleteWeekTemplate(id)
    }

    suspend fun exportBackup(): String = withContext(ioDispatcher) {
        val profiles = dao.getProfiles()
        val allBells = dao.getAllBellTimes()
        val allTeachers = dao.getAllTeachers()
        val bellTimes = profiles.associate { profile ->
            profile.id to allBells.filter { it.profileId == profile.id }.mapNotNull { it.toDomain() }
        }
        val teacherMaps = profiles.associate { profile ->
            profile.id to teacherMap(allTeachers.filter { it.profileId == profile.id })
        }
        val meta = dao.getMeta() ?: defaultMeta()

        val weekdays = dao.getAllWeekdays().map {
            BackupWeekdayDto(it.dayOfWeek, it.isDayOff, it.profileId)
        }
        val lessons = dao.getAllLessons().map {
            val bells = bellTimes[it.profileId].orEmpty()
            val teachers = teacherMaps[it.profileId].orEmpty()
            BackupLessonDto(it.dayOfWeek, it.toDto(bells, teachers, it.dayOfWeek), it.profileId)
        }
        val holidays = dao.getAllHolidays().map {
            BackupHolidayDto(
                id = it.id,
                title = it.title,
                startEpochDay = it.startEpochDay,
                endEpochDay = it.endEpochDay,
                profileId = it.profileId,
                applyToAll = it.applyToAll,
            )
        }
        val overrides = dao.getAllOverrides().map {
            val bells = bellTimes[it.profileId].orEmpty()
            val teachers = teacherMaps[it.profileId].orEmpty()
            val date = LocalDate.ofEpochDay(it.dateEpochDay)
            BackupOverrideDto(
                dateEpochDay = it.dateEpochDay,
                kind = it.kind,
                note = it.note,
                canceledLessonIds = it.canceledLessonIds.split(',').filter(String::isNotBlank),
                customLessons = ScheduleCodec.decodeLessons(it.customLessonsJson)
                    .map { dto -> dto.toDomain(bells, teachers, date.dayOfWeek.value).toDto() },
                profileId = it.profileId,
            )
        }
        val templates = dao.getAllTemplates().map {
            val bells = bellTimes[it.profileId].orEmpty()
            val teachers = teacherMaps[it.profileId].orEmpty()
            BackupTemplateDto(
                id = it.id,
                name = it.name,
                isDayOff = it.isDayOff,
                lessons = ScheduleCodec.decodeLessons(it.lessonsJson)
                    .map { dto -> dto.toDomain(bells, teachers, null).toDto() },
                createdAtEpochMillis = it.createdAtEpochMillis,
                profileId = it.profileId,
            )
        }

        ScheduleCodec.encode(
            ScheduleBackup(
                schemaVersion = 4,
                exportedAtEpochMillis = timeProvider.now().toEpochMilli(),
                weekdays = weekdays,
                lessons = lessons,
                bellTimes = allBells.map {
                    BellTimeDto(
                        shift = it.shift,
                        number = it.number,
                        startMinute = it.startMinute,
                        endMinute = it.endMinute,
                        profileId = it.profileId,
                        dayOfWeek = it.dayOfWeek,
                    )
                },
                holidays = holidays,
                overrides = overrides,
                meta = BackupMetaDto(
                    activeShift = meta.activeShift,
                    alternatingWeeksEnabled = meta.alternatingWeeksEnabled,
                    weekAAnchorEpochDay = meta.weekAAnchorEpochDay,
                    activeProfileId = meta.activeProfileId,
                ),
                templates = templates,
                profiles = profiles.map {
                    BackupProfileDto(it.id, it.name, it.colorArgb, it.sortOrder)
                },
                homework = dao.getAllHomework().map {
                    BackupHomeworkDto(
                        id = it.id,
                        dateEpochDay = it.dateEpochDay,
                        lessonNumber = it.lessonNumber,
                        subject = it.subject,
                        title = it.title,
                        dueEpochDay = it.dueEpochDay,
                        done = it.done,
                        kind = it.kind,
                        profileId = it.profileId,
                    )
                },
                notes = dao.getAllNotes().map {
                    BackupNoteDto(
                        id = it.id,
                        dateEpochDay = it.dateEpochDay,
                        subject = it.subject,
                        text = it.text,
                        createdAtEpochMillis = it.createdAtEpochMillis,
                        updatedAtEpochMillis = it.updatedAtEpochMillis,
                        profileId = it.profileId,
                    )
                },
                teachers = allTeachers.map {
                    BackupTeacherDto(it.subject, it.name, it.contact, it.room, it.profileId)
                },
            ),
        )
    }

    suspend fun importBackup(raw: String) = withContext(ioDispatcher) {
        val backup = ScheduleCodec.decode(raw)
        val profileDtos = backup.profiles.ifEmpty {
            listOf(BackupProfileDto(DEFAULT_PROFILE_ID, DEFAULT_PROFILE_NAME, DEFAULT_PROFILE_COLOR, 0))
        }
        val profileIds = profileDtos.map { it.id }.toSet()
        val activeProfileId = backup.meta.activeProfileId.takeIf { it in profileIds }
            ?: profileIds.first()

        val bellDtos = backup.bellTimes.ifEmpty {
            val allLessons = buildList {
                addAll(backup.lessons.map { it.profileId to it.lesson })
                backup.overrides.forEach { item ->
                    item.customLessons.forEach { add(item.profileId to it) }
                }
                backup.templates.forEach { template ->
                    template.lessons.forEach { add(template.profileId to it) }
                }
            }
            allLessons.groupBy({ it.first }, { it.second })
                .flatMap { (profileId, lessons) ->
                    deriveBellDtos(lessons).map { it.copy(profileId = profileId) }
                }
        }
        val allBells = bellDtos.map {
            BellTimeEntity(it.profileId, it.shift, it.number, it.startMinute, it.endMinute, it.dayOfWeek)
        }
        val bellsByProfile = profileIds.associateWith { profileId ->
            allBells.filter { it.profileId == profileId }.mapNotNull { it.toDomain() }
        }

        db.withTransaction {
            dao.clearWeekdays()
            dao.clearLessons()
            dao.clearBellTimes()
            dao.clearHolidays()
            dao.clearOverrides()
            dao.clearTemplates()
            dao.clearTeachers()
            dao.clearHomework()
            dao.clearNotes()
            dao.clearMeta()
            dao.clearProfiles()

            dao.upsertProfiles(
                profileDtos.map {
                    ScheduleProfileEntity(it.id, it.name, it.colorArgb, it.sortOrder)
                },
            )
            dao.upsertWeekdays(
                backup.weekdays.map { WeekdayEntity(it.profileId, it.dayOfWeek, it.isDayOff) },
            )
            dao.upsertBellTimes(
                profileIds.flatMap { profileId ->
                    val values = allBells.filter { it.profileId == profileId }
                    values.ifEmpty {
                        defaultBellTimes(profileId, Shift.FIRST)
                    }
                },
            )
            dao.upsertLessons(
                backup.lessons.map { value ->
                    value.lesson.toEntity(value.profileId, DayOfWeek.of(value.dayOfWeek))
                },
            )
            dao.upsertHolidays(
                backup.holidays.map {
                    HolidayEntity(
                        id = it.id,
                        profileId = it.profileId,
                        title = it.title,
                        startEpochDay = it.startEpochDay,
                        endEpochDay = it.endEpochDay,
                        applyToAll = it.applyToAll,
                    )
                },
            )
            backup.overrides.forEach { item ->
                val bells = bellsByProfile[item.profileId].orEmpty()
                val dayOfWeek = LocalDate.ofEpochDay(item.dateEpochDay).dayOfWeek.value
                dao.upsertOverride(
                    DateOverrideEntity(
                        profileId = item.profileId,
                        dateEpochDay = item.dateEpochDay,
                        kind = item.kind,
                        note = item.note,
                        canceledLessonIds = item.canceledLessonIds.joinToString(","),
                        customLessonsJson = ScheduleCodec.encodeLessons(
                            item.customLessons.map { it.toDomain(bells, emptyMap(), dayOfWeek).toDto() },
                        ),
                    ),
                )
            }
            dao.upsertMeta(
                ScheduleMetaEntity(
                    activeShift = backup.meta.activeShift,
                    alternatingWeeksEnabled = backup.meta.alternatingWeeksEnabled,
                    weekAAnchorEpochDay = backup.meta.weekAAnchorEpochDay,
                    activeProfileId = activeProfileId,
                ),
            )
            dao.upsertTemplates(
                backup.templates.map {
                    val bells = bellsByProfile[it.profileId].orEmpty()
                    TemplateEntity(
                        id = it.id,
                        profileId = it.profileId,
                        name = it.name,
                        isDayOff = it.isDayOff,
                        lessonsJson = ScheduleCodec.encodeLessons(
                            it.lessons.map { lesson -> lesson.toDomain(bells, emptyMap(), null).toDto() },
                        ),
                        createdAtEpochMillis = it.createdAtEpochMillis,
                    )
                },
            )
            dao.upsertHomeworkBatch(
                backup.homework.map {
                    HomeworkEntity(
                        id = it.id,
                        profileId = it.profileId,
                        dateEpochDay = it.dateEpochDay,
                        lessonNumber = it.lessonNumber,
                        subject = it.subject,
                        title = it.title,
                        dueEpochDay = it.dueEpochDay,
                        done = it.done,
                        kind = it.kind,
                        createdAtEpochMillis = timeProvider.now().toEpochMilli(),
                    )
                },
            )
            dao.upsertNoteBatch(
                backup.notes.map {
                    NoteEntity(
                        id = it.id,
                        profileId = it.profileId,
                        dateEpochDay = it.dateEpochDay,
                        subject = it.subject,
                        text = it.text,
                        createdAtEpochMillis = it.createdAtEpochMillis,
                        updatedAtEpochMillis = it.updatedAtEpochMillis,
                    )
                },
            )
            backup.teachers.forEach {
                dao.upsertTeacher(
                    TeacherEntity(
                        profileId = it.profileId,
                        subject = it.subject,
                        name = it.name,
                        contact = it.contact,
                        room = it.room,
                        updatedAtEpochMillis = timeProvider.now().toEpochMilli(),
                    ),
                )
            }
        }
    }

    private fun buildTimetable(
        profileId: String,
        weekdays: List<WeekdayEntity>,
        lessons: List<LessonEntity>,
        holidays: List<HolidayEntity>,
        overrides: List<DateOverrideEntity>,
        meta: ScheduleMetaEntity?,
        bells: List<BellTimeEntity>,
        teachers: List<TeacherEntity>,
        homework: List<HomeworkEntity>,
    ): Timetable {
        val bellTimes = bells.mapNotNull { it.toDomain() }
        val teachersBySubject = teacherMap(teachers)
        val lessonsByDay = lessons.groupBy { it.dayOfWeek }
        val daySchedules = DayOfWeek.values().associateWith { dayOfWeek ->
            val weekday = weekdays.firstOrNull { it.dayOfWeek == dayOfWeek.value }
            DaySchedule(
                dayOfWeek = dayOfWeek,
                isDayOff = weekday?.isDayOff ?: true,
                lessons = lessonsByDay[dayOfWeek.value].orEmpty()
                    .map { it.toDomain(bellTimes, teachersBySubject, dayOfWeek.value) },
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
                    .map { it.toDomain(bellTimes, teachersBySubject, date.dayOfWeek.value) },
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
                ?: timeProvider.today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
            bellTimes = bellTimes
                .sortedWith(compareBy({ it.shift.ordinal }, { it.number }, { it.dayOfWeek })),
            profileId = profileId,
            homework = homework.map { it.toDomain() },
        )
    }

    private suspend fun activeProfileId(): String {
        val meta = dao.getMeta()
        val id = meta?.activeProfileId?.takeIf { it.isNotBlank() } ?: DEFAULT_PROFILE_ID
        return if (dao.getProfiles().any { it.id == id }) {
            id
        } else {
            dao.getProfiles().firstOrNull()?.id ?: DEFAULT_PROFILE_ID
        }
    }

    private suspend fun resolveProfileId(requested: String?): String? {
        if (requested.isNullOrBlank()) return activeProfileId()
        return requested.takeIf { id -> dao.getProfiles().any { it.id == id } }
    }

    private fun defaultWeekdays(profileId: String): List<WeekdayEntity> = DayOfWeek.values().map { day ->
        WeekdayEntity(
            profileId = profileId,
            dayOfWeek = day.value,
            isDayOff = day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY,
        )
    }

    private fun defaultMeta(): ScheduleMetaEntity = ScheduleMetaEntity(
        weekAAnchorEpochDay = timeProvider.today()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .toEpochDay(),
        activeProfileId = DEFAULT_PROFILE_ID,
    )

    private fun defaultBellTimes(profileId: String, shift: Shift): List<BellTimeEntity> {
        val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
        var minute = base
        return (1..7).map { number ->
            val start = minute.coerceIn(0, 23 * 60 + 15)
            val end = (start + 45).coerceAtMost(1440)
            val entity = BellTimeEntity(profileId, shift.name, number, start, end)
            minute += 55
            entity
        }
    }

    private fun defaultBellEntity(profileId: String, shift: Shift, number: Int): BellTimeEntity {
        val base = if (shift == Shift.FIRST) 8 * 60 else 14 * 60
        val start = (base + (number - 1) * 55).coerceIn(0, 23 * 60 + 15)
        return BellTimeEntity(
            profileId = profileId,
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

    private fun buildDefaultLessons(profileId: String): List<LessonEntity> {
        val bells = defaultBellTimes(profileId, Shift.FIRST)
        return buildList {
            DayOfWeek.values()
                .filter { it != DayOfWeek.SATURDAY && it != DayOfWeek.SUNDAY }
                .forEach { day ->
                    bells.forEach { bell ->
                        add(
                            LessonEntity(
                                id = UUID.randomUUID().toString(),
                                profileId = profileId,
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

    private fun toTemplate(
        entity: TemplateEntity,
        bells: List<BellTime>,
        teachers: Map<String, Teacher>,
    ): DayTemplate =
        DayTemplate(
            id = entity.id,
            name = entity.name,
            isDayOff = entity.isDayOff,
            lessons = ScheduleCodec.decodeLessons(entity.lessonsJson)
                .map { it.toDomain(bells, teachers, null) },
            createdAtEpochMillis = entity.createdAtEpochMillis,
        )

    private fun String.appendCsv(value: String): String =
        (split(',').filter(String::isNotBlank) + value).distinct().joinToString(",")

    private fun teacherMap(entities: List<TeacherEntity>): Map<String, Teacher> =
        entities.associate { it.subject.trim().lowercase() to it.toDomain() }

    private fun ScheduleProfileEntity.toDomain(): ScheduleProfile =
        ScheduleProfile(id = id, name = name, colorArgb = colorArgb, sortOrder = sortOrder)

    private fun TeacherEntity.toDomain(): Teacher =
        Teacher(subject = subject, name = name, contact = contact, room = room)

    private fun HomeworkEntity.toDomain(): Homework = Homework(
        id = id,
        date = LocalDate.ofEpochDay(dateEpochDay),
        lessonNumber = lessonNumber,
        subject = subject,
        title = title,
        dueDate = LocalDate.ofEpochDay(dueEpochDay),
        done = done,
        kind = runCatching { HomeworkKind.valueOf(kind) }.getOrDefault(HomeworkKind.TASK),
    )

    private fun NoteEntity.toDomain(): LessonNote = LessonNote(
        id = id,
        date = LocalDate.ofEpochDay(dateEpochDay),
        subject = subject,
        text = text,
        updatedAtEpochMillis = updatedAtEpochMillis,
    )

    private fun BellTimeEntity.toDomain(): BellTime? {
        val shift = runCatching { Shift.valueOf(shift) }.getOrNull() ?: return null
        val bell = BellTime(number, startMinute, endMinute, shift, dayOfWeek)
        return bell.takeIf { it.isValid }
    }

    private fun BellTime.toEntity(profileId: String): BellTimeEntity =
        BellTimeEntity(profileId, shift.name, number, startMinute, endMinute, dayOfWeek)

    private fun Lesson.toEntity(profileId: String, day: DayOfWeek): LessonEntity = LessonEntity(
        id = id,
        profileId = profileId,
        dayOfWeek = day.value,
        number = number,
        title = title,
        room = room,
        shift = shift.name,
        parity = parity.name,
    )

    private fun resolve(
        content: Lesson,
        bells: List<BellTime>,
        dayOfWeek: Int?,
    ): Lesson {
        val bell = resolveBellTime(bells, content.shift, content.number, dayOfWeek)
            ?: BellTime(content.number, 8 * 60, 8 * 60 + 45, content.shift)
        return content.copy(
            startMinute = bell.startMinute,
            endMinute = bell.endMinute,
        )
    }

    private fun LessonEntity.toDomain(
        bells: List<BellTime>,
        teachers: Map<String, Teacher>,
        dayOfWeek: Int?,
    ): Lesson {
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
            dayOfWeek,
        ).withTeacher(teachers)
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

    private fun LessonEntity.toDto(
        bells: List<BellTime>,
        teachers: Map<String, Teacher>,
        dayOfWeek: Int?,
    ): LessonDto = toDomain(bells, teachers, dayOfWeek).toDto()

    private fun LessonDto.toDomain(
        bells: List<BellTime>,
        teachers: Map<String, Teacher>,
        dayOfWeek: Int?,
    ): Lesson {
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
            dayOfWeek,
        ).withTeacher(teachers)
    }

    private fun Lesson.withTeacher(teachers: Map<String, Teacher>): Lesson {
        val teacher = teachers[title.trim().lowercase()] ?: return this
        return copy(
            room = room.ifBlank { teacher.room },
            teacherName = teacher.name,
            teacherContact = teacher.contact,
        )
    }

    private fun LessonDto.toEntity(profileId: String, day: DayOfWeek): LessonEntity = LessonEntity(
        id = id,
        profileId = profileId,
        dayOfWeek = day.value,
        number = number,
        title = title,
        room = room,
        shift = shift,
        parity = parity,
    )

    private fun DateOverride.toEntity(profileId: String): DateOverrideEntity = DateOverrideEntity(
        profileId = profileId,
        dateEpochDay = date.toEpochDay(),
        kind = kind.name,
        note = note,
        canceledLessonIds = canceledLessonIds.joinToString(","),
        customLessonsJson = ScheduleCodec.encodeLessons(lessons.map { it.toDto() }),
    )
}
