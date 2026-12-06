package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.sonnyritm.app.domain.model.DaySleepPlan
import ru.sonnyritm.app.domain.model.SleepPlan
import ru.sonnyritm.app.domain.model.WeeklySleepPlan
import java.time.Instant
import java.time.ZoneId

/**
 * The reminder must be rebuilt from persisted state after reboot / update /
 * clock change. These tests cover the pure decision: which trigger (if any)
 * should exist for the next alarm under the given settings.
 */
class EveningReminderRestorerTest {

    private val utc: ZoneId = ZoneId.of("UTC")

    @Test
    fun `no next alarm means no reminder`() {
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = null,
            sharedPlan = SleepPlan(eveningReminderEnabled = true),
            weekly = WeeklySleepPlan(),
            zone = utc,
            now = Instant.parse("2026-12-01T12:00:00Z"),
        )
        assertNull(trigger)
    }

    @Test
    fun `reminder disabled in the shared plan means no reminder`() {
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-02T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = false),
            weekly = WeeklySleepPlan(),
            zone = utc,
            now = Instant.parse("2026-12-01T12:00:00Z"),
        )
        assertNull(trigger)
    }

    @Test
    fun `restore yields the same trigger as the original plan`() {
        // Wake 06:30, bedtime 23:00 the evening before, reminder 30 min before → 22:30.
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-02T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true, eveningReminderMinutesBeforeSleep = 30),
            weekly = WeeklySleepPlan(),
            zone = utc,
            now = Instant.parse("2026-12-01T12:00:00Z"),
        )
        assertEquals(Instant.parse("2026-12-01T22:30:00Z").toEpochMilli(), trigger)
    }

    @Test
    fun `a trigger already in the past is not restored`() {
        // The phone reboots at 22:45; the 22:30 reminder is gone and must not fire late.
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-02T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true, eveningReminderMinutesBeforeSleep = 30),
            weekly = WeeklySleepPlan(),
            zone = utc,
            now = Instant.parse("2026-12-01T22:45:00Z"),
        )
        assertNull(trigger)
    }

    @Test
    fun `a per-day override changes the restored trigger`() {
        // 2026-12-05 is a Saturday → the evening before is Friday (ISO 5).
        // Friday: later bedtime 00:30 (next day is impossible for "evening before",
        // so use 23:59) and reminder off would cancel; use reminder 10 min instead.
        val weekly = WeeklySleepPlan(
            mapOf(5 to DaySleepPlan(bedtimeMinutes = 23 * 60 + 59, eveningReminderMinutesBeforeSleep = 10)),
        )
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-05T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true, eveningReminderMinutesBeforeSleep = 30),
            weekly = weekly,
            zone = utc,
            now = Instant.parse("2026-12-04T12:00:00Z"),
        )
        // 23:59 − 10 min = 23:49 on Dec 4.
        assertEquals(Instant.parse("2026-12-04T23:49:00Z").toEpochMilli(), trigger)
    }

    @Test
    fun `a per-day reminder switch off cancels the reminder for that evening only`() {
        val weekly = WeeklySleepPlan(mapOf(5 to DaySleepPlan(eveningReminderEnabled = false)))
        val fridayEvening = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-05T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true),
            weekly = weekly,
            zone = utc,
            now = Instant.parse("2026-12-04T12:00:00Z"),
        )
        val mondayEvening = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-08T06:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true),
            weekly = weekly,
            zone = utc,
            now = Instant.parse("2026-12-04T12:00:00Z"),
        )
        assertNull(fridayEvening)
        // 2026-12-08 is a Tuesday → Monday evening (ISO 1) → shared plan applies.
        assertEquals(Instant.parse("2026-12-07T22:50:00Z").toEpochMilli(), mondayEvening)
    }

    @Test
    fun `restore respects the device zone`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 06:30 Berlin on Dec 2 = 05:30Z; bedtime 23:00 Berlin Dec 1 = 22:00Z; reminder 30 → 21:30Z.
        val trigger = EveningReminderRestorer.triggerEpochMs(
            nextAlarm = Instant.parse("2026-12-02T05:30:00Z"),
            sharedPlan = SleepPlan(bedtimeMinutes = 23 * 60, eveningReminderEnabled = true, eveningReminderMinutesBeforeSleep = 30),
            weekly = WeeklySleepPlan(),
            zone = berlin,
            now = Instant.parse("2026-12-01T12:00:00Z"),
        )
        assertEquals(Instant.parse("2026-12-01T21:30:00Z").toEpochMilli(), trigger)
    }
}
