package ru.school.timetable.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Инструментальные проверки Room-миграций 1→6: каждая ступень сверяется с
 * экспортированной схемой, а полный переход 1→6 сохраняет пользовательские
 * данные и добавляет новые таблицы. Запускается только на устройстве/эмуляторе
 * (`connectedDebugAndroidTest`); в CI без устройства компилируется, но не
 * исполняется.
 */
@RunWith(AndroidJUnit4::class)
class TimetableMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        TimetableDatabase::class.java,
    )

    private val allMigrations = arrayOf(
        TimetableDatabase.MIGRATION_1_2,
        TimetableDatabase.MIGRATION_2_3,
        TimetableDatabase.MIGRATION_3_4,
        TimetableDatabase.MIGRATION_4_5,
        TimetableDatabase.MIGRATION_5_6,
    )

    @Test
    fun everyMigrationStepMatchesExportedSchema() {
        helper.createDatabase("migration-step-1-2.db", 1).close()
        helper.runMigrationsAndValidate(
            "migration-step-1-2.db",
            2,
            true,
            TimetableDatabase.MIGRATION_1_2,
        ).close()

        helper.createDatabase("migration-step-2-3.db", 2).close()
        helper.runMigrationsAndValidate(
            "migration-step-2-3.db",
            3,
            true,
            TimetableDatabase.MIGRATION_2_3,
        ).close()

        helper.createDatabase("migration-step-3-4.db", 3).close()
        helper.runMigrationsAndValidate(
            "migration-step-3-4.db",
            4,
            true,
            TimetableDatabase.MIGRATION_3_4,
        ).close()

        helper.createDatabase("migration-step-4-5.db", 4).close()
        helper.runMigrationsAndValidate(
            "migration-step-4-5.db",
            5,
            true,
            TimetableDatabase.MIGRATION_4_5,
        ).close()

        helper.createDatabase("migration-step-5-6.db", 5).close()
        helper.runMigrationsAndValidate(
            "migration-step-5-6.db",
            6,
            true,
            TimetableDatabase.MIGRATION_5_6,
        ).close()
    }

    @Test
    fun migration1To6PreservesLegacyDataAndCreatesNewTables() {
        val dbName = "migration-1-to-6.db"
        helper.createDatabase(dbName, 1).apply {
            insertV1Fixtures()
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 6, true, *allMigrations)

        db.assertQuery(
            sql = "SELECT profileId, title, room FROM lessons WHERE id = 'l1'",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals("Math", cursor.getString(1))
            assertEquals("204", cursor.getString(2))
        }

        db.assertQuery(
            sql = "SELECT profileId, dayOfWeek, startMinute, endMinute FROM bell_times " +
                "WHERE shift = 'FIRST' AND number = 1",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals(-1, cursor.getInt(1))
            assertEquals(480, cursor.getInt(2))
            assertEquals(525, cursor.getInt(3))
        }

        db.assertQuery(
            sql = "SELECT profileId, isDayOff FROM weekdays WHERE dayOfWeek = 6",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals(1, cursor.getInt(1))
        }

        db.assertQuery(
            sql = "SELECT profileId, title, applyToAll FROM holidays WHERE id = 'h1'",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals("Holiday", cursor.getString(1))
            assertEquals(0, cursor.getInt(2))
        }

        db.assertQuery(
            sql = "SELECT profileId, kind FROM date_overrides WHERE dateEpochDay = 20794",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals("DAY_OFF", cursor.getString(1))
        }

        db.assertQuery(
            sql = "SELECT profileId, name FROM templates WHERE id = 't1'",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertEquals("Template", cursor.getString(1))
        }

        db.assertQuery(
            sql = "SELECT activeProfileId FROM schedule_meta WHERE id = 1",
        ) { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
        }

        db.assertQuery("SELECT id FROM schedule_profiles") { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("main", cursor.getString(0))
            assertTrue(!cursor.moveToNext())
        }

        // Таблицы, добавленные в схемах 3 и 5, созданы и пусты.
        listOf("homework", "notes", "teachers", "week_templates").forEach { table ->
            db.assertQuery("SELECT COUNT(*) FROM $table") { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
        db.close()
    }

    private fun SupportSQLiteDatabase.insertV1Fixtures() {
        execSQL(
            "INSERT INTO schedule_meta " +
                "(id, activeShift, alternatingWeeksEnabled, weekAAnchorEpochDay) " +
                "VALUES (1, 'FIRST', 0, 20794)",
        )
        execSQL("INSERT INTO weekdays (dayOfWeek, isDayOff) VALUES (1, 0)")
        execSQL("INSERT INTO weekdays (dayOfWeek, isDayOff) VALUES (6, 1)")
        execSQL(
            "INSERT INTO lessons " +
                "(id, dayOfWeek, number, title, room, startMinute, endMinute, shift, parity) " +
                "VALUES ('l1', 1, 1, 'Math', '204', 480, 525, 'FIRST', 'EVERY')",
        )
        execSQL(
            "INSERT INTO lessons " +
                "(id, dayOfWeek, number, title, room, startMinute, endMinute, shift, parity) " +
                "VALUES ('l2', 2, 1, 'Physics', '310', 480, 525, 'FIRST', 'EVERY')",
        )
        execSQL(
            "INSERT INTO holidays (id, title, startEpochDay, endEpochDay) " +
                "VALUES ('h1', 'Holiday', 20794, 20796)",
        )
        execSQL(
            "INSERT INTO date_overrides " +
                "(dateEpochDay, kind, note, canceledLessonIds, customLessonsJson) " +
                "VALUES (20794, 'DAY_OFF', '', '', '[]')",
        )
        execSQL(
            "INSERT INTO templates " +
                "(id, name, isDayOff, lessonsJson, createdAtEpochMillis) " +
                "VALUES ('t1', 'Template', 0, '[]', 1000)",
        )
    }

    private fun SupportSQLiteDatabase.assertQuery(
        sql: String,
        block: (android.database.Cursor) -> Unit,
    ) {
        query(sql).use(block)
    }
}
