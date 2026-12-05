package ru.sonnyritm.app.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepDataQuality
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepNight
import ru.sonnyritm.app.domain.model.SleepSource
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class SleepEditCalculatorTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.of(2026, 12, 2)

    private fun at(day: LocalDate, time: String) =
        day.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun night(
        estimated: Int? = 480,
        source: SleepSource = SleepSource.AUTO,
        intervals: List<SleepInterval> = listOf(
            SleepInterval(at(date.minusDays(1), "22:45"), at(date, "02:10")),
            SleepInterval(at(date, "02:15"), at(date, "07:05")),
        ),
    ) = SleepNight(
        id = 7,
        date = date,
        bedTime = at(date.minusDays(1), "22:45"),
        wakeTime = at(date, "07:05"),
        estimatedSleepMinutes = estimated,
        awakenings = (intervals.size - 1).coerceAtLeast(0),
        confidence = SleepConfidence.MEDIUM,
        source = source,
        intervals = intervals,
    )

    @Test
    fun `editing times recalculates duration across midnight`() {
        val result = SleepEditCalculator.edit(night(), "23:30", "06:30", zone)
        assertTrue(result is SleepEditResult.Success)
        val edited = (result as SleepEditResult.Success).night

        assertEquals(at(date.minusDays(1), "23:30"), edited.bedTime)
        assertEquals(at(date, "06:30"), edited.wakeTime)
        assertEquals(420, edited.inBedMinutes)
        assertEquals(415, edited.estimatedSleepMinutes)
        assertEquals(1, edited.awakenings)
        assertEquals(2, edited.intervals.size)
        assertEquals(160, edited.intervals.first().minutes)
        assertTrue(edited.manuallyEdited)
        assertEquals(SleepDataQuality.MANUAL_ESTIMATE, edited.dataQuality)
        assertEquals(7L, edited.id)
        assertEquals(date, edited.date)
    }

    @Test
    fun `same clock time is rejected instead of silently becoming a full day`() {
        val result = SleepEditCalculator.edit(night(), "07:00", "07:00", zone)
        assertTrue(result is SleepEditResult.Error)
    }

    @Test
    fun `invalid and impossible input is rejected`() {
        listOf("25:00", "12:60", "abc", "7:5", "").forEach { invalid ->
            assertTrue(
                "Expected $invalid to be rejected",
                SleepEditCalculator.edit(night(), invalid, "07:00", zone) is SleepEditResult.Error,
            )
        }
        assertTrue(
            SleepEditCalculator.edit(night(), "07:00", "07:03", zone) is SleepEditResult.Error
        )
    }

    @Test
    fun `a short nap stays on the same calendar day`() {
        val manual = night(
            estimated = 120,
            source = SleepSource.MANUAL,
            intervals = listOf(SleepInterval(at(date, "13:00"), at(date, "15:00"))),
        )
        val result = SleepEditCalculator.edit(manual, "13:00", "15:00", zone)
        val edited = (result as SleepEditResult.Success).night
        assertEquals(at(date, "13:00"), edited.bedTime)
        assertEquals(at(date, "15:00"), edited.wakeTime)
        assertEquals(120, edited.inBedMinutes)
        assertEquals(120, edited.estimatedSleepMinutes)
        assertEquals(0, edited.awakenings)
    }

    @Test
    fun `unknown sleep duration stays unknown after editing`() {
        val health = night(
            estimated = null,
            source = SleepSource.HEALTH_CONNECT,
            intervals = emptyList(),
        ).copy(confidence = SleepConfidence.LOW)
        val result = SleepEditCalculator.edit(health, "23:00", "07:00", zone)
        val edited = (result as SleepEditResult.Success).night

        assertNull(edited.estimatedSleepMinutes)
        assertEquals(480, edited.inBedMinutes)
        assertEquals(SleepDataQuality.IN_BED_ONLY, edited.dataQuality)
        assertTrue(edited.manuallyEdited)
    }

    @Test
    fun `known stages are dropped after moving the boundaries`() {
        val health = night(source = SleepSource.HEALTH_CONNECT).copy(
            deepSleepMinutes = 90,
            remSleepMinutes = 90,
            lightSleepMinutes = 240,
        )
        val edited = (SleepEditCalculator.edit(health, "23:00", "07:00", zone) as SleepEditResult.Success).night

        assertNull(edited.deepSleepMinutes)
        assertNull(edited.remSleepMinutes)
        assertNull(edited.lightSleepMinutes)
        assertEquals(SleepDataQuality.MANUAL_ESTIMATE, edited.dataQuality)
    }

    @Test
    fun `last activity after the new bedtime is cleared`() {
        val original = night().copy(lastActivity = at(date.minusDays(1), "23:00"))
        val edited = (SleepEditCalculator.edit(original, "22:00", "07:00", zone) as SleepEditResult.Success).night
        assertNull(edited.lastActivity)
    }

    @Test
    fun `manual note is not duplicated`() {
        val first = (SleepEditCalculator.edit(night(), "23:00", "07:00", zone) as SleepEditResult.Success).night
        val second = (SleepEditCalculator.edit(first, "23:10", "07:00", zone) as SleepEditResult.Success).night
        assertTrue(second.note.contains("исправлено вручную", ignoreCase = true))
        assertEquals(1, Regex("исправлено вручную", RegexOption.IGNORE_CASE).findAll(second.note).count())
        assertFalse(second.note.isBlank())
    }

    @Test
    fun `health connect record with stages but no intervals becomes unknown after editing`() {
        val health = night(
            estimated = 470,
            source = SleepSource.HEALTH_CONNECT,
            intervals = emptyList(),
        ).copy(
            deepSleepMinutes = 90,
            remSleepMinutes = 80,
            lightSleepMinutes = 300,
        )
        val edited = (SleepEditCalculator.edit(health, "23:00", "07:00", zone) as SleepEditResult.Success).night

        // 8 hours in bed must not silently become 8 hours of sleep.
        assertNull(edited.estimatedSleepMinutes)
        assertEquals(480, edited.inBedMinutes)
        assertNull(edited.deepSleepMinutes)
        assertNull(edited.remSleepMinutes)
        assertNull(edited.lightSleepMinutes)
        assertEquals(SleepDataQuality.IN_BED_ONLY, edited.dataQuality)
        assertTrue(edited.intervals.isEmpty())
        assertTrue(edited.manuallyEdited)
    }

    @Test
    fun `health connect record without stages stays unknown after editing`() {
        val health = night(
            estimated = null,
            source = SleepSource.HEALTH_CONNECT,
            intervals = emptyList(),
        ).copy(confidence = SleepConfidence.LOW)
        val edited = (SleepEditCalculator.edit(health, "23:30", "06:30", zone) as SleepEditResult.Success).night

        assertNull(edited.estimatedSleepMinutes)
        assertEquals(420, edited.inBedMinutes)
        assertEquals(SleepDataQuality.IN_BED_ONLY, edited.dataQuality)
    }

    @Test
    fun `manual record keeps its real interval duration after editing`() {
        val manual = night(
            estimated = 420,
            source = SleepSource.MANUAL,
            intervals = listOf(SleepInterval(at(date.minusDays(1), "23:00"), at(date, "07:00"))),
        )
        val edited = (SleepEditCalculator.edit(manual, "23:30", "06:30", zone) as SleepEditResult.Success).night

        assertEquals(420, edited.estimatedSleepMinutes)
        assertEquals(420, edited.inactivityMinutes)
        assertEquals(1, edited.intervals.size)
        assertEquals(SleepDataQuality.MANUAL_ESTIMATE, edited.dataQuality)
    }

    @Test
    fun `editing to a shorter window reduces the previous duration`() {
        val edited = (SleepEditCalculator.edit(night(), "23:45", "06:30", zone) as SleepEditResult.Success).night
        assertEquals(405, edited.inBedMinutes)
        assertEquals(400, edited.estimatedSleepMinutes)
        assertTrue(edited.estimatedSleepMinutes!! < 480)
    }

    @Test
    fun `parse time accepts single digit hours and rejects out of range`() {
        assertEquals(LocalTime.of(7, 5), SleepEditCalculator.parseTime("7:05"))
        assertEquals(LocalTime.of(23, 59), SleepEditCalculator.parseTime("23:59"))
        assertNull(SleepEditCalculator.parseTime("24:00"))
    }
}
