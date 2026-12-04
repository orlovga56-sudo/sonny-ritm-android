package ru.sonnyritm.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.local.SleepIntervalEntity
import ru.sonnyritm.app.data.local.SleepNightEntity
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.repository.SleepRepository
import ru.sonnyritm.app.data.repository.SleepRepositoryImpl
import ru.sonnyritm.app.domain.usecase.SleepEditCalculator
import ru.sonnyritm.app.domain.usecase.SleepEditResult
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class SleepEditStorageTest {
    private lateinit var db: SleepDatabase
    private lateinit var repository: SleepRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SleepDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SleepRepositoryImpl(db.sleepDao(), db.wellbeingDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun editedNightReplacesIntervalsWithoutDuplicates() = runBlocking {
        val zone = ZoneId.systemDefault()
        val date = LocalDate.of(2026, 12, 2)
        fun at(day: LocalDate, time: String) =
            day.atTime(LocalTime.parse(time)).atZone(zone).toInstant()
        val id = db.sleepDao().saveNight(
            SleepNightEntity(
                nightDate = date.toString(),
                bedTime = at(date.minusDays(1), "22:45").toEpochMilli(),
                wakeTime = at(date, "07:05").toEpochMilli(),
                lastActivity = null,
                inactivityMinutes = 495,
                estimatedSleepMinutes = 480,
                awakenings = 1,
                confidence = "MEDIUM",
                source = "AUTO",
                note = "",
            ),
            listOf(
                SleepIntervalEntity(0, 0, at(date.minusDays(1), "22:45").toEpochMilli(), at(date, "02:10").toEpochMilli()),
                SleepIntervalEntity(0, 0, at(date, "02:15").toEpochMilli(), at(date, "07:05").toEpochMilli()),
            ),
        )
        val stored = db.sleepDao().getNight(date.toString())!!.let { withIt ->
            ru.sonnyritm.app.domain.model.SleepNight(
                id = withIt.night.id,
                date = date,
                bedTime = Instant.ofEpochMilli(withIt.night.bedTime),
                wakeTime = Instant.ofEpochMilli(withIt.night.wakeTime),
                estimatedSleepMinutes = withIt.night.estimatedSleepMinutes,
                confidence = SleepConfidence.MEDIUM,
                source = SleepSource.AUTO,
                intervals = withIt.intervals.map {
                    SleepInterval(Instant.ofEpochMilli(it.start), Instant.ofEpochMilli(it.end))
                },
            )
        }
        val edited = (SleepEditCalculator.edit(stored, "23:30", "06:30", zone) as SleepEditResult.Success).night
        repository.updateNight(edited)

        val reloaded = db.sleepDao().getNight(date.toString())!!
        assertEquals(id, reloaded.night.id)
        assertEquals(2, reloaded.intervals.size)
        assertEquals(at(date.minusDays(1), "23:30").toEpochMilli(), reloaded.night.bedTime)
        assertTrue(reloaded.night.manuallyEdited)
        assertEquals(415, reloaded.night.estimatedSleepMinutes)
        assertNull(reloaded.night.deepSleepMinutes)
    }
}
