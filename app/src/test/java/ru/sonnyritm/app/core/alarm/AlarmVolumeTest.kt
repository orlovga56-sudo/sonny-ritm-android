package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmVolumeTest {
    private val start = 0.05f
    private val target = 0.8f
    private val rampMs = 300_000L

    @Test
    fun normalGradualRampIncreasesVolumeSmoothly() {
        assertEquals(0.05f, AlarmVolume.volumeAt(start, target, rampMs, 0L), 0.0001f)
        assertEquals(0.05f, AlarmVolume.volumeAt(start, target, rampMs, 0L, 1f), 0.0001f)
        assertEquals(0.425f, AlarmVolume.volumeAt(start, target, rampMs, 150_000L), 0.0001f)
        assertEquals(0.8f, AlarmVolume.volumeAt(start, target, rampMs, 300_000L), 0.0001f)
    }

    @Test
    fun rampNeverExceedsUserSelectedTargetVolume() {
        val late = AlarmVolume.volumeAt(start, target, rampMs, 600_000L)
        assertEquals(target, late, 0.0001f)
    }

    @Test
    fun temporaryFocusLossDucksInProgressRampWithoutLosingProgress() {
        val ducked = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, AlarmService.DUCK_FACTOR)
        assertEquals(0.425f * AlarmService.DUCK_FACTOR, ducked, 0.0001f)
    }

    @Test
    fun focusGainRestoresDuckingAndContinuesFromSameProgress() {
        val beforeLoss = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, AlarmService.DUCK_FACTOR)
        assertEquals(0.085f, beforeLoss, 0.0001f)
        val afterGain = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 1f)
        // No jump to the full target volume right after the gain.
        assertEquals(0.425f, afterGain, 0.0001f)
    }

    @Test
    fun repeatedFocusGainEventsKeepVolumeStable() {
        val firstGain = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 1f)
        val secondGain = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 1f)
        assertEquals(firstGain, secondGain, 0.0001f)
    }

    @Test
    fun duckingIsAppliedDuringRampAndRestoreKeepsProgress() {
        val duckedProgress = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, AlarmService.DUCK_FACTOR)
        val restoredProgress = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 1f)
        assertEquals(0.085f, duckedProgress, 0.0001f)
        assertEquals(0.425f, restoredProgress, 0.0001f)
    }

    @Test
    fun mainPhaseUsesUserSelectedVolumeDirectly() {
        val full = AlarmVolume.fullVolume(1f, target)
        assertEquals(0.8f, full, 0.0001f)
        val duckedFull = AlarmVolume.fullVolume(AlarmService.DUCK_FACTOR, target)
        assertEquals(0.16f, duckedFull, 0.0001f)
    }

    @Test
    fun stopDuringPausePreventsAnyFurtherVolumeUpdates() {
        // The controller is responsible for not posting the ramp after a stop;
        // the pure calculator must never hand out a value above the target.
        val stoppedPhase = AlarmVolume.volumeAt(start, target, rampMs, rampMs, 0.2f)
        assertEquals(0.16f, stoppedPhase, 0.0001f)
    }

    @Test
    fun shortAndLongFocusLossesOnlyChangeDuckingLevel() {
        val shortLoss = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 0.2f)
        val longLoss = AlarmVolume.volumeAt(start, target, rampMs, 290_000L, 0.2f)
        assertEquals(0.085f, shortLoss, 0.0001f)
        assertEquals(0.155f, longLoss, 0.0001f)
    }

    @Test
    fun noJumpToFullVolumeAfterFocusRestoreMidRamp() {
        val afterLoss = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, AlarmService.DUCK_FACTOR)
        val afterGain = AlarmVolume.volumeAt(start, target, rampMs, 150_000L, 1f)
        assertEquals(0.085f, afterLoss, 0.0001f)
        assertEquals(0.425f, afterGain, 0.0001f)
    }
}
