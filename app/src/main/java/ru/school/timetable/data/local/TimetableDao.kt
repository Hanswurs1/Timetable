package ru.school.timetable.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {
    @Query("SELECT * FROM weekdays ORDER BY dayOfWeek")
    fun observeWeekdays(): Flow<List<WeekdayEntity>>

    @Query("SELECT * FROM lessons ORDER BY dayOfWeek, number")
    fun observeLessons(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM bell_times ORDER BY shift, number")
    fun observeBellTimes(): Flow<List<BellTimeEntity>>

    @Query("SELECT * FROM holidays ORDER BY startEpochDay")
    fun observeHolidays(): Flow<List<HolidayEntity>>

    @Query("SELECT * FROM date_overrides ORDER BY dateEpochDay")
    fun observeOverrides(): Flow<List<DateOverrideEntity>>

    @Query("SELECT * FROM templates ORDER BY createdAtEpochMillis DESC")
    fun observeTemplates(): Flow<List<TemplateEntity>>

    @Query("SELECT * FROM schedule_meta WHERE id = 1")
    fun observeMeta(): Flow<ScheduleMetaEntity?>

    @Query("SELECT * FROM weekdays ORDER BY dayOfWeek")
    suspend fun getWeekdays(): List<WeekdayEntity>

    @Query("SELECT * FROM lessons ORDER BY dayOfWeek, number")
    suspend fun getLessons(): List<LessonEntity>

    @Query("SELECT * FROM bell_times ORDER BY shift, number")
    suspend fun getBellTimes(): List<BellTimeEntity>

    @Query("SELECT * FROM holidays ORDER BY startEpochDay")
    suspend fun getHolidays(): List<HolidayEntity>

    @Query("SELECT * FROM date_overrides ORDER BY dateEpochDay")
    suspend fun getOverrides(): List<DateOverrideEntity>

    @Query("SELECT * FROM templates ORDER BY createdAtEpochMillis DESC")
    suspend fun getTemplates(): List<TemplateEntity>

    @Query("SELECT * FROM schedule_meta WHERE id = 1")
    suspend fun getMeta(): ScheduleMetaEntity?

    @Query("SELECT * FROM lessons WHERE dayOfWeek = :dayOfWeek ORDER BY number")
    suspend fun getLessonsForDay(dayOfWeek: Int): List<LessonEntity>

    @Query("SELECT COUNT(*) FROM lessons WHERE shift = :shift AND number = :number")
    suspend fun countLessonsUsingBell(shift: String, number: Int): Int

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

    @Query("DELETE FROM bell_times WHERE shift = :shift AND number = :number")
    suspend fun deleteBellTime(shift: String, number: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeta(entity: ScheduleMetaEntity)

    @Query("DELETE FROM lessons WHERE id = :id")
    suspend fun deleteLesson(id: String)

    @Query("DELETE FROM lessons WHERE dayOfWeek = :dayOfWeek")
    suspend fun deleteLessonsForDay(dayOfWeek: Int)

    @Query("DELETE FROM lessons WHERE dayOfWeek = :dayOfWeek AND shift = :shift")
    suspend fun deleteLessonsForDayAndShift(dayOfWeek: Int, shift: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHoliday(entity: HolidayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHolidays(entities: List<HolidayEntity>)

    @Query("DELETE FROM holidays WHERE id = :id")
    suspend fun deleteHoliday(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverride(entity: DateOverrideEntity)

    @Query("DELETE FROM date_overrides WHERE dateEpochDay = :epochDay")
    suspend fun deleteOverride(epochDay: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(entity: TemplateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplates(entities: List<TemplateEntity>)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun deleteTemplate(id: String)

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

    @Query("DELETE FROM schedule_meta")
    suspend fun clearMeta()
}
