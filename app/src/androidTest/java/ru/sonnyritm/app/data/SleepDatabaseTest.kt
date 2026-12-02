package ru.sonnyritm.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.local.SleepIntervalEntity
import ru.sonnyritm.app.data.local.SleepNightEntity
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class SleepDatabaseTest {
    private lateinit var db: SleepDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SleepDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun savedNightKeepsEveryIntervalSeparate() = runBlocking {
        val nightId = db.sleepDao().saveNight(
            SleepNightEntity(
                nightDate = "2026-12-02",
                bedTime = Instant.parse("2026-12-01T19:45:00Z").toEpochMilli(),
                wakeTime = Instant.parse("2026-12-02T04:05:00Z").toEpochMilli(),
                lastActivity = null,
                inactivityMinutes = 300,
                estimatedSleepMinutes = 285,
                awakenings = 1,
                confidence = "MEDIUM",
                source = "AUTO",
                note = "",
            ),
            listOf(
                SleepIntervalEntity(nightId = 0, start = 1000, end = 2000),
                SleepIntervalEntity(nightId = 0, start = 3000, end = 5000),
            ),
        )
        val loaded = db.sleepDao().getLastNight()
        assertEquals(nightId, loaded?.night?.id)
        assertEquals(2, loaded?.intervals?.size)
    }
}
