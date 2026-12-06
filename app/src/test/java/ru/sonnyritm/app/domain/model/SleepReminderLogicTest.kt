package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * Pure-logic tests for the evening reminder: the trigger must be an absolute
 * wall-clock instant before the bedtime, and a trigger already in the past
 * must never be scheduled.
 */
class SleepReminderLogicTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun `reminder fires the configured minutes before bedtime`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val now = Instant.parse("2026-12-01T20:00:00Z")
        val trigger = SleepPlanCalculator.reminderTriggerEpochMs(bedtime, 30, now)
        assertNotNull(trigger)
        assertEquals(Instant.parse("2026-12-01T22:30:00Z").toEpochMilli(), trigger)
    }

    @Test
    fun `reminder with zero lead time fires exactly at bedtime`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val now = Instant.parse("2026-12-01T20:00:00Z")
        assertEquals(bedtime.toEpochMilli(), SleepPlanCalculator.reminderTriggerEpochMs(bedtime, 0, now))
    }

    @Test
    fun `reminder in the past is not scheduled`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val now = Instant.parse("2026-12-01T22:45:00Z")
        assertNull(SleepPlanCalculator.reminderTriggerEpochMs(bedtime, 30, now))
    }

    @Test
    fun `reminder exactly at now is not scheduled`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val now = Instant.parse("2026-12-01T22:30:00Z")
        assertNull(SleepPlanCalculator.reminderTriggerEpochMs(bedtime, 30, now))
    }

    @Test
    fun `negative lead time is treated as zero`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val now = Instant.parse("2026-12-01T20:00:00Z")
        assertEquals(bedtime.toEpochMilli(), SleepPlanCalculator.reminderTriggerEpochMs(bedtime, -15, now))
    }

    @Test
    fun `full chain - next alarm 06-30 with 23-00 bedtime gives a 22-30 reminder`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, utc)
        val now = Instant.parse("2026-12-01T12:00:00Z")
        val trigger = SleepPlanCalculator.reminderTriggerEpochMs(bedtime, 30, now)
        assertNotNull(trigger)
        assertEquals(Instant.parse("2026-12-01T22:30:00Z").toEpochMilli(), trigger)
        assertTrue(trigger!! > now.toEpochMilli())
    }

    @Test
    fun `minutes to bedtime is computed from the real bedtime not from the trigger`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val firedAt = Instant.parse("2026-12-01T22:30:00Z")
        assertEquals(30L, SleepPlanCalculator.minutesToBedtime(bedtime, firedAt))
    }

    @Test
    fun `a reminder that fired late reports zero minutes instead of a negative number`() {
        val bedtime = Instant.parse("2026-12-01T23:00:00Z")
        val firedAt = Instant.parse("2026-12-01T23:05:00Z")
        assertEquals(0L, SleepPlanCalculator.minutesToBedtime(bedtime, firedAt))
        assertFalse(SleepPlanCalculator.minutesToBedtime(bedtime, firedAt) < 0)
    }
}
