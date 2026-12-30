package ru.school.timetable.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ScheduleProfileEntity::class,
        WeekdayEntity::class,
        LessonEntity::class,
        BellTimeEntity::class,
        HolidayEntity::class,
        DateOverrideEntity::class,
        TemplateEntity::class,
        ScheduleMetaEntity::class,
        HomeworkEntity::class,
        NoteEntity::class,
        TeacherEntity::class,
        WeekTemplateEntity::class,
    ],
    version = 6,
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
                        arrayOf<Any>(key.first, key.second, best.first, best.second),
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

        /**
         * Схема 3 добавляет несколько расписаний и новые сущности: домашние
         * задания, заметки и словарь преподавателей. Все существующие данные
         * переносятся в расписание «Школа» без потерь.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schedule_profiles` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`colorArgb` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `schedule_profiles` " +
                        "(`id`, `name`, `colorArgb`, `sortOrder`) " +
                        "VALUES ('main', 'Школа', -13739009, 0)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lessons_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, " +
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
                        "(`id`, `profileId`, `dayOfWeek`, `number`, `title`, `room`, `shift`, `parity`) " +
                        "SELECT `id`, 'main', `dayOfWeek`, `number`, `title`, `room`, `shift`, `parity` " +
                        "FROM `lessons`",
                )
                db.execSQL("DROP TABLE `lessons`")
                db.execSQL("ALTER TABLE `lessons_new` RENAME TO `lessons`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_lessons_profileId_dayOfWeek` " +
                        "ON `lessons` (`profileId`, `dayOfWeek`)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `weekdays_new` (" +
                        "`profileId` TEXT NOT NULL, " +
                        "`dayOfWeek` INTEGER NOT NULL, " +
                        "`isDayOff` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `dayOfWeek`))",
                )
                db.execSQL(
                    "INSERT INTO `weekdays_new` (`profileId`, `dayOfWeek`, `isDayOff`) " +
                        "SELECT 'main', `dayOfWeek`, `isDayOff` FROM `weekdays`",
                )
                db.execSQL("DROP TABLE `weekdays`")
                db.execSQL("ALTER TABLE `weekdays_new` RENAME TO `weekdays`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bell_times_new` (" +
                        "`profileId` TEXT NOT NULL, " +
                        "`shift` TEXT NOT NULL, " +
                        "`number` INTEGER NOT NULL, " +
                        "`startMinute` INTEGER NOT NULL, " +
                        "`endMinute` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `shift`, `number`))",
                )
                db.execSQL(
                    "INSERT INTO `bell_times_new` " +
                        "(`profileId`, `shift`, `number`, `startMinute`, `endMinute`) " +
                        "SELECT 'main', `shift`, `number`, `startMinute`, `endMinute` FROM `bell_times`",
                )
                db.execSQL("DROP TABLE `bell_times`")
                db.execSQL("ALTER TABLE `bell_times_new` RENAME TO `bell_times`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `holidays_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`startEpochDay` INTEGER NOT NULL, " +
                        "`endEpochDay` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO `holidays_new` " +
                        "(`id`, `profileId`, `title`, `startEpochDay`, `endEpochDay`) " +
                        "SELECT `id`, 'main', `title`, `startEpochDay`, `endEpochDay` FROM `holidays`",
                )
                db.execSQL("DROP TABLE `holidays`")
                db.execSQL("ALTER TABLE `holidays_new` RENAME TO `holidays`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `date_overrides_new` (" +
                        "`profileId` TEXT NOT NULL, " +
                        "`dateEpochDay` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, " +
                        "`canceledLessonIds` TEXT NOT NULL, " +
                        "`customLessonsJson` TEXT NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `dateEpochDay`))",
                )
                db.execSQL(
                    "INSERT INTO `date_overrides_new` " +
                        "(`profileId`, `dateEpochDay`, `kind`, `note`, `canceledLessonIds`, `customLessonsJson`) " +
                        "SELECT 'main', `dateEpochDay`, `kind`, `note`, `canceledLessonIds`, `customLessonsJson` " +
                        "FROM `date_overrides`",
                )
                db.execSQL("DROP TABLE `date_overrides`")
                db.execSQL("ALTER TABLE `date_overrides_new` RENAME TO `date_overrides`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `templates_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`isDayOff` INTEGER NOT NULL, " +
                        "`lessonsJson` TEXT NOT NULL, " +
                        "`createdAtEpochMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO `templates_new` " +
                        "(`id`, `profileId`, `name`, `isDayOff`, `lessonsJson`, `createdAtEpochMillis`) " +
                        "SELECT `id`, 'main', `name`, `isDayOff`, `lessonsJson`, `createdAtEpochMillis` FROM `templates`",
                )
                db.execSQL("DROP TABLE `templates`")
                db.execSQL("ALTER TABLE `templates_new` RENAME TO `templates`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schedule_meta_new` (" +
                        "`id` INTEGER NOT NULL, " +
                        "`activeShift` TEXT NOT NULL, " +
                        "`alternatingWeeksEnabled` INTEGER NOT NULL, " +
                        "`weekAAnchorEpochDay` INTEGER NOT NULL, " +
                        "`activeProfileId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "INSERT INTO `schedule_meta_new` " +
                        "(`id`, `activeShift`, `alternatingWeeksEnabled`, `weekAAnchorEpochDay`, `activeProfileId`) " +
                        "SELECT `id`, `activeShift`, `alternatingWeeksEnabled`, `weekAAnchorEpochDay`, 'main' " +
                        "FROM `schedule_meta`",
                )
                db.execSQL("DROP TABLE `schedule_meta`")
                db.execSQL("ALTER TABLE `schedule_meta_new` RENAME TO `schedule_meta`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `homework` (" +
                        "`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, " +
                        "`dateEpochDay` INTEGER NOT NULL, " +
                        "`lessonNumber` INTEGER NOT NULL, " +
                        "`subject` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`dueEpochDay` INTEGER NOT NULL, " +
                        "`done` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`createdAtEpochMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_homework_profileId_dueEpochDay` " +
                        "ON `homework` (`profileId`, `dueEpochDay`)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notes` (" +
                        "`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, " +
                        "`dateEpochDay` INTEGER NOT NULL, " +
                        "`subject` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, " +
                        "`createdAtEpochMillis` INTEGER NOT NULL, " +
                        "`updatedAtEpochMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_profileId_dateEpochDay` " +
                        "ON `notes` (`profileId`, `dateEpochDay`)",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `teachers` (" +
                        "`profileId` TEXT NOT NULL, " +
                        "`subject` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`contact` TEXT NOT NULL, " +
                        "`room` TEXT NOT NULL, " +
                        "`updatedAtEpochMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `subject`))",
                )
            }
        }

        /**
         * Схема 4 добавляет день недели к звонкам. Старые записи становятся
         * общими для всех дней (dayOfWeek = -1), поэтому существующее время
         * звонков сохраняется без изменений.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bell_times_new` (" +
                        "`profileId` TEXT NOT NULL, " +
                        "`shift` TEXT NOT NULL, " +
                        "`number` INTEGER NOT NULL, " +
                        "`startMinute` INTEGER NOT NULL, " +
                        "`endMinute` INTEGER NOT NULL, " +
                        "`dayOfWeek` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `shift`, `number`, `dayOfWeek`))",
                )
                db.execSQL(
                    "INSERT INTO `bell_times_new` " +
                        "(`profileId`, `shift`, `number`, `startMinute`, `endMinute`, `dayOfWeek`) " +
                        "SELECT `profileId`, `shift`, `number`, `startMinute`, `endMinute`, -1 " +
                        "FROM `bell_times`",
                )
                db.execSQL("DROP TABLE `bell_times`")
                db.execSQL("ALTER TABLE `bell_times_new` RENAME TO `bell_times`")
            }
        }

        /**
         * Схема 5 добавляет шаблоны недель — снимки уроков/звонков/выходных
         * для быстрой смены расписания. Таблица новая, существующие данные
         * не затрагиваются.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `week_templates` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`createdAtEpochMillis` INTEGER NOT NULL, " +
                        "`payloadJson` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /**
         * Схема 6 добавляет каникулам область применения. Старые записи уже
         * привязаны к профилю (profileId) и остаются per-schedule: новая
         * колонка получает значение по умолчанию 0 («только активное»), поэтому
         * видимое поведение и старые данные не меняются.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `holidays` ADD COLUMN `applyToAll` INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        fun create(context: Context): TimetableDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TimetableDatabase::class.java,
                "timetable.db",
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                )
                .build()
    }
}
