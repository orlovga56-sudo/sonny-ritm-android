package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmPlaybackControllerTest {
    private class FakeClock(var now: Long = 1_000L) : PlaybackClock {
        override fun elapsedRealtimeMs(): Long = now
    }

    private class FakeOutput : PlaybackOutput {
        override var isPlaying: Boolean = false
        var startCalls = 0
        var pauseCalls = 0
        var currentVolume = 0f

        override fun start() {
            startCalls++
            isPlaying = true
        }

        override fun pause() {
            pauseCalls++
            isPlaying = false
        }

        override fun setVolume(volume: Float) {
            this.currentVolume = volume
        }
    }

    private val clock = FakeClock()
    private val output = FakeOutput()
    private val controller = AlarmPlaybackController(clock, output)

    private fun startRamp(rampMs: Long = 100_000L, target: Float = 0.8f) {
        controller.start(AlarmPlaybackController.Config(target, rampMs, gradual = true, startFull = false))
    }

    @Test
    fun `ramp volume follows real monotonic time`() {
        startRamp()
        assertEquals(0.05f, output.currentVolume, 0.0001f)

        clock.now += 50_000L
        val half = controller.tick()

        assertEquals(0.425f, half, 0.0001f)
        assertEquals(half, output.currentVolume, 0.0001f)
    }

    @Test
    fun `a delayed tick still reaches the correct progress`() {
        startRamp()
        clock.now += 80_000L

        val volume = controller.tick()

        assertEquals(0.65f, volume, 0.0001f)
        assertTrue(controller.isRamping)
    }

    @Test
    fun `finished ramp enters sustaining exactly at the target`() {
        startRamp()
        clock.now += 120_000L

        val volume = controller.tick()

        assertEquals(0.8f, volume, 0.0001f)
        assertFalse(controller.isRamping)
        assertEquals(AlarmPlaybackController.Phase.SUSTAINING, controller.phase)
    }

    @Test
    fun `focus loss freezes progress and gain resumes playback without restarting ramp`() {
        startRamp()
        clock.now += 40_000L
        controller.tick()
        val beforePause = output.currentVolume

        controller.pauseForFocus()
        assertEquals(AlarmPlaybackController.Phase.PAUSED_FOCUS, controller.phase)
        assertFalse(output.isPlaying)
        clock.now += 90_000L // time while paused must not count

        controller.focusGained()
        assertTrue(output.isPlaying)
        assertEquals(AlarmPlaybackController.Phase.RAMPING, controller.phase)
        assertEquals(beforePause, output.currentVolume, 0.0001f)

        clock.now += 10_000L
        val resumed = controller.tick()
        // 40s + 10s of a 100s ramp = 0.05 + 0.75 * 0.5
        assertEquals(0.425f, resumed, 0.0001f)
        // One initial start plus the required restart after the transient pause.
        assertEquals(2, output.startCalls)
    }

    @Test
    fun `ducking lowers the current volume and gain restores it`() {
        startRamp()
        clock.now += 50_000L
        controller.tick()

        controller.duckVolume(AlarmService.DUCK_FACTOR)
        assertEquals(0.425f * AlarmService.DUCK_FACTOR, output.currentVolume, 0.0001f)
        assertTrue(controller.isRamping)

        controller.focusGained()
        assertEquals(0.425f, output.currentVolume, 0.0001f)
        assertEquals(1, output.startCalls)
    }

    @Test
    fun `repeated gain events do not restart the ramp`() {
        startRamp()
        clock.now += 50_000L
        controller.tick()

        controller.focusGained()
        controller.focusGained()

        assertEquals(1, output.startCalls)
        assertEquals(0.425f, output.currentVolume, 0.0001f)
    }

    @Test
    fun `stop during pause prevents any later restart`() {
        startRamp()
        clock.now += 20_000L
        controller.pauseForFocus()

        controller.stop()
        clock.now += 200_000L
        controller.focusGained()
        controller.tick()

        assertEquals(AlarmPlaybackController.Phase.STOPPED, controller.phase)
        assertFalse(output.isPlaying)
        assertEquals(1, output.startCalls)
    }

    @Test
    fun `main alarm starts immediately at the user volume without a ramp`() {
        controller.start(AlarmPlaybackController.Config(0.65f, 100_000L, gradual = true, startFull = true))

        assertEquals(AlarmPlaybackController.Phase.SUSTAINING, controller.phase)
        assertEquals(0.65f, output.currentVolume, 0.0001f)
        assertTrue(output.isPlaying)
    }

    @Test
    fun `focus loss during sustaining resumes at full volume`() {
        controller.start(AlarmPlaybackController.Config(0.65f, 100_000L, gradual = true, startFull = true))
        controller.pauseForFocus()
        controller.focusGained()

        assertEquals(AlarmPlaybackController.Phase.SUSTAINING, controller.phase)
        assertEquals(0.65f, output.currentVolume, 0.0001f)
        assertEquals(2, output.startCalls)
    }
}
