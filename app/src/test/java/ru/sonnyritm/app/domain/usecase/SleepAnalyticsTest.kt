package ru.sonnyritm.app.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import ru.sonnyritm.app.domain.model.Wellbeing
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class SleepAnalyticsTest {
    private val zone = ZoneOffset.UTC
    private fun instant(day: LocalDate, time: String) =
        day.atTime(LocalTime.parse(time)).toInstant(zone)

    @Test
    fun `stats count only nights with real sleep duration`() {
        val first = SleepNight(
            date = LocalDate.of(2026, 12, 1),
            bedTime = instant(LocalDate.of(2026, 11, 30), "23:30"),
            wakeTime = instant(LocalDate.of(2026, 12, 1), "07:30"),
            estimatedSleepMinutes = 450,
        )
        val second = SleepNight(
            date = LocalDate.of(2026, 12, 2),
            bedTime = instant(LocalDate.of(2026, 12, 1), "22:00"),
            wakeTime = instant(LocalDate.of(2026, 12, 2), "06:00"),
            estimatedSleepMinutes = null,
        )
        val stats = SleepAnalytics.stats(
            nights = listOf(first, second),
            wellbeing = listOf(Wellbeing(LocalDate.of(2026, 12, 2), 4)),
            from = LocalDate.of(2026, 12, 1),
            to = LocalDate.of(2026, 12, 2),
            zone = zone,
        )
        assertEquals(2, stats.nights)
        assertEquals(1, stats.nightsWithData)
        assertEquals(450, stats.avgSleepMinutes)
        // 23:30 -> 1410, 22:00 -> 1320; average 1365.
        assertEquals(1365, stats.avgBedMinutes)
        assertEquals(4.0, stats.avgWellbeing!!, 0.001)
    }

    @Test
    fun `stats do not count in-bed time as sleep after a manual correction`() {
        val date = LocalDate.of(2026, 12, 2)
        val health = SleepNight(
            date = date,
            bedTime = instant(date.minusDays(1), "21:00"),
            wakeTime = instant(date, "07:00"),
            estimatedSleepMinutes = 480,
            confidence = SleepConfidence.MEDIUM,
            source = SleepSource.HEALTH_CONNECT,
            intervals = emptyList(),
            deepSleepMinutes = 90,
            remSleepMinutes = 90,
            lightSleepMinutes = 300,
        )
        val edited = (SleepEditCalculator.edit(health, "23:00", "07:00", zone) as SleepEditResult.Success).night
        val stats = SleepAnalytics.stats(listOf(edited), emptyList(), date, date, zone)

        // The old 480 minutes were stage-based and cannot be recalculated after
        // moving the boundaries without stage timestamps.
        assertNull(stats.avgSleepMinutes)
        assertEquals(0, stats.nightsWithData)
        assertEquals(1, stats.nights)
        assertEquals(480, edited.inBedMinutes)
    }

    @Test
    fun `empty range returns empty stats`() {
        val stats = SleepAnalytics.stats(emptyList(), emptyList(), LocalDate.now().minusDays(1), LocalDate.now(), zone)
        assertEquals(0, stats.nights)
        assertNull(stats.avgSleepMinutes)
        assertNull(stats.avgBedMinutes)
        assertNull(stats.regularityMinutes)
    }

    @Test
    fun `recommendations start with observation when there is no data`() {
        val list = SleepAnalytics.recommendations(ru.sonnyritm.app.domain.model.SleepStats(), teenMode = false)
        assertEquals(1, list.size)
        assertEquals(ru.sonnyritm.app.domain.model.Recommendation.Kind.RHYTHM, list.first().kind)
    }
}
