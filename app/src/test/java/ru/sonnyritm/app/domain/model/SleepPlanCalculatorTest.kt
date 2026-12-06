package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SleepPlanCalculatorTest {

    @Test
    fun `bedtime without override is the wake time minus the desired sleep`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        assertEquals(Instant.parse("2026-12-01T22:30:00Z"), SleepPlanCalculator.bedtime(wake, 480, null))
    }

    @Test
    fun `bedtime grows with the desired sleep duration`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        assertEquals(Instant.parse("2026-12-01T22:30:00Z"), SleepPlanCalculator.bedtime(wake, 480, null))
        assertEquals(Instant.parse("2026-12-01T22:00:00Z"), SleepPlanCalculator.bedtime(wake, 510, null))
    }

    @Test
    fun `user bedtime override replaces the estimated bedtime`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60)
        assertTrue(bedtime.isAfter(wake))
        assertTrue(bedtime.toEpochMilli() > wake.toEpochMilli())
    }

    @Test
    fun `minutes to bedtime never reports a negative prep time`() {
        val now = Instant.parse("2026-12-02T22:00:00Z")
        assertEquals(30L, SleepPlanCalculator.minutesToBedtime(Instant.parse("2026-12-02T22:30:00Z"), now))
        assertEquals(0L, SleepPlanCalculator.minutesToBedtime(now, now))
    }
}
