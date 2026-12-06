package ru.sonnyritm.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.repository.AlarmRepositoryImpl
import ru.sonnyritm.app.domain.model.Alarm
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class AlarmScheduleStateTest {
    private lateinit var db: SleepDatabase
    private lateinit var repository: AlarmRepositoryImpl

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SleepDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AlarmRepositoryImpl(db.alarmDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun alarm() = Alarm(hour = 7, minute = 30, label = "Test")

    @Test
    fun savingAndEditingReturnsTheStoredRevision() = runBlocking {
        val created = repository.saveAlarm(alarm())
        assertEquals(0L, created.scheduleRevision)

        val editedOnce = repository.saveAlarm(created.copy(minute = 40))
        assertEquals(1L, editedOnce.scheduleRevision)
        assertEquals(40, editedOnce.minute)
        assertEquals(1L, repository.getAlarm(created.id)?.scheduleRevision)

        val editedTwice = repository.saveAlarm(editedOnce.copy(minute = 50))
        assertEquals(2L, editedTwice.scheduleRevision)
        assertEquals(50, repository.getAlarm(created.id)?.minute)
    }

    @Test
    fun userToggleBumpsRevisionOnlyWhenStateChanges() = runBlocking {
        val created = repository.saveAlarm(alarm())
        assertEquals(0L, created.scheduleRevision)

        val disabled = repository.setEnabledByUser(created.id, false)!!
        assertFalse(disabled.enabled)
        assertEquals(1L, disabled.scheduleRevision)

        val disabledAgain = repository.setEnabledByUser(created.id, false)!!
        assertEquals(1L, disabledAgain.scheduleRevision)

        val enabled = repository.setEnabledByUser(created.id, true)!!
        assertTrue(enabled.enabled)
        assertEquals(2L, enabled.scheduleRevision)
    }

    @Test
    fun perAlarmMelodyVolumeAndLouderModeArePersisted() = runBlocking {
        val created = repository.saveAlarm(
            alarm().copy(
                soundKey = "user:content://media/external/audio/media/42",
                volume = 1f,
                louder = true,
            )
        )

        val stored = repository.getAlarm(created.id)!!
        assertEquals("user:content://media/external/audio/media/42", stored.soundKey)
        assertEquals(1f, stored.volume, 0.0001f)
        assertTrue(stored.louder)

        val edited = repository.saveAlarm(stored.copy(soundKey = "system:content://settings/system/alarm_alert", louder = false))
        assertEquals("system:content://settings/system/alarm_alert", repository.getAlarm(created.id)!!.soundKey)
        assertFalse(edited.louder)
        assertEquals(1L, edited.scheduleRevision)
    }

    @Test
    fun duplicateTriggerIsClaimedExactlyOnce() = runBlocking {
        val created = repository.saveAlarm(alarm())
        val trigger = Instant.ofEpochMilli(1_800_000_000_000L)

        assertTrue(repository.claimTrigger(created.id, created.scheduleRevision, trigger))
        assertFalse(repository.claimTrigger(created.id, created.scheduleRevision, trigger))
    }

    @Test
    fun olderOccurrenceCannotBeClaimedAfterANewerOne() = runBlocking {
        val created = repository.saveAlarm(alarm())
        val newer = Instant.ofEpochMilli(1_800_000_100_000L)
        val older = Instant.ofEpochMilli(1_800_000_000_000L)

        assertTrue(repository.claimTrigger(created.id, created.scheduleRevision, newer))
        assertFalse(repository.claimTrigger(created.id, created.scheduleRevision, older))
    }

    @Test
    fun manualDisableInvalidatesOldEventsAndReenableUsesNewRevision() = runBlocking {
        val created = repository.saveAlarm(alarm())
        val oldTrigger = Instant.ofEpochMilli(1_800_000_000_000L)
        val disabled = repository.setEnabledByUser(created.id, false)!!

        assertFalse(repository.claimTrigger(created.id, created.scheduleRevision, oldTrigger))
        assertFalse(repository.claimTrigger(created.id, disabled.scheduleRevision, oldTrigger))

        val enabled = repository.setEnabledByUser(created.id, true)!!
        assertFalse(repository.claimTrigger(created.id, created.scheduleRevision, oldTrigger))
        assertTrue(repository.claimTrigger(created.id, enabled.scheduleRevision, oldTrigger))
    }

    @Test
    fun oneShotDisableKeepsRevisionSoSnoozeFromTheSameSessionStaysValid() = runBlocking {
        val created = repository.saveAlarm(alarm().copy(repeatWeekly = false))
        val trigger = Instant.ofEpochMilli(1_800_000_000_000L)

        assertTrue(repository.claimTrigger(created.id, created.scheduleRevision, trigger))
        assertTrue(repository.disableAfterOneShotTrigger(created.id, created.scheduleRevision, trigger))

        val after = repository.getAlarm(created.id)!!
        assertFalse(after.enabled)
        assertEquals("Snooze from the ringing session must keep the same revision", created.scheduleRevision, after.scheduleRevision)
        // A second event for the same trigger is still rejected.
        assertFalse(repository.claimTrigger(created.id, created.scheduleRevision, trigger))
    }
}
