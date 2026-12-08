package ru.sonnyritm.app.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.data.local.SleepDatabase

@RunWith(AndroidJUnit4::class)
class SleepDatabaseMigrationTest {
    private val databaseName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SleepDatabase::class.java,
    )

    @Test
    fun migrate2To3KeepsExistingNightAndAddsStageColumns() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 2)
        old.execSQL(
            "INSERT INTO sleep_nights " +
                "(nightDate, bedTime, wakeTime, lastActivity, inactivityMinutes, estimatedSleepMinutes, " +
                "awakenings, confidence, source, note) VALUES " +
                "('2026-12-02', 1000, 2000, NULL, 300, 280, 1, 'MEDIUM', 'AUTO', 'old record')"
        )
        old.execSQL(
            "INSERT INTO sleep_intervals (nightId, start, end) VALUES (1, 1000, 1500)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            3,
            true,
            SleepDatabase.MIGRATION_2_3,
        )
        migrated.query(
            "SELECT nightDate, estimatedSleepMinutes, manuallyEdited, deepSleepMinutes, note " +
                "FROM sleep_nights WHERE id = 1"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("2026-12-02", cursor.getString(0))
            assertEquals(280, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
            assertTrue(cursor.isNull(3))
            assertEquals("old record", cursor.getString(4))
        }
        migrated.query("SELECT COUNT(*) FROM sleep_intervals").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrate3To4AddsRestoreJournalWithoutTouchingNights() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 3)
        old.execSQL(
            "INSERT INTO sleep_nights " +
                "(nightDate, bedTime, wakeTime, lastActivity, inactivityMinutes, estimatedSleepMinutes, " +
                "awakenings, confidence, source, note, deepSleepMinutes, remSleepMinutes, " +
                "lightSleepMinutes, manuallyEdited) VALUES " +
                "('2026-12-03', 1000, 2000, NULL, 300, 280, 1, 'MEDIUM', 'AUTO', 'kept', " +
                "NULL, NULL, NULL, 0)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            4,
            true,
            SleepDatabase.MIGRATION_3_4,
        )
        migrated.query("SELECT COUNT(*) FROM sleep_nights WHERE note = 'kept'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.query("SELECT COUNT(*) FROM backup_restore_journal").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrate4To5AddsScheduleRevisionWithoutTouchingAlarms() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 4)
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, repeatWeekly, snoozeMinutes, lastTriggered) " +
                "VALUES (7, 30, 'Подъём', 1, 'dawn_light', 0.8, 1, 10, 1, 1, 10, NULL)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            5,
            true,
            SleepDatabase.MIGRATION_4_5,
        )
        migrated.query("SELECT hour, minute, scheduleRevision FROM alarms").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7, cursor.getInt(0))
            assertEquals(30, cursor.getInt(1))
            assertEquals(0, cursor.getInt(2))
        }
        migrated.close()
    }

    @Test
    fun migrate5To6AddsLouderWithoutChangingExistingAlarm() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 5)
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision) " +
                "VALUES (7, 30, 'Подъём', 1, 'soft_rain', 0.8, 1, 10, 1, 1, 10, NULL, 4)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            6,
            true,
            SleepDatabase.MIGRATION_5_6,
        )
        migrated.query("SELECT hour, minute, soundKey, volume, louder, scheduleRevision FROM alarms").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7, cursor.getInt(0))
            assertEquals(30, cursor.getInt(1))
            assertEquals("soft_rain", cursor.getString(2))
            assertEquals(0.8f, cursor.getFloat(3), 0.0001f)
            assertEquals(0, cursor.getInt(4))
            assertEquals(4, cursor.getInt(5))
        }
        migrated.close()
    }

    @Test
    fun migrate6To7AddsFallbackSoundKeyAndKeepsEveryOldField() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 6)
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, " +
                "enabled, repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision, louder) " +
                "VALUES (6, 45, 'Ранний подъём', 31, 'user:content://media/audio/42', 0.65, 0, 20, 1, 0, 5, 1700000000000, 7, 1)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            7,
            true,
            SleepDatabase.MIGRATION_6_7,
        )
        migrated.query(
            "SELECT hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, " +
                "repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision, louder, fallbackSoundKey " +
                "FROM alarms"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(6, cursor.getInt(0))
            assertEquals(45, cursor.getInt(1))
            assertEquals("Ранний подъём", cursor.getString(2))
            assertEquals(31, cursor.getInt(3))
            assertEquals("user:content://media/audio/42", cursor.getString(4))
            assertEquals(0.65f, cursor.getFloat(5), 0.0001f)
            assertEquals(0, cursor.getInt(6))
            assertEquals(20, cursor.getInt(7))
            assertEquals(1, cursor.getInt(8))
            assertEquals(0, cursor.getInt(9))
            assertEquals(5, cursor.getInt(10))
            assertEquals(1700000000000L, cursor.getLong(11))
            assertEquals(7, cursor.getInt(12))
            assertEquals(1, cursor.getInt(13))
            // A v1.4.4 alarm had no reserve melody: it must default to «Рассвет».
            assertEquals("dawn_light", cursor.getString(14))
        }
        migrated.query("SELECT COUNT(*) FROM alarms").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrate6To7KeepsMultipleAlarmsAndLeavesOtherTablesAlone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 6)
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision, louder) " +
                "VALUES (7, 0, 'A', 1, 'dawn_light', 0.8, 1, 10, 1, 1, 10, NULL, 0, 0)"
        )
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision, louder) " +
                "VALUES (8, 30, 'B', 2, 'soft_rain', 0.5, 1, 15, 0, 1, 10, NULL, 2, 1)"
        )
        old.execSQL(
            "INSERT INTO sleep_nights " +
                "(nightDate, bedTime, wakeTime, lastActivity, inactivityMinutes, estimatedSleepMinutes, " +
                "awakenings, confidence, source, note, deepSleepMinutes, remSleepMinutes, " +
                "lightSleepMinutes, manuallyEdited) VALUES " +
                "('2026-12-03', 1000, 2000, NULL, 300, 280, 1, 'MEDIUM', 'AUTO', 'kept', " +
                "NULL, NULL, NULL, 0)"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            7,
            true,
            SleepDatabase.MIGRATION_6_7,
        )
        migrated.query("SELECT label, fallbackSoundKey FROM alarms ORDER BY id").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("A", cursor.getString(0))
            assertEquals("dawn_light", cursor.getString(1))
            assertTrue(cursor.moveToNext())
            assertEquals("B", cursor.getString(0))
            assertEquals("dawn_light", cursor.getString(1))
            assertFalse(cursor.moveToNext())
        }
        migrated.query("SELECT COUNT(*) FROM sleep_nights WHERE note = 'kept'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        migrated.close()
    }

    @Test
    fun migrate7To8AddsAlarmFireJournalWithoutTouchingAlarms() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(databaseName)

        val old = helper.createDatabase(databaseName, 7)
        old.execSQL(
            "INSERT INTO alarms (hour, minute, label, daysMask, soundKey, volume, gradual, windowMinutes, enabled, repeatWeekly, snoozeMinutes, lastTriggered, scheduleRevision, louder, fallbackSoundKey) " +
                "VALUES (7, 30, 'Подъём', 1, 'dawn_light', 0.8, 1, 10, 1, 1, 10, NULL, 0, 0, 'dawn_light')"
        )
        old.close()

        val migrated = helper.runMigrationsAndValidate(
            databaseName,
            8,
            true,
            SleepDatabase.MIGRATION_7_8,
        )
        migrated.query("SELECT hour, minute, label FROM alarms").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7, cursor.getInt(0))
            assertEquals(30, cursor.getInt(1))
            assertEquals("Подъём", cursor.getString(2))
        }
        migrated.query("SELECT COUNT(*) FROM alarm_fire_events").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        migrated.close()
    }
}
