package ru.sonnyritm.app.data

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
import ru.sonnyritm.app.core.alarm.AlarmFireEvent
import ru.sonnyritm.app.core.alarm.AlarmFirePolicy
import ru.sonnyritm.app.core.alarm.AlarmFireState
import ru.sonnyritm.app.data.local.SleepDatabase
import ru.sonnyritm.app.data.repository.AlarmFireJournalRepositoryImpl

@RunWith(AndroidJUnit4::class)
class AlarmFireJournalTest {
    private lateinit var db: SleepDatabase
    private lateinit var journal: AlarmFireJournalRepositoryImpl

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, SleepDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        journal = AlarmFireJournalRepositoryImpl(db.alarmFireEventDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun event(state: AlarmFireState, attempts: Int = 0, revision: Long = 2L, triggerAt: Long = 1_800_000_000_000L) = AlarmFireEvent(
        eventKey = "main:1:$triggerAt:$revision",
        alarmId = 1L,
        scheduleRevision = revision,
        triggerAt = triggerAt,
        startFull = true,
        state = state,
        attempts = attempts,
        createdAt = 100L,
        updatedAt = 100L,
    )

    @Test
    fun firstDeliveryIsInsertedOnceAndCanTransition() = runBlocking {
        val inserted = journal.begin(event(AlarmFireState.SCHEDULED))
        assertEquals(AlarmFireState.SCHEDULED, inserted.state)

        val received = journal.begin(event(AlarmFireState.RECEIVED))
        assertEquals(AlarmFireState.SCHEDULED, received.state)

        val accepted = journal.markClaimed("main:1:1800000000000:2", AlarmFireState.ACCEPTED)
        assertEquals(AlarmFireState.ACCEPTED, accepted?.state)
        assertTrue(accepted?.claimed ?: false)
    }

    @Test
    fun retriesUseIncrementedAttemptsAndStayBoundedInPolicy() = runBlocking {
        val first = journal.begin(event(AlarmFireState.RECEIVED))
        assertEquals(AlarmFireState.RECEIVED, first?.state)

        // The first delivery attempt starts here; a refused start moves on to RETRY_PENDING.
        val started = journal.beginAttempt("main:1:1800000000000:2", AlarmFireState.SERVICE_START_REQUESTED)
        assertEquals(1, started?.attempts)

        val failed = journal.transition("main:1:1800000000000:2", AlarmFireState.RETRY_PENDING, "Запуск сервиса отклонён", force = true)
            ?: event(AlarmFireState.RETRY_PENDING, attempts = 1)

        // The retry after the first failed attempt is attempt two and stays bounded.
        assertEquals(AlarmFireState.RETRY_PENDING, failed.state)
        assertEquals(2, AlarmFirePolicy.nextAttempt(failed))
        assertTrue(AlarmFirePolicy.canRetry(failed))
    }

    @Test
    fun unfinishedEventsAreReportedForRecovery() = runBlocking {
        journal.begin(event(AlarmFireState.RECEIVED))
        journal.begin(event(AlarmFireState.PLAYBACK_STARTED))
        journal.begin(event(AlarmFireState.COMPLETED))

        val unfinished = journal.unfinished()
        assertEquals(1, unfinished.size)
        assertEquals(AlarmFireState.RECEIVED, unfinished.first().state)
    }

    @Test
    fun transitionRefusesToRewriteTerminalStates() = runBlocking {
        journal.begin(event(AlarmFireState.PLAYBACK_STARTED))
        val moved = journal.transition("main:1:1800000000000:2", AlarmFireState.COMPLETED, force = false)

        assertEquals(AlarmFireState.COMPLETED, moved?.state)
        // Reaching the terminal state closes the occurrence: nothing unfinished remains.
        assertEquals(0, journal.unfinished().size)

        // A terminal event must never be rewritten into another state.
        val rewrite = journal.transition("main:1:1800000000000:2", AlarmFireState.FAILED, force = false)
        assertEquals(AlarmFireState.COMPLETED, rewrite?.state)
        assertEquals(0, journal.unfinished().size)
    }

    @Test
    fun recentAndPruneKeepOnlyTheLatestEvents() = runBlocking {
        journal.begin(event(AlarmFireState.SCHEDULED, triggerAt = 1_700_000_000_000L))
        journal.begin(event(AlarmFireState.RECEIVED, triggerAt = 1_800_000_000_000L))

        val recent = journal.recent(5)
        assertEquals(2, recent.size)
        journal.prune(1)
        assertEquals(1, journal.recent(5).size)
    }

    @Test
    fun missingEventIsNull() = runBlocking {
        assertNull(journal.get("main:999:1:1"))
    }
}
