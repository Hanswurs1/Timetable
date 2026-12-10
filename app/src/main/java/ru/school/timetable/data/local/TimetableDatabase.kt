package ru.school.timetable.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WeekdayEntity::class,
        LessonEntity::class,
        BellTimeEntity::class,
        HolidayEntity::class,
        DateOverrideEntity::class,
        TemplateEntity::class,
        ScheduleMetaEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class TimetableDatabase : RoomDatabase() {
    abstract fun timetableDao(): TimetableDao

    companion object {
        /**
         * Старые версии хранили время в каждом уроке. При переходе на схему 2
         * время выносится в bell_times: для каждой пары «смена + номер» выбираем
         * самый частый вариант. Уроки сохраняют только предмет, кабинет и номер.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bell_times` (" +
                        "`shift` TEXT NOT NULL, " +
                        "`number` INTEGER NOT NULL, " +
                        "`startMinute` INTEGER NOT NULL, " +
                        "`endMinute` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`shift`, `number`))",
                )

                val variants = linkedMapOf<Pair<String, Int>, MutableMap<Pair<Int, Int>, Int>>()
                db.query(
                    "SELECT shift, number, startMinute, endMinute FROM lessons",
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0) to cursor.getInt(1)
                        val time = cursor.getInt(2) to cursor.getInt(3)
                        val counts = variants.getOrPut(key) { mutableMapOf() }
                        counts[time] = (counts[time] ?: 0) + 1
                    }
                }
                variants.forEach { (key, counts) ->
                    val best = counts.maxByOrNull { it.value }?.key ?: return@forEach
                    db.execSQL(
                        "INSERT OR REPLACE INTO `bell_times` " +
                            "(`shift`, `number`, `startMinute`, `endMinute`) VALUES (?, ?, ?, ?)",
                        arrayOf(key.first, key.second, best.first, best.second),
                    )
                }

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lessons_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`dayOfWeek` INTEGER NOT NULL, " +
                        "`number` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`room` TEXT NOT NULL, " +
                        "`shift` TEXT NOT NULL, " +
                        "`parity` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO `lessons_new` " +
                        "(`id`, `dayOfWeek`, `number`, `title`, `room`, `shift`, `parity`) " +
                        "SELECT `id`, `dayOfWeek`, `number`, `title`, `room`, `shift`, `parity` " +
                        "FROM `lessons`",
                )
                db.execSQL("DROP TABLE `lessons`")
                db.execSQL("ALTER TABLE `lessons_new` RENAME TO `lessons`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_lessons_dayOfWeek` " +
                        "ON `lessons` (`dayOfWeek`)",
                )
            }
        }

        fun create(context: Context): TimetableDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TimetableDatabase::class.java,
                "timetable.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
