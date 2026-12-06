package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoudnessPolicyTest {
    @Test
    fun `louder mode adds a bounded gain and off mode adds none`() {
        assertEquals(0, LoudnessPolicy.gainMb(false))
        assertEquals(600, LoudnessPolicy.gainMb(true))
    }

    @Test
    fun `gain never exceeds the safe cap`() {
        assertTrue(LoudnessPolicy.gainMb(true) <= LoudnessPolicy.MAX_GAIN_MB)
        assertTrue(LoudnessPolicy.gainMb(true) > 0)
    }

    @Test
    fun `player volume is clamped to the android range`() {
        assertEquals(0f, LoudnessPolicy.playerVolume(-1f), 0.0001f)
        assertEquals(0.5f, LoudnessPolicy.playerVolume(0.5f), 0.0001f)
        assertEquals(1f, LoudnessPolicy.playerVolume(3f), 0.0001f)
    }
}
