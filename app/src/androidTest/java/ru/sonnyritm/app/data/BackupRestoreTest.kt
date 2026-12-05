package ru.sonnyritm.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.data.backup.BackupManager
import ru.sonnyritm.app.data.local.AlarmEntity
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.local.SleepIntervalEntity
import ru.sonnyritm.app.data.local.SleepNightEntity
import ru.sonnyritm.app.data.local.WellbeingEntity
import ru.sonnyritm.app.domain.model.UserSettings
import ru.sonnyritm.app.domain.repository.SettingsRepository

@RunWith(AndroidJUnit4::class)
class BackupRestoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "backup-audit-test.db"
    private lateinit var db: SleepDatabase
    private lateinit var settings: FakeSettingsRepository

    @Before
    fun setup() {
        context.deleteDatabase(dbName)
        db = openDatabase()
        settings = FakeSettingsRepository(
            UserSettings(
                displayName = "Исходное имя",
                sleepLatencyMinutes = 15,
                manualSleepStartedAt = 123_456,
            )
        )
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun openDatabase(): SleepDatabase =
        Room.databaseBuilder(context, SleepDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

    private fun manager(database: SleepDatabase = db) = BackupManager(
        context = context,
        database = database,
        settingsRepository = settings,
        appVersion = "1.3.2",
    )

    private fun seedNight(date: String = "2026-12-02") = runBlocking {
        db.sleepDao().saveNight(
            SleepNightEntity(
                nightDate = date,
                bedTime = 1_800_000_000_000,
                wakeTime = 1_800_028_800_000,
                lastActivity = null,
                inactivityMinutes = 480,
                estimatedSleepMinutes = 470,
                awakenings = 1,
                confidence = "MEDIUM",
                source = "HEALTH_CONNECT",
                note = "stages",
                deepSleepMinutes = 90,
                remSleepMinutes = 80,
                lightSleepMinutes = 300,
                manuallyEdited = true,
            ),
            listOf(
                SleepIntervalEntity(0, 0, 1_800_000_000_000, 1_800_010_000_000),
                SleepIntervalEntity(0, 0, 1_800_010_600_000, 1_800_028_800_000),
            ),
        )
        db.alarmDao().insert(
            AlarmEntity(
                hour = 7,
                minute = 30,
                label = "Подъём",
                daysMask = 31,
                soundKey = "dawn_light",
                volume = 0.8f,
                gradual = true,
                windowMinutes = 10,
                enabled = true,
                repeatWeekly = true,
                snoozeMinutes = 10,
                lastTriggered = null,
            )
        )
        db.wellbeingDao().save(WellbeingEntity("2026-12-02", 4, "ok"))
    }

    @Test
    fun backupRoundTripKeepsStagesIntervalsAndManualFlagAfterRestart() = runBlocking {
        seedNight()
        val json = manager().exportJson()

        // Simulate an app restart with an empty installation, then restore.
        db.openHelper.writableDatabase.apply {
            execSQL("DELETE FROM sleep_intervals")
            execSQL("DELETE FROM sleep_nights")
            execSQL("DELETE FROM alarms")
            execSQL("DELETE FROM wellbeing")
        }
        db.close()
        db = openDatabase()
        val summary = manager().importJson(json).getOrThrow()
        db.close()
        db = openDatabase()

        assertEquals(1, summary.nightsImported)
        assertEquals(1, summary.alarmsImported)
        assertEquals(1, summary.wellbeingImported)
        val restored = db.sleepDao().getNight("2026-12-02")!!.night
        assertTrue(restored.manuallyEdited)
        assertEquals(90, restored.deepSleepMinutes)
        assertEquals(80, restored.remSleepMinutes)
        assertEquals(300, restored.lightSleepMinutes)
        assertEquals(470, restored.estimatedSleepMinutes)
        assertEquals(2, db.sleepDao().getNight("2026-12-02")!!.intervals.size)
        assertEquals(1, db.alarmDao().getAll().size)
        assertEquals("ok", db.wellbeingDao().get("2026-12-02")?.note)
    }

    @Test
    fun repeatedImportDoesNotDuplicateAlarmsOrNights() = runBlocking {
        seedNight()
        val json = manager().exportJson()
        db.sleepDao().deleteNight(db.sleepDao().getNight("2026-12-02")!!.night.id)
        db.alarmDao().delete(db.alarmDao().getAll().single().id)

        manager().importJson(json).getOrThrow()
        manager().importJson(json).getOrThrow()

        assertEquals(1, db.sleepDao().getAllNights().size)
        assertEquals(1, db.alarmDao().getAll().size)
        assertEquals(1, db.wellbeingDao().getAll().size)
    }

    @Test
    fun existingNightIsNotOverwrittenByRestore() = runBlocking {
        seedNight()
        val json = manager().exportJson()
        db.sleepDao().deleteNight(db.sleepDao().getNight("2026-12-02")!!.night.id)
        db.sleepDao().saveNight(
            SleepNightEntity(
                nightDate = "2026-12-02",
                bedTime = 1_800_000_000_000,
                wakeTime = 1_800_021_600_000,
                lastActivity = null,
                inactivityMinutes = 360,
                estimatedSleepMinutes = 360,
                awakenings = 0,
                confidence = "LOW",
                source = "MANUAL",
                note = "local",
            ),
            emptyList(),
        )

        val summary = manager().importJson(json).getOrThrow()

        assertEquals(0, summary.nightsImported)
        assertEquals(1, summary.nightsSkipped)
        val kept = db.sleepDao().getNight("2026-12-02")!!.night
        assertEquals("local", kept.note)
        assertEquals(360, kept.estimatedSleepMinutes)
    }

    @Test
    fun restoreRollsBackDatabaseAndSettingsWhenARoomWriteFails() = runBlocking {
        seedNight()
        val json = manager().exportJson()

        // Simulate a fresh installation: no nights, alarms or wellbeing yet.
        db.openHelper.writableDatabase.apply {
            execSQL("DELETE FROM sleep_intervals")
            execSQL("DELETE FROM sleep_nights")
            execSQL("DELETE FROM alarms")
            execSQL("DELETE FROM wellbeing")
        }

        // The settings currently on the device must survive a failed restore.
        settings.flow.value = UserSettings(
            displayName = "Текущее имя",
            sleepLatencyMinutes = 20,
            manualSleepStartedAt = 777_000,
        )
        val before = settings.current

        // Fail deliberately while the transaction is writing alarms, after the
        // night rows have already been inserted inside the same transaction.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_alarm_insert BEFORE INSERT ON alarms " +
                "BEGIN SELECT RAISE(ABORT, 'simulated backup failure'); END;"
        )
        try {
            val result = manager().importJson(json)
            assertTrue("Restore must fail when a Room write fails", result.isFailure)
        } finally {
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_alarm_insert")
        }

        // Nothing may be left half-restored.
        assertEquals(0, db.sleepDao().getAllNights().size)
        assertEquals(0, db.alarmDao().getAll().size)
        assertEquals(0, db.wellbeingDao().getAll().size)
        assertEquals(before, settings.current)
    }

    @Test
    fun invalidBackupDoesNotChangeDataOrTransientSettings() = runBlocking {
        seedNight()
        val before = db.sleepDao().getAllNights()
        val manualStartBefore = settings.current.manualSleepStartedAt

        val result = manager().importJson("{ definitely not a backup")

        assertTrue(result.isFailure)
        assertEquals(before.size, db.sleepDao().getAllNights().size)
        assertEquals(1, db.alarmDao().getAll().size)
        assertEquals(manualStartBefore, settings.current.manualSleepStartedAt)
    }

    @Test
    fun restoreDoesNotResumeAnOldManualSleepMarker() = runBlocking {
        seedNight()
        val json = manager().exportJson()
        // The transient marker belongs to the device, not to the backup file.
        settings.flow.value = settings.current.copy(manualSleepStartedAt = 999_000)

        manager().importJson(json).getOrThrow()

        assertEquals(999_000L, settings.current.manualSleepStartedAt)
        assertNull(db.sleepDao().getNight("2026-12-02")?.night?.lastActivity)
        assertNotNull(db.sleepDao().getNight("2026-12-02"))
    }
}

private class FakeSettingsRepository(initial: UserSettings) : SettingsRepository {
    val flow = MutableStateFlow(initial)

    val current: UserSettings get() = flow.value

    override val settings: Flow<UserSettings> = flow

    override suspend fun update(transform: (UserSettings) -> UserSettings) {
        flow.value = transform(flow.value)
    }
}
