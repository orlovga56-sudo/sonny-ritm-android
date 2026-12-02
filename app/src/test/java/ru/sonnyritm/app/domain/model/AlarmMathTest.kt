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
}
