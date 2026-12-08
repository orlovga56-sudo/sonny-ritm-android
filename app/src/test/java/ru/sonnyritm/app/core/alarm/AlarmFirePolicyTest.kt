package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmFirePolicyTest {

    private fun event(state: AlarmFireState, attempts: Int = 0, revision: Long = 3L, triggerAt: Long = 1_700_000_000_000L) = AlarmFireEvent(
        eventKey = "main:1:$triggerAt:$revision",
        alarmId = 1L,
        scheduleRevision = revision,
        triggerAt = triggerAt,
        startFull = true,
        state = state,
        attempts = attempts,
        createdAt = 0L,
        updatedAt = 0L,
    )

    @Test
    fun acceptsDeliveryOnlyForUnfinishedOrPendingEvents() {
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.SCHEDULED)))
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.RECEIVED)))
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.ACCEPTED)))
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.SERVICE_START_REQUESTED)))
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.RETRY_PENDING)))
        assertFalse(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.QUEUED)))
        assertFalse(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.PLAYBACK_STARTED)))
        assertFalse(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.COMPLETED)))
        assertFalse(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.FAILED)))
        assertFalse(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.CANCELED)))
    }

    @Test
    fun playbackMayOnlyStartForUnfinishedEvents() {
        assertTrue(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.RECEIVED)))
        assertTrue(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.SERVICE_START_REQUESTED)))
        assertFalse(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.PLAYBACK_STARTED)))
        assertFalse(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.COMPLETED)))
    }

    @Test
    fun retriesStopAfterTheConfiguredBudget() {
        val first = event(AlarmFireState.RETRY_PENDING, attempts = 1)
        val last = event(AlarmFireState.RETRY_PENDING, attempts = AlarmFirePolicy.MAX_ATTEMPTS)

        assertTrue(AlarmFirePolicy.canRetry(first))
        assertFalse(AlarmFirePolicy.canRetry(last))
        assertTrue(AlarmFirePolicy.exhausted(last))
        assertFalse(AlarmFirePolicy.exhausted(first))
    }

    @Test
    fun retryDelaysGrowAndStayInsideTheRingWindow() {
        assertEquals(15_000L, AlarmFirePolicy.retryDelayMs(1))
        assertEquals(45_000L, AlarmFirePolicy.retryDelayMs(2))
        assertEquals(120_000L, AlarmFirePolicy.retryDelayMs(3))
        assertEquals(300_000L, AlarmFirePolicy.retryDelayMs(4))
    }

    @Test
    fun nextAttemptCountsTheFirstDeliveryAsAttemptOne() {
        assertEquals(1, AlarmFirePolicy.nextAttempt(event(AlarmFireState.RECEIVED)))
        assertEquals(2, AlarmFirePolicy.nextAttempt(event(AlarmFireState.RETRY_PENDING, attempts = 1)))
    }

    @Test
    fun staleRevisionPreventsPlaybackOfEditedAlarms() {
        val stored = event(AlarmFireState.RECEIVED, revision = 7L)
        assertFalse(AlarmFirePolicy.staleAgainst(stored, 7L))
        assertTrue(AlarmFirePolicy.staleAgainst(stored, 8L))
        assertTrue(AlarmFirePolicy.staleAgainst(stored, null))
    }
}
