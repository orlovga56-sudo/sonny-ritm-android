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
            AlarmTestEvaluator.ERROR_FOREGROUND_REFUSED,
            AlarmTestEvaluator.ERROR_SERVICE_STOPPED,
            AlarmTestEvaluator.ERROR_MELODY_UNAVAILABLE,
        )
        assertEquals(all.size, all.toSet().size)
        all.forEach { assertTrue(it.isNotBlank()) }
    }

    private fun result(
        started: Boolean = true,
        error: String? = null,
        focus: Boolean = true,
        loudness: Boolean = true,
        fallback: Boolean = false,
    ) = AlarmTestResult(
        startedAtMs = 0L,
        endedAtMs = 10_000L,
        started = started,
        fallbackUsed = fallback,
        playedSoundKey = "dawn_light",
        playedFallbackSoundKey = if (fallback) "dawn_light" else null,
        audioFocusAcquired = focus,
        loudnessApplied = loudness,
        error = error,
    )

    @Test
    fun `describe shows the concrete error verbatim`() {
        val error = AlarmTestEvaluator.ERROR_REAL_ALARM_FIRED
        assertEquals(error, AlarmTestEvaluator.describe(result(started = false, error = error)))
    }

    @Test
    fun `describe explains a check that never started`() {
        assertEquals(
            AlarmTestEvaluator.ERROR_NOT_STARTED,
            AlarmTestEvaluator.describe(result(started = false)),
        )
    }

    @Test
    fun `describe reports a clean success in plain words`() {
        val text = AlarmTestEvaluator.describe(result())
        assertTrue(text, text.startsWith("Проверка прошла"))
        assertTrue(text, text.contains("аудиофокус получен"))
        assertTrue(text, text.contains("усиление «Громче» применено"))
        assertFalse(text, text.contains("резервная"))
        assertFalse(text, text.contains("="))
    }

    @Test
    fun `describe warns when audio focus was not granted`() {
        val text = AlarmTestEvaluator.describe(result(focus = false))
        assertTrue(text, text.contains("аудиофокус не получен"))
    }

    @Test
    fun `describe says when the reserve melody had to play`() {
        val text = AlarmTestEvaluator.describe(result(fallback = true))
        assertTrue(text, text.contains("резервная"))
    }

    @Test
    fun `describe says when loudness was not applied`() {
        val text = AlarmTestEvaluator.describe(result(loudness = false))
        assertTrue(text, text.contains("усиление «Громче» не применено"))
    }
}
