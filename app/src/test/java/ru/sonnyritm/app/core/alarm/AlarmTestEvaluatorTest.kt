package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The self-check must never report success unless playback really started in
 * an active phase, and must always surface a concrete reason when it did not.
 */
class AlarmTestEvaluatorTest {

    @Test
    fun `started only when playback began in an active phase`() {
        assertTrue(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.RAMPING, null))
        assertTrue(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.SUSTAINING, null))
        assertTrue(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.PAUSED_FOCUS, null))
    }

    @Test
    fun `not started when playback never began`() {
        assertFalse(AlarmTestEvaluator.evaluate(false, AlarmPlaybackController.Phase.RAMPING, null))
    }

    @Test
    fun `not started when the controller is missing`() {
        // Previously a null controller was reported as success.
        assertFalse(AlarmTestEvaluator.evaluate(true, null, null))
    }

    @Test
    fun `not started in idle or stopped phase`() {
        assertFalse(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.IDLE, null))
        assertFalse(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.STOPPED, null))
    }

    @Test
    fun `any error means not started`() {
        assertFalse(AlarmTestEvaluator.evaluate(true, AlarmPlaybackController.Phase.RAMPING, "boom"))
    }

    @Test
    fun `resolveError keeps an explicit error`() {
        assertEquals(
            AlarmTestEvaluator.ERROR_REAL_ALARM_RUNNING,
            AlarmTestEvaluator.resolveError(false, null, AlarmTestEvaluator.ERROR_REAL_ALARM_RUNNING),
        )
    }

    @Test
    fun `resolveError explains a silent failure to start`() {
        assertEquals(
            AlarmTestEvaluator.ERROR_NOT_STARTED,
            AlarmTestEvaluator.resolveError(false, AlarmPlaybackController.Phase.IDLE, null),
        )
        assertEquals(
            AlarmTestEvaluator.ERROR_NOT_STARTED,
            AlarmTestEvaluator.resolveError(true, null, null),
        )
    }

    @Test
    fun `resolveError is null for a successful check`() {
        assertNull(AlarmTestEvaluator.resolveError(true, AlarmPlaybackController.Phase.RAMPING, null))
    }

    @Test
    fun `error constants are user-facing and distinct`() {
        val all = listOf(
            AlarmTestEvaluator.ERROR_REAL_ALARM_RUNNING,
            AlarmTestEvaluator.ERROR_CANCELLED,
            AlarmTestEvaluator.ERROR_REAL_ALARM_FIRED,
            AlarmTestEvaluator.ERROR_NOT_STARTED,
        )
        assertEquals(all.size, all.toSet().size)
        all.forEach { assertTrue(it.isNotBlank()) }
    }
}
