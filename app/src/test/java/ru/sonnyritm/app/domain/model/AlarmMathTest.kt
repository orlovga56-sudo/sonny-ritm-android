package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class AlarmMathTest {
    @Test
    fun `repeating alarm finds next selected weekday`() {
        val alarm = Alarm(
            hour = 7,
            minute = 30,
            days = setOf(DayOfWeek.MONDAY),
            repeatWeekly = true,
        )
        val sunday = LocalDateTime.of(2026, 11, 29, 20, 0).toInstant(ZoneOffset.UTC)
        val next = AlarmMath.nextTrigger(alarm, sunday, ZoneOffset.UTC)
        assertEquals(LocalDateTime.of(2026, 11, 30, 7, 30).toInstant(ZoneOffset.UTC), next)
    }

    @Test
    fun `disabled alarm has no trigger`() {
        val alarm = Alarm(hour = 7, minute = 0, enabled = false)
        assertNull(AlarmMath.nextTrigger(alarm, Instant.parse("2026-12-02T00:00:00Z"), ZoneOffset.UTC))
    }

    @Test
    fun `one time alarm uses next occurrence`() {
        val alarm = Alarm(hour = 6, minute = 15, repeatWeekly = false, days = emptySet())
        val now = LocalDateTime.of(2026, 12, 2, 7, 0).toInstant(ZoneOffset.UTC)
        val next = AlarmMath.nextTrigger(alarm, now, ZoneOffset.UTC)
        assertEquals(LocalDateTime.of(2026, 12, 3, 6, 15).toInstant(ZoneOffset.UTC), next)
    }

    @Test
    fun `day mask round trip`() {
        val days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY)
        assertEquals(days, AlarmMath.daysFromMask(AlarmMath.dayMask(days)))
    }

    @Test
    fun `wake is due inside its window`() {
        val alarm = Alarm(hour = 7, minute = 30, gradual = true, windowMinutes = 10)
        val now = LocalDateTime.of(2026, 12, 2, 7, 24).toInstant(ZoneOffset.UTC)
        assertEquals(true, AlarmMath.isWakeDue(alarm, now, ZoneOffset.UTC))
    }

    @Test
    fun `wake is not due too early or after the main alarm`() {
        val alarm = Alarm(hour = 7, minute = 30, gradual = true, windowMinutes = 10)
        val tooEarly = LocalDateTime.of(2026, 12, 2, 7, 10).toInstant(ZoneOffset.UTC)
        val afterMain = LocalDateTime.of(2026, 12, 2, 7, 31).toInstant(ZoneOffset.UTC)
        assertEquals(false, AlarmMath.isWakeDue(alarm, tooEarly, ZoneOffset.UTC))
        assertEquals(false, AlarmMath.isWakeDue(alarm, afterMain, ZoneOffset.UTC))
    }

    @Test
    fun `wake is not due when smart wake is off or alarm disabled`() {
        val now = LocalDateTime.of(2026, 12, 2, 7, 24).toInstant(ZoneOffset.UTC)
        val off = Alarm(hour = 7, minute = 30, gradual = false, windowMinutes = 10)
        val disabled = Alarm(hour = 7, minute = 30, enabled = false, gradual = true, windowMinutes = 10)
        assertEquals(false, AlarmMath.isWakeDue(off, now, ZoneOffset.UTC))
        assertEquals(false, AlarmMath.isWakeDue(disabled, now, ZoneOffset.UTC))
    }

    @Test
    fun `wake schedule starts before main and ramps the whole window`() {
        val alarm = Alarm(hour = 7, minute = 30, gradual = true, windowMinutes = 10)
        val now = LocalDateTime.of(2026, 12, 2, 7, 0).toInstant(ZoneOffset.UTC)
        val wake = AlarmMath.wakeSchedule(alarm, now, ZoneOffset.UTC)!!
        assertEquals(10 * 60_000L, wake.rampMillis)
        assertEquals(LocalDateTime.of(2026, 12, 2, 7, 20).toInstant(ZoneOffset.UTC), wake.wakeAt)
        assertEquals(LocalDateTime.of(2026, 12, 2, 7, 30).toInstant(ZoneOffset.UTC), wake.mainAt)
    }

    @Test
    fun `alarm created inside the window still ramps until main`() {
        val alarm = Alarm(hour = 7, minute = 30, gradual = true, windowMinutes = 20)
        val now = LocalDateTime.of(2026, 12, 2, 7, 25).toInstant(ZoneOffset.UTC)
        val wake = AlarmMath.wakeSchedule(alarm, now, ZoneOffset.UTC)!!
        assertEquals(now, wake.wakeAt)
        assertEquals(5 * 60_000L, wake.rampMillis)
    }

    @Test
    fun `spring forward gap moves the alarm to the next valid local time`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 2026-03-29 02:30 does not exist: clocks jump from 02:00 to 03:00.
        val alarm = Alarm(hour = 2, minute = 30)
        val now = LocalDateTime.of(2026, 3, 29, 0, 0).atZone(berlin).toInstant()
        val next = AlarmMath.nextTrigger(alarm, now, berlin)!!

        assertEquals(LocalDateTime.of(2026, 3, 29, 3, 30).atZone(berlin).toInstant(), next)
    }

    @Test
    fun `wake never schedules a negative ramp`() {
        val alarm = Alarm(hour = 7, minute = 30, gradual = true, windowMinutes = 30)
        val now = LocalDateTime.of(2026, 12, 2, 7, 29, 59).toInstant(ZoneOffset.UTC)
        val wake = AlarmMath.wakeSchedule(alarm, now, ZoneOffset.UTC)!!
        assertEquals(now, wake.wakeAt)
        assertEquals(10_000L, wake.rampMillis)
    }

    @Test
    fun `selected weekday alarm skips unselected days across a week`() {
        val alarm = Alarm(
            hour = 7,
            minute = 0,
            days = setOf(DayOfWeek.SUNDAY),
            repeatWeekly = true,
        )
        val monday = LocalDateTime.of(2026, 11, 30, 8, 0).toInstant(ZoneOffset.UTC)
        val next = AlarmMath.nextTrigger(alarm, monday, ZoneOffset.UTC)
        assertEquals(LocalDateTime.of(2026, 12, 6, 7, 0).toInstant(ZoneOffset.UTC), next)
    }

    @Test
    fun `main fire requires revision and trigger extras`() {
        val alarm = Alarm(hour = 7, minute = 30, scheduleRevision = 2)
        val now = 1_800_000_000_000L
        assertEquals(
            AlarmMath.FireEventCheck.MISSING_DATA,
            AlarmMath.checkMainFireEvent(alarm, false, 2, true, now, now),
        )
        assertEquals(
            AlarmMath.FireEventCheck.MISSING_DATA,
            AlarmMath.checkMainFireEvent(alarm, true, 2, false, -1, now),
        )
        assertEquals(
            AlarmMath.FireEventCheck.MISSING_DATA,
            AlarmMath.checkMainFireEvent(alarm, true, 2, true, 0, now),
        )
    }

    @Test
    fun `main fire rejects a stale revision but accepts a delayed event`() {
        val alarm = Alarm(hour = 7, minute = 30, scheduleRevision = 7)
        val now = 1_800_000_000_000L

        assertEquals(
            AlarmMath.FireEventCheck.STALE_REVISION,
            AlarmMath.checkMainFireEvent(alarm, true, 6, true, now, now),
        )
        assertEquals(
            AlarmMath.FireEventCheck.ACCEPTED,
            AlarmMath.checkMainFireEvent(alarm, true, 7, true, now - 3 * 60_000L, now),
        )
    }

    @Test
    fun `main fire rejects last week and far future events`() {
        val alarm = Alarm(hour = 7, minute = 30, scheduleRevision = 7)
        val now = 1_800_000_000_000L
        val week = 7 * 24 * 60 * 60_000L

        assertEquals(
            AlarmMath.FireEventCheck.OUT_OF_WINDOW,
            AlarmMath.checkMainFireEvent(alarm, true, 7, true, now - week, now),
        )
        assertEquals(
            AlarmMath.FireEventCheck.OUT_OF_WINDOW,
            AlarmMath.checkMainFireEvent(alarm, true, 7, true, now + 60 * 60_000L, now),
        )
    }

    @Test
    fun `event with current schedule revision is fresh`() {
        val alarm = Alarm(hour = 7, minute = 30, scheduleRevision = 4)
        assertEquals(false, AlarmMath.isEventStale(4, alarm))
    }

    @Test
    fun `event with stale schedule revision is ignored after the alarm was edited`() {
        // Revision was bumped when the user changed the alarm after this event
        // was already created and scheduled.
        val edited = Alarm(hour = 7, minute = 45, scheduleRevision = 5)
        val staleEvent = Alarm(hour = 7, minute = 30, scheduleRevision = 4)
        assertEquals(true, AlarmMath.isEventStale(4, edited))
        assertEquals(false, AlarmMath.isEventStale(5, edited))
        assertEquals(true, AlarmMath.isEventStale(3, staleEvent))
    }
}
