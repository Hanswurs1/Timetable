package ru.school.timetable.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {

    @Query("SELECT * FROM schedule_profiles ORDER BY sortOrder, name")
    fun observeProfiles(): Flow<List<ScheduleProfileEntity>>

    @Query("SELECT * FROM schedule_meta WHERE id = 1")
    fun observeMeta(): Flow<ScheduleMetaEntity?>

    @Query("SELECT * FROM weekdays WHERE profileId = :profileId ORDER BY dayOfWeek")
    fun observeWeekdays(profileId: String): Flow<List<WeekdayEntity>>

    @Query("SELECT * FROM lessons WHERE profileId = :profileId ORDER BY dayOfWeek, number")
    fun observeLessons(profileId: String): Flow<List<LessonEntity>>

    @Query("SELECT * FROM bell_times WHERE profileId = :profileId ORDER BY shift, number, dayOfWeek")
    fun observeBellTimes(profileId: String): Flow<List<BellTimeEntity>>

    @Query("SELECT * FROM holidays WHERE profileId = :profileId OR applyToAll = 1 ORDER BY startEpochDay")
    fun observeHolidays(profileId: String): Flow<List<HolidayEntity>>

    @Query("SELECT * FROM date_overrides WHERE profileId = :profileId ORDER BY dateEpochDay")
    fun observeOverrides(profileId: String): Flow<List<DateOverrideEntity>>

    @Query("SELECT * FROM templates WHERE profileId = :profileId ORDER BY createdAtEpochMillis DESC")
    fun observeTemplates(profileId: String): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM week_templates ORDER BY createdAtEpochMillis DESC")
    fun observeWeekTemplates(): Flow<List<WeekTemplateEntity>>

    @Query("SELECT * FROM teachers WHERE profileId = :profileId ORDER BY subject")
    fun observeTeachers(profileId: String): Flow<List<TeacherEntity>>

    @Query("SELECT * FROM homework WHERE profileId = :profileId ORDER BY dueEpochDay, subject")
    fun observeHomework(profileId: String): Flow<List<HomeworkEntity>>

    @Query("SELECT * FROM notes WHERE profileId = :profileId ORDER BY dateEpochDay DESC, updatedAtEpochMillis DESC")
    fun observeNotes(profileId: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM weekdays ORDER BY profileId, dayOfWeek")
    fun observeAllWeekdays(): Flow<List<WeekdayEntity>>

    @Query("SELECT * FROM lessons ORDER BY profileId, dayOfWeek, number")
    fun observeAllLessons(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM bell_times ORDER BY profileId, shift, number, dayOfWeek")
    fun observeAllBellTimes(): Flow<List<BellTimeEntity>>

    @Query("SELECT * FROM holidays ORDER BY profileId, startEpochDay")
    fun observeAllHolidays(): Flow<List<HolidayEntity>>

    @Query("SELECT * FROM date_overrides ORDER BY profileId, dateEpochDay")
    fun observeAllOverrides(): Flow<List<DateOverrideEntity>>

    @Query("SELECT * FROM teachers ORDER BY profileId, subject")
    fun observeAllTeachers(): Flow<List<TeacherEntity>>

    @Query("SELECT * FROM homework ORDER BY profileId, dueEpochDay")
    fun observeAllHomework(): Flow<List<HomeworkEntity>>

    @Query("SELECT * FROM schedule_profiles ORDER BY sortOrder, name")
    suspend fun getProfiles(): List<ScheduleProfileEntity>

    @Query("SELECT * FROM schedule_meta WHERE id = 1")
    suspend fun getMeta(): ScheduleMetaEntity?

    @Query("SELECT * FROM weekdays WHERE profileId = :profileId ORDER BY dayOfWeek")
    suspend fun getWeekdays(profileId: String): List<WeekdayEntity>

    @Query("SELECT * FROM lessons WHERE profileId = :profileId ORDER BY dayOfWeek, number")
    suspend fun getLessons(profileId: String): List<LessonEntity>

    @Query("SELECT * FROM bell_times WHERE profileId = :profileId ORDER BY shift, number, dayOfWeek")
    suspend fun getBellTimes(profileId: String): List<BellTimeEntity>

    @Query("SELECT * FROM holidays WHERE profileId = :profileId OR applyToAll = 1 ORDER BY startEpochDay")
    suspend fun getHolidays(profileId: String): List<HolidayEntity>

    @Query("SELECT * FROM date_overrides WHERE profileId = :profileId ORDER BY dateEpochDay")
    suspend fun getOverrides(profileId: String): List<DateOverrideEntity>

    @Query("SELECT * FROM templates WHERE profileId = :profileId ORDER BY createdAtEpochMillis DESC")
    suspend fun getTemplates(profileId: String): List<TemplateEntity>

    @Query("SELECT * FROM week_templates WHERE id = :id LIMIT 1")
    suspend fun getWeekTemplate(id: String): WeekTemplateEntity?

    @Query("SELECT * FROM teachers WHERE profileId = :profileId ORDER BY subject")
    suspend fun getTeachers(profileId: String): List<TeacherEntity>

    @Query("SELECT * FROM homework WHERE profileId = :profileId ORDER BY dueEpochDay, subject")
    suspend fun getHomework(profileId: String): List<HomeworkEntity>

    @Query("SELECT * FROM notes WHERE profileId = :profileId ORDER BY dateEpochDay DESC, updatedAtEpochMillis DESC")
    suspend fun getNotes(profileId: String): List<NoteEntity>

    @Query("SELECT * FROM weekdays ORDER BY profileId, dayOfWeek")
    suspend fun getAllWeekdays(): List<WeekdayEntity>

    @Query("SELECT * FROM lessons ORDER BY profileId, dayOfWeek, number")
    suspend fun getAllLessons(): List<LessonEntity>

    @Query("SELECT * FROM bell_times ORDER BY profileId, shift, number, dayOfWeek")
    suspend fun getAllBellTimes(): List<BellTimeEntity>

    @Query("SELECT * FROM holidays ORDER BY profileId, startEpochDay")
    suspend fun getAllHolidays(): List<HolidayEntity>

    @Query("SELECT * FROM date_overrides ORDER BY profileId, dateEpochDay")
    suspend fun getAllOverrides(): List<DateOverrideEntity>

    @Query("SELECT * FROM templates ORDER BY profileId, createdAtEpochMillis DESC")
    suspend fun getAllTemplates(): List<TemplateEntity>

    @Query("SELECT * FROM teachers ORDER BY profileId, subject")
    suspend fun getAllTeachers(): List<TeacherEntity>

    @Query("SELECT * FROM homework ORDER BY profileId, dueEpochDay")
    suspend fun getAllHomework(): List<HomeworkEntity>

    @Query("SELECT * FROM notes ORDER BY profileId, dateEpochDay")
    suspend fun getAllNotes(): List<NoteEntity>

    @Query("SELECT * FROM lessons WHERE id = :id LIMIT 1")
    suspend fun getLesson(id: String): LessonEntity?

    @Query("SELECT * FROM lessons WHERE profileId = :profileId AND dayOfWeek = :dayOfWeek ORDER BY number")
    suspend fun getLessonsForDay(profileId: String, dayOfWeek: Int): List<LessonEntity>

    @Query("SELECT * FROM homework WHERE id = :id LIMIT 1")
    suspend fun getHomeworkById(id: String): HomeworkEntity?

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getNoteById(id: String): NoteEntity?

    @Query("SELECT COUNT(*) FROM lessons WHERE profileId = :profileId AND shift = :shift AND number = :number")
    suspend fun countLessonsUsingBell(profileId: String, shift: String, number: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(entity: ScheduleProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfiles(entities: List<ScheduleProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeekday(entity: WeekdayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeekdays(entities: List<WeekdayEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLesson(entity: LessonEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLessons(entities: List<LessonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBellTime(entity: BellTimeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBellTimes(entities: List<BellTimeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(entity: ScheduleMetaEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHoliday(entity: HolidayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHolidays(entities: List<HolidayEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(entity: DateOverrideEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(entity: TemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplates(entities: List<TemplateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeekTemplate(entity: WeekTemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTeacher(entity: TeacherEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHomework(entity: HomeworkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHomeworkBatch(entities: List<HomeworkEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(entity: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNoteBatch(entities: List<NoteEntity>)

    @Query("DELETE FROM lessons WHERE id = :id")
    suspend fun deleteLesson(id: String)

    @Query("DELETE FROM lessons WHERE id IN (:ids)")
    suspend fun deleteLessons(ids: List<String>)

    @Query("DELETE FROM lessons WHERE profileId = :profileId AND dayOfWeek = :dayOfWeek")
    suspend fun deleteLessonsForDay(profileId: String, dayOfWeek: Int)

    @Query("DELETE FROM lessons WHERE profileId = :profileId AND dayOfWeek = :dayOfWeek AND shift = :shift")
    suspend fun deleteLessonsForDayAndShift(profileId: String, dayOfWeek: Int, shift: String)

    @Query("DELETE FROM bell_times WHERE profileId = :profileId AND shift = :shift AND number = :number AND dayOfWeek = :dayOfWeek")
    suspend fun deleteBellTime(profileId: String, shift: String, number: Int, dayOfWeek: Int)

    @Query("DELETE FROM bell_times WHERE profileId = :profileId AND shift = :shift AND number = :number")
    suspend fun deleteBellTimesForNumber(profileId: String, shift: String, number: Int)

    @Query("DELETE FROM holidays WHERE id = :id")
    suspend fun deleteHoliday(id: String)

    @Query("DELETE FROM date_overrides WHERE profileId = :profileId AND dateEpochDay = :epochDay")
    suspend fun deleteOverride(profileId: String, epochDay: Long)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun deleteTemplate(id: String)

    @Query("DELETE FROM week_templates WHERE id = :id")
    suspend fun deleteWeekTemplate(id: String)

    @Query("DELETE FROM teachers WHERE profileId = :profileId AND subject = :subject")
    suspend fun deleteTeacher(profileId: String, subject: String)

    @Query("DELETE FROM homework WHERE id = :id")
    suspend fun deleteHomework(id: String)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    @Query("DELETE FROM schedule_profiles WHERE id = :id")
    suspend fun deleteProfile(id: String)

    @Query("DELETE FROM weekdays")
    suspend fun clearWeekdays()

    @Query("DELETE FROM lessons")
    suspend fun clearLessons()

    @Query("DELETE FROM bell_times")
    suspend fun clearBellTimes()

    @Query("DELETE FROM holidays")
    suspend fun clearHolidays()

    @Query("DELETE FROM date_overrides")
    suspend fun clearOverrides()

    @Query("DELETE FROM templates")
    suspend fun clearTemplates()

    @Query("DELETE FROM teachers")
    suspend fun clearTeachers()

    @Query("DELETE FROM homework")
    suspend fun clearHomework()

    @Query("DELETE FROM notes")
    suspend fun clearNotes()

    @Query("DELETE FROM schedule_meta")
    suspend fun clearMeta()

    @Query("DELETE FROM schedule_profiles")
    suspend fun clearProfiles()

    @Query("DELETE FROM weekdays WHERE profileId = :profileId")
    suspend fun clearWeekdaysForProfile(profileId: String)

    @Query("DELETE FROM lessons WHERE profileId = :profileId")
    suspend fun clearLessonsForProfile(profileId: String)

    @Query("DELETE FROM bell_times WHERE profileId = :profileId")
    suspend fun clearBellTimesForProfile(profileId: String)

    @Query("DELETE FROM holidays WHERE profileId = :profileId")
    suspend fun clearHolidaysForProfile(profileId: String)

    @Query("DELETE FROM date_overrides WHERE profileId = :profileId")
    suspend fun clearOverridesForProfile(profileId: String)

    @Query("DELETE FROM templates WHERE profileId = :profileId")
    suspend fun clearTemplatesForProfile(profileId: String)

    @Query("DELETE FROM teachers WHERE profileId = :profileId")
    suspend fun clearTeachersForProfile(profileId: String)

    @Query("DELETE FROM homework WHERE profileId = :profileId")
    suspend fun clearHomeworkForProfile(profileId: String)

    @Query("DELETE FROM notes WHERE profileId = :profileId")
    suspend fun clearNotesForProfile(profileId: String)
}
