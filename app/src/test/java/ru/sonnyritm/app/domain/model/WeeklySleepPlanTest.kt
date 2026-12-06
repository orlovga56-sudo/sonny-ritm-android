package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * Per-weekday overrides must inherit the shared plan field by field, survive
 * the compact DataStore/backup encoding, and never leak into other days.
 */
class WeeklySleepPlanTest {

    private val shared = SleepPlan(
        desiredSleepMinutes = 480,
        bedtimeMinutes = 23 * 60,
        eveningReminderEnabled = true,
        eveningReminderMinutesBeforeSleep = 30,
    )

    @Test
    fun `an empty weekly plan inherits the shared plan for every day`() {
        val weekly = WeeklySleepPlan()
        (1..7).forEach { day -> assertEquals(shared, weekly.resolve(day, shared)) }
    }

    @Test
    fun `a missing day inherits the shared plan`() {
        val weekly = WeeklySleepPlan(mapOf(5 to DaySleepPlan(desiredSleepMinutes = 420)))
        assertEquals(shared, weekly.resolve(1, shared))
        assertEquals(420, weekly.resolve(5, shared).desiredSleepMinutes)
    }

    @Test
    fun `a day inherits only the fields it does not override`() {
        val friday = DaySleepPlan(bedtimeMinutes = 24 * 60 - 1, eveningReminderEnabled = false)
        val resolved = friday.resolve(shared)
        assertEquals(480, resolved.desiredSleepMinutes)
        assertEquals(1439, resolved.bedtimeMinutes)
        assertFalse(resolved.eveningReminderEnabled)
        assertEquals(30, resolved.eveningReminderMinutesBeforeSleep)
    }

    @Test
    fun `setting an empty plan for a day removes the override`() {
        val weekly = WeeklySleepPlan()
            .with(6, DaySleepPlan(desiredSleepMinutes = 540))
            .with(6, DaySleepPlan())
        assertNull(weekly.days[6])
        assertTrue(weekly.days.isEmpty())
    }

    @Test
    fun `overrides for different days stay independent`() {
        val weekly = WeeklySleepPlan()
            .with(5, DaySleepPlan(bedtimeMinutes = 24 * 60 - 1))
            .with(6, DaySleepPlan(bedtimeMinutes = 1 * 60))
        assertEquals(1439, weekly.resolve(5, shared).bedtimeMinutes)
        assertEquals(60, weekly.resolve(6, shared).bedtimeMinutes)
        assertEquals(shared.bedtimeMinutes, weekly.resolve(7, shared).bedtimeMinutes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an ISO day outside 1 to 7 is rejected`() {
        WeeklySleepPlan().with(8, DaySleepPlan(desiredSleepMinutes = 480))
    }

    @Test
    fun `encode and decode round trip keeps every override`() {
        val weekly = WeeklySleepPlan(
            mapOf(
                1 to DaySleepPlan(desiredSleepMinutes = 450),
                5 to DaySleepPlan(bedtimeMinutes = 1439, eveningReminderEnabled = false),
                7 to DaySleepPlan(
                    desiredSleepMinutes = 540,
                    bedtimeMinutes = 0,
                    eveningReminderEnabled = true,
                    eveningReminderMinutesBeforeSleep = 0,
                ),
            ),
        )
        val decoded = WeeklySleepPlan.decode(weekly.encode())
        assertEquals(weekly, decoded)
    }

    @Test
    fun `encode of an empty plan is an empty string`() {
        assertEquals("", WeeklySleepPlan().encode())
        assertEquals(WeeklySleepPlan(), WeeklySleepPlan.decode(""))
        assertEquals(WeeklySleepPlan(), WeeklySleepPlan.decode(null))
    }

    @Test
    fun `decode ignores malformed parts and out of range values`() {
        val decoded = WeeklySleepPlan.decode("garbage|9:480:::|3:60:::|2:480:1500::|4:480:::500|x:480:::")
        // 3:60 → desired 60 is out of range → the day becomes empty → dropped.
        // 2:480:1500 → bedtime 1500 is out of range → dropped, desired kept.
        // 4:480:::500 → reminder 500 is out of range → dropped, desired kept.
        assertEquals(setOf(2, 4), decoded.days.keys)
        assertEquals(480, decoded.resolve(2, shared).desiredSleepMinutes)
        assertEquals(shared.bedtimeMinutes, decoded.resolve(2, shared).bedtimeMinutes)
        assertEquals(shared.eveningReminderMinutesBeforeSleep, decoded.resolve(4, shared).eveningReminderMinutesBeforeSleep)
    }

    @Test
    fun `isEmpty reflects whether any field is overridden`() {
        assertTrue(DaySleepPlan().isEmpty)
        assertFalse(DaySleepPlan(eveningReminderEnabled = false).isEmpty)
        assertFalse(DaySleepPlan(bedtimeMinutes = 0).isEmpty)
    }

    @Test
    fun `the bedtime evening of a Monday morning alarm is Sunday`() {
        val utc = ZoneId.of("UTC")
        // 2026-12-07 is a Monday.
        val wake = Instant.parse("2026-12-07T06:30:00Z")
        assertEquals(7, SleepPlanCalculator.bedtimeDayOfWeek(wake, utc))
    }

    @Test
    fun `the bedtime evening of a wake shortly after midnight is the previous day`() {
        val utc = ZoneId.of("UTC")
        // Saturday 2026-12-05 00:30 → the evening before is Friday.
        val wake = Instant.parse("2026-12-05T00:30:00Z")
        assertEquals(5, SleepPlanCalculator.bedtimeDayOfWeek(wake, utc))
    }

    @Test
    fun `planForWake picks the plan of the evening before the alarm`() {
        val utc = ZoneId.of("UTC")
        val weekly = WeeklySleepPlan(mapOf(7 to DaySleepPlan(bedtimeMinutes = 1 * 60, eveningReminderEnabled = false)))
        val mondayWake = Instant.parse("2026-12-07T06:30:00Z")
        val tuesdayWake = Instant.parse("2026-12-08T06:30:00Z")
        val sundayPlan = SleepPlanCalculator.planForWake(mondayWake, weekly, shared, utc)
        val mondayPlan = SleepPlanCalculator.planForWake(tuesdayWake, weekly, shared, utc)
        assertEquals(60, sundayPlan.bedtimeMinutes)
        assertFalse(sundayPlan.eveningReminderEnabled)
        assertEquals(shared, mondayPlan)
    }

    @Test
    fun `UserSettings sleepPlanFor uses the weekly override`() {
        val utc = ZoneId.of("UTC")
        val settings = UserSettings(
            sleepPlanDesiredMinutes = 480,
            sleepPlanBedtimeMinutes = 23 * 60,
            eveningReminderEnabled = true,
            eveningReminderMinutesBeforeSleep = 30,
            weeklySleepPlan = WeeklySleepPlan(mapOf(5 to DaySleepPlan(bedtimeMinutes = 24 * 60 - 1))),
        )
        // Saturday 2026-12-05 06:30 → Friday evening.
        val saturdayWake = Instant.parse("2026-12-05T06:30:00Z")
        assertEquals(1439, settings.sleepPlanFor(saturdayWake, utc).bedtimeMinutes)
        // Monday 2026-12-07 06:30 → Sunday evening → shared.
        val mondayWake = Instant.parse("2026-12-07T06:30:00Z")
        assertEquals(shared, settings.sleepPlanFor(mondayWake, utc))
    }
}
