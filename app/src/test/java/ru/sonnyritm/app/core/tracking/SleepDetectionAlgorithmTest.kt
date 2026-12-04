package ru.sonnyritm.app.core.tracking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.sonnyritm.app.domain.model.SleepConfidence
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class SleepDetectionAlgorithmTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val algorithm = SleepDetectionAlgorithm(zone)

    private fun at(date: LocalDate, time: String): Instant =
        date.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    @Test
    fun `night with awakening is split into separate intervals`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today.minusDays(1), "22:45"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "02:10"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today, "02:15"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "07:05"), ScreenEventType.SCREEN_ON),
        )
        val result = algorithm.detect(events, at(today, "09:00"), sleepLatencyMinutes = 15)

        assertEquals(2, result.intervals.size)
        assertEquals(495, result.inactivityMinutes)
        assertEquals(480, result.estimatedSleepMinutes)
        assertEquals(1, result.awakenings)
        assertEquals(SleepConfidence.MEDIUM, result.confidence)
        assertEquals(at(today.minusDays(1), "22:45"), result.bedTime)
        assertEquals(at(today, "07:05"), result.wakeTime)
    }

    @Test
    fun `empty events produce no invented sleep data`() {
        val result = algorithm.detect(emptyList(), Instant.parse("2026-12-02T09:00:00Z"), 15)
        assertEquals(SleepConfidence.NONE, result.confidence)
        assertNull(result.bedTime)
        assertNull(result.estimatedSleepMinutes)
        assertNotNull(result.reason)
    }

    @Test
    fun `short screen off period is not declared as sleep`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today, "03:00"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "03:30"), ScreenEventType.SCREEN_ON),
        )
        val result = algorithm.detect(events, at(today, "09:00"), 15)
        assertEquals(SleepConfidence.NONE, result.confidence)
        assertNull(result.estimatedSleepMinutes)
        assertTrue(result.inactivityMinutes < 90)
    }

    @Test
    fun `ongoing night is not finalized before morning`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today, "02:00"), ScreenEventType.SCREEN_OFF),
        )
        val result = algorithm.detect(events, at(today, "03:00"), 15)
        assertEquals(SleepConfidence.NONE, result.confidence)
    }

    @Test
    fun `unfinished interval is not closed with the noon boundary`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today, "02:00"), ScreenEventType.SCREEN_OFF),
        )
        // Even after 12:00 the algorithm must not invent a wake-up at noon.
        val result = algorithm.detect(events, at(today, "13:00"), 15)
        assertEquals(SleepConfidence.NONE, result.confidence)
        assertNull(result.bedTime)
        assertNull(result.wakeTime)
        assertNull(result.estimatedSleepMinutes)
        assertEquals(at(today, "02:00"), result.unfinishedSince)
        assertTrue(result.reason!!.contains("пробуждение"))
    }

    @Test
    fun `duplicate and out-of-order events are replayed safely`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today, "07:05"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today.minusDays(1), "22:45"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today.minusDays(1), "22:45"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "02:10"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today, "02:15"), ScreenEventType.SCREEN_OFF),
        )
        val result = algorithm.detect(events, at(today, "09:00"), 15)
        assertEquals(2, result.intervals.size)
        assertEquals(495, result.inactivityMinutes)
        assertEquals(at(today.minusDays(1), "22:45"), result.bedTime)
        assertEquals(at(today, "07:05"), result.wakeTime)
    }

    @Test
    fun `lastActivity is the last real interaction before sleep`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today.minusDays(1), "21:30"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today.minusDays(1), "22:45"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "02:10"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today, "02:15"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "07:05"), ScreenEventType.SCREEN_ON),
        )
        val result = algorithm.detect(events, at(today, "09:00"), 15)
        assertEquals(at(today.minusDays(1), "21:30"), result.lastActivity)
        // Bedtime must not be reused as "last activity".
        assertTrue(result.lastActivity != result.bedTime)
    }

    @Test
    fun `a later screen off does not invalidate the completed night`() {
        val today = LocalDate.of(2026, 12, 2)
        val events = listOf(
            ScreenEvent(at(today.minusDays(1), "22:45"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(at(today, "07:05"), ScreenEventType.SCREEN_ON),
            ScreenEvent(at(today, "08:00"), ScreenEventType.SCREEN_OFF),
        )
        val result = algorithm.detect(events, at(today, "09:00"), 15)
        assertTrue(result.hasReliableData)
        assertEquals(at(today, "07:05"), result.wakeTime)
        assertEquals(at(today, "08:00"), result.unfinishedSince)
    }

    @Test
    fun `DST transition keeps real elapsed duration`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val dstAlgorithm = SleepDetectionAlgorithm(berlin)
        val today = LocalDate.of(2026, 3, 29)
        fun local(day: LocalDate, time: String) =
            day.atTime(LocalTime.parse(time)).atZone(berlin).toInstant()
        val events = listOf(
            ScreenEvent(local(today.minusDays(1), "23:00"), ScreenEventType.SCREEN_OFF),
            ScreenEvent(local(today, "08:00"), ScreenEventType.SCREEN_ON),
        )
        val result = dstAlgorithm.detect(events, local(today, "10:00"), 0)
        assertEquals(480, result.inactivityMinutes)
        assertEquals(SleepConfidence.MEDIUM, result.confidence)
    }
}
