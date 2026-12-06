package ru.sonnyritm.app.core.alarm

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The self-check state lives outside the service so the UI can read it before
 * the service exists and after it is gone. These tests pin the publish and
 * acknowledge rules the UI relies on.
 */
class AlarmTestStateHolderTest {

    @After
    fun tearDown() {
        AlarmTestStateHolder.resetForTest()
    }

    private fun result(error: String? = null) = AlarmTestResult(
        startedAtMs = 1L,
        endedAtMs = 2L,
        started = error == null,
        fallbackUsed = false,
        playedSoundKey = "dawn_light",
        playedFallbackSoundKey = null,
        audioFocusAcquired = true,
        loudnessApplied = false,
        error = error,
    )

    @Test
    fun `initial state is idle without a result`() {
        val state = AlarmTestStateHolder.state.value
        assertEquals(AlarmTestPhase.IDLE, state.phase)
        assertNull(state.result)
        assertFalse(state.isRunning)
    }

    @Test
    fun `countdown and playing phases count as running`() {
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.COUNTDOWN, countdownRemainingMs = 5_000L))
        assertTrue(AlarmTestStateHolder.state.value.isRunning)
        assertEquals(5_000L, AlarmTestStateHolder.state.value.countdownRemainingMs)

        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.PLAYING))
        assertTrue(AlarmTestStateHolder.state.value.isRunning)
    }

    @Test
    fun `a running check is never cleared by acknowledging`() {
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.COUNTDOWN, countdownRemainingMs = 3_000L))
        assertFalse(AlarmTestStateHolder.acknowledgeResult())
        assertEquals(AlarmTestPhase.COUNTDOWN, AlarmTestStateHolder.state.value.phase)
    }

    @Test
    fun `a finished result is kept until acknowledged`() {
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.IDLE, result = result()))
        assertFalse("A finished check is not running", AlarmTestStateHolder.state.value.isRunning)
        assertEquals("dawn_light", AlarmTestStateHolder.state.value.result?.playedSoundKey)

        assertTrue(AlarmTestStateHolder.acknowledgeResult())
        assertNull(AlarmTestStateHolder.state.value.result)
        assertEquals(AlarmTestPhase.IDLE, AlarmTestStateHolder.state.value.phase)
    }

    @Test
    fun `acknowledging an empty state is a no-op`() {
        assertFalse(AlarmTestStateHolder.acknowledgeResult())
        assertEquals(AlarmTestState(), AlarmTestStateHolder.state.value)
    }

    @Test
    fun `a failed result keeps its error for the UI`() {
        val error = AlarmTestEvaluator.ERROR_SERVICE_STOPPED
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.IDLE, result = result(error)))
        assertEquals(error, AlarmTestStateHolder.state.value.result?.error)
        assertFalse(AlarmTestStateHolder.state.value.result?.started ?: true)
    }

    @Test
    fun `a new countdown clears the previous result`() {
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.IDLE, result = result()))
        // The service publishes COUNTDOWN without a result when a new check begins.
        AlarmTestStateHolder.publish(AlarmTestState(phase = AlarmTestPhase.COUNTDOWN, countdownRemainingMs = 10_000L))
        assertNull(AlarmTestStateHolder.state.value.result)
    }
}
