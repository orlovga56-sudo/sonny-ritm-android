package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * All cases use an explicit zone so the result does not depend on the machine
 * running the tests. The manual bedtime must always land on the evening
 * **before** the wake (the previous calendar day), never after it.
 */
class SleepPlanCalculatorTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    @Test
    fun `bedtime without override is the wake time minus the desired sleep`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        assertEquals(Instant.parse("2026-12-01T22:30:00Z"), SleepPlanCalculator.bedtime(wake, 480, null, utc))
    }

    @Test
    fun `bedtime grows with the desired sleep duration`() {
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        assertEquals(Instant.parse("2026-12-01T22:30:00Z"), SleepPlanCalculator.bedtime(wake, 480, null, utc))
        assertEquals(Instant.parse("2026-12-01T22:00:00Z"), SleepPlanCalculator.bedtime(wake, 510, null, utc))
    }

    @Test
    fun `user bedtime override replaces the estimated bedtime`() {
        // Wake 06:30, manual bedtime 23:00 → 23:00 on the previous evening.
        val wake = Instant.parse("2026-12-02T06:30:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, utc)
        assertEquals(Instant.parse("2026-12-01T23:00:00Z"), bedtime)
        assertTrue(bedtime.isBefore(wake))
    }

    @Test
    fun `bedtime for early morning wake is on the previous day`() {
        // Wake 01:00, manual bedtime 22:00 → 22:00 the day before.
        val wake = Instant.parse("2026-12-02T01:00:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 22 * 60, utc)
        assertEquals(Instant.parse("2026-12-01T22:00:00Z"), bedtime)
    }

    @Test
    fun `bedtime for a wake shortly after midnight is still the previous evening`() {
        // Wake 02:00, manual bedtime 23:00 → the evening BEFORE the wake
        // (Dec 1 23:00), never Dec 2 23:00 which is after the alarm.
        val wake = Instant.parse("2026-12-02T02:00:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, utc)
        assertEquals(Instant.parse("2026-12-01T23:00:00Z"), bedtime)
        assertTrue(bedtime.isBefore(wake))
    }

    @Test
    fun `manual bedtime earlier than wake time`() {
        val wake = Instant.parse("2026-12-02T07:00:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 20 * 60, utc)
        assertEquals(Instant.parse("2026-12-01T20:00:00Z"), bedtime)
    }

    @Test
    fun `manual bedtime later than wake time of day is still the previous day`() {
        // Wake 03:00 with a 02:00 bedtime: 02:00 of the previous day, not 02:00
        // one hour before the wake on the same date.
        val wake = Instant.parse("2026-12-02T03:00:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 2 * 60, utc)
        assertEquals(Instant.parse("2026-12-01T02:00:00Z"), bedtime)
        assertTrue(bedtime.isBefore(wake))
    }

    @Test
    fun `manual bedtime that has not come yet is still before the wake`() {
        // Wake tomorrow 06:30; the user picks 23:00 → tonight 23:00, not tomorrow's.
        val wake = Instant.parse("2026-12-03T06:30:00Z")
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, utc)
        assertEquals(Instant.parse("2026-12-02T23:00:00Z"), bedtime)
        assertTrue(bedtime.isBefore(wake))
    }

    @Test
    fun `bedtime respects a non-UTC zone`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 06:30 Berlin on Dec 2 = 05:30Z. Manual 23:00 → Dec 1 23:00 Berlin = 22:00Z.
        val wake = ZonedDateTime.of(LocalDate.of(2026, 12, 2), LocalTime.of(6, 30), berlin).toInstant()
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, berlin)
        assertEquals(
            ZonedDateTime.of(LocalDate.of(2026, 12, 1), LocalTime.of(23, 0), berlin).toInstant(),
            bedtime,
        )
    }

    @Test
    fun `bedtime across the spring DST transition keeps the wall clock`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // EU spring forward: 2026-03-29 02:00 → 03:00. Wake Mon 2026-03-30 06:30.
        val wake = ZonedDateTime.of(LocalDate.of(2026, 3, 30), LocalTime.of(6, 30), berlin).toInstant()
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, berlin)
        val expected = ZonedDateTime.of(LocalDate.of(2026, 3, 29), LocalTime.of(23, 0), berlin).toInstant()
        assertEquals(expected, bedtime)
        // Wall clock is preserved even though that day only had 23 hours.
        assertEquals(LocalTime.of(23, 0), bedtime.atZone(berlin).toLocalTime())
    }

    @Test
    fun `bedtime across the autumn DST transition keeps the wall clock`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // EU fall back: 2026-10-25 03:00 → 02:00. Wake Mon 2026-10-26 06:30.
        val wake = ZonedDateTime.of(LocalDate.of(2026, 10, 26), LocalTime.of(6, 30), berlin).toInstant()
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, berlin)
        val expected = ZonedDateTime.of(LocalDate.of(2026, 10, 25), LocalTime.of(23, 0), berlin).toInstant()
        assertEquals(expected, bedtime)
        assertEquals(LocalTime.of(23, 0), bedtime.atZone(berlin).toLocalTime())
    }

    @Test
    fun `different weekdays resolve to their own previous evening`() {
        val wake = Instant.parse("2026-12-05T06:30:00Z") // Saturday
        val bedtime = SleepPlanCalculator.bedtime(wake, 480, 23 * 60, utc)
        assertEquals(Instant.parse("2026-12-04T23:00:00Z"), bedtime) // Friday evening
    }

    @Test
    fun `minutes to bedtime never reports a negative prep time`() {
        val now = Instant.parse("2026-12-02T22:00:00Z")
        assertEquals(30L, SleepPlanCalculator.minutesToBedtime(Instant.parse("2026-12-02T22:30:00Z"), now))
        assertEquals(0L, SleepPlanCalculator.minutesToBedtime(now, now))
        assertEquals(0L, SleepPlanCalculator.minutesToBedtime(now.minusSeconds(600), now))
    }
}
