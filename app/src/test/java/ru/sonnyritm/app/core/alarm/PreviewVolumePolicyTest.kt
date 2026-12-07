package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Preview relative gain is a pure function of the test-mode flag and elapsed
 * ramp progress. It must never depend on the alarm volume setting.
 */
class PreviewVolumePolicyTest {
    @Test
    fun `normal preview starts and stays at full relative volume`() {
        assertEquals(1f, PreviewVolumePolicy.startLevel(testMode = false), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.targetLevel(), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(1f, 0f), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(1f, 0.5f), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(1f, 1f), 0.0001f)
    }

    @Test
    fun `test mode starts quietly and reaches full volume after twelve seconds`() {
        assertEquals(0.05f, PreviewVolumePolicy.startLevel(testMode = true), 0.0001f)
        assertEquals(12_000L, PreviewVolumePolicy.TEST_RAMP_MS)

        val start = PreviewVolumePolicy.startLevel(testMode = true)
        assertEquals(0.05f, PreviewVolumePolicy.levelAt(start, 0f), 0.0001f)
        assertEquals(0.525f, PreviewVolumePolicy.levelAt(start, 0.5f), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(start, 1f), 0.0001f)
    }

    @Test
    fun `ramp progress is clamped so volume never leaves the safe range`() {
        assertEquals(0.05f, PreviewVolumePolicy.levelAt(0.05f, -1f), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(0.05f, 2f), 0.0001f)
        assertEquals(1f, PreviewVolumePolicy.levelAt(5f, 1f), 0.0001f)
        assertEquals(0f, PreviewVolumePolicy.levelAt(-5f, 0f), 0.0001f)
    }
}
