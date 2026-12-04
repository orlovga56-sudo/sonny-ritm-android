package ru.sonnyritm.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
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
}
