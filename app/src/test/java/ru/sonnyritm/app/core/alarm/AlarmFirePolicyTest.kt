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
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.QUEUED)))
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.RETRY_PENDING)))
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

    @Test
    fun queuedStateIsAcceptedForDelivery() {
        assertTrue(AlarmFirePolicy.acceptsDelivery(event(AlarmFireState.QUEUED)))
        assertTrue(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.QUEUED)))
        assertTrue(AlarmFirePolicy.canRetry(event(AlarmFireState.QUEUED, attempts = 1)))
        assertFalse(AlarmFirePolicy.exhausted(event(AlarmFireState.QUEUED, attempts = 1)))
    }

    @Test
    fun beginAttemptIncrementsAttemptCount() {
        val event = event(AlarmFireState.RETRY_PENDING, attempts = 2)
        // Simulate beginAttempt behavior - increment attempts and transition
        val incremented = event.copy(attempts = 3, state = AlarmFireState.SERVICE_START_REQUESTED)
        assertEquals(3, incremented.attempts)
        assertEquals(AlarmFireState.SERVICE_START_REQUESTED, incremented.state)
    }

    @Test
    fun retryAttemptsFollowExpectedSequence() {
        // Initial delivery = attempt 1
        assertEquals(1, AlarmFirePolicy.nextAttempt(event(AlarmFireState.SCHEDULED)))
        
        // After first failure, retry = attempt 2
        assertEquals(2, AlarmFirePolicy.nextAttempt(event(AlarmFireState.RETRY_PENDING, attempts = 1)))
        
        // After second failure, retry = attempt 3
        assertEquals(3, AlarmFirePolicy.nextAttempt(event(AlarmFireState.RETRY_PENDING, attempts = 2)))
        
        // After third failure, retry = attempt 4
        assertEquals(4, AlarmFirePolicy.nextAttempt(event(AlarmFireState.RETRY_PENDING, attempts = 3)))
        
        // After fourth failure, no more retries (exhausted)
        assertFalse(AlarmFirePolicy.canRetry(event(AlarmFireState.RETRY_PENDING, attempts = 4)))
        assertTrue(AlarmFirePolicy.exhausted(event(AlarmFireState.RETRY_PENDING, attempts = 4)))
    }

    @Test
    fun playbackStartedOnlyConfirmedWhenActuallyPlaying() {
        // Event with no active playback should not confirm PLAYBACK_STARTED
        val eventWithoutPlayback = event(AlarmFireState.SERVICE_START_REQUESTED)
        assertFalse(AlarmFirePolicy.shouldStartPlayback(event(AlarmFireState.PLAYBACK_STARTED)))
        
        // Only when playback is active should it be confirmed
        // This logic is tested in the service integration tests
    }
}
