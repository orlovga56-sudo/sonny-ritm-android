package ru.sonnyritm.app.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.sonnyritm.app.domain.model.SleepDataQuality
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class HealthSleepImporterTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 2)
    private val now = at(today, "09:00")

    private fun at(day: LocalDate, time: String) =
        day.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun session(
        start: String = "23:00",
        end: String = "07:00",
        stages: List<RawSleepStage> = emptyList(),
        startDay: LocalDate = today.minusDays(1),
        endDay: LocalDate = today,
    ) = RawSleepSession(at(startDay, start), at(endDay, end), stages, "com.example.health")

    private fun stage(from: String, to: String, type: RawSleepStageType): RawSleepStage {
        val fromDay = if (from.substringBefore(':').toInt() >= 18) today.minusDays(1) else today
        val toHour = to.substringBefore(':').toInt()
        val toDay = if (toHour >= 18) today.minusDays(1) else today
        val start = at(fromDay, from)
        val end = if (at(toDay, to) <= start) at(toDay.plusDays(1), to) else at(toDay, to)
        return RawSleepStage(start, end, type)
    }

    @Test
    fun `known stages are summed into sleep duration instead of time in bed`() {
        val result = HealthSleepImporter.build(
            session(
                stages = listOf(
                    stage("23:00", "00:30", RawSleepStageType.DEEP),
                    stage("00:30", "02:00", RawSleepStageType.REM),
                    stage("02:00", "06:00", RawSleepStageType.LIGHT),
                    stage("06:00", "07:00", RawSleepStageType.AWAKE),
                )
            ),
            now,
            zone,
        )
        assertNotNull(result)
        assertEquals(420, result!!.sleepMinutes)
        assertEquals(480, result.inBedMinutes)
        assertEquals(90, result.deepMinutes)
        assertEquals(90, result.remMinutes)
        assertEquals(240, result.lightMinutes)
        assertEquals(SleepDataQuality.HEALTH_STAGES, result.quality)
    }

    @Test
    fun `missing stages keep sleep duration unknown`() {
        val result = HealthSleepImporter.build(session(), now, zone)
        assertNotNull(result)
        assertNull(result!!.sleepMinutes)
        assertEquals(480, result.inBedMinutes)
        assertNull(result.deepMinutes)
        assertEquals(SleepDataQuality.IN_BED_ONLY, result.quality)
    }

    @Test
    fun `unfinished session is rejected`() {
        val unfinished = RawSleepSession(
            start = at(today.minusDays(1), "23:00"),
            end = now.plusSeconds(3600),
            stages = emptyList(),
            sourceLabel = "health",
        )
        assertNull(HealthSleepImporter.build(unfinished, now, zone))
    }

    @Test
    fun `daytime nap is rejected`() {
        val nap = RawSleepSession(
            start = at(today, "14:00"),
            end = at(today, "15:30"),
            stages = emptyList(),
            sourceLabel = "health",
        )
        assertNull(HealthSleepImporter.build(nap, now, zone))
    }

    @Test
    fun `too short and old sessions are rejected`() {
        assertNull(HealthSleepImporter.build(session(start = "06:00", end = "06:30"), now, zone))
        assertNull(
            HealthSleepImporter.build(
                RawSleepSession(
                    start = at(today.minusDays(1), "10:00"),
                    end = at(today.minusDays(1), "17:00"),
                    stages = emptyList(),
                    sourceLabel = "health",
                ),
                now,
                zone,
            )
        )
    }

    @Test
    fun `duplicate and overlapping stages are counted once`() {
        val result = HealthSleepImporter.build(
            session(
                stages = listOf(
                    stage("23:00", "01:00", RawSleepStageType.DEEP),
                    stage("00:00", "01:00", RawSleepStageType.DEEP),
                    stage("01:00", "02:00", RawSleepStageType.REM),
                )
            ),
            now,
            zone,
        )
        assertEquals(180, result!!.sleepMinutes)
        assertEquals(120, result.deepMinutes)
        assertEquals(60, result.remMinutes)
    }

    @Test
    fun `overlapping stages of different types are not double counted`() {
        val result = HealthSleepImporter.build(
            session(
                stages = listOf(
                    stage("23:00", "02:00", RawSleepStageType.LIGHT),
                    // Contradictory data from the source: the same hour is
                    // reported once as deep, once as REM and once as awake.
                    stage("00:00", "01:00", RawSleepStageType.DEEP),
                    stage("00:30", "01:30", RawSleepStageType.REM),
                    stage("00:45", "01:15", RawSleepStageType.AWAKE),
                )
            ),
            now,
            zone,
        )
        assertNotNull(result)
        // 23:00-00:00 light (60) + 00:00-00:45 deep (45) + 00:45-01:15 awake
        // (removed from sleep) + 01:15-01:30 rem (15) + 01:30-02:00 light (30).
        assertEquals(150, result!!.sleepMinutes)
        assertEquals(45, result.deepMinutes)
        assertEquals(15, result.remMinutes)
        assertEquals(90, result.lightMinutes)
        // Stage totals can never exceed the confirmed sleep duration.
        assertEquals(
            result.sleepMinutes,
            (result.deepMinutes ?: 0) + (result.remMinutes ?: 0) + (result.lightMinutes ?: 0),
        )
    }

    @Test
    fun `unknown and awake stages never become sleep`() {
        val result = HealthSleepImporter.build(
            session(
                stages = listOf(
                    stage("23:00", "01:00", RawSleepStageType.UNKNOWN),
                    stage("01:00", "03:00", RawSleepStageType.AWAKE),
                )
            ),
            now,
            zone,
        )
        assertNotNull(result)
        assertNull(result!!.sleepMinutes)
        assertNull(result.deepMinutes)
        assertNull(result.remMinutes)
        assertNull(result.lightMinutes)
        assertEquals(480, result.inBedMinutes)
        assertEquals(SleepDataQuality.IN_BED_ONLY, result.quality)
    }

    @Test
    fun `inverted stage is ignored and does not inflate sleep`() {
        val reversed = RawSleepStage(
            start = at(today, "05:00"),
            end = at(today, "04:00"),
            type = RawSleepStageType.DEEP,
        )
        val result = HealthSleepImporter.build(
            session(stages = listOf(reversed, stage("23:00", "00:00", RawSleepStageType.LIGHT))),
            now,
            zone,
        )
        assertEquals(60, result!!.sleepMinutes)
        assertEquals(60, result.lightMinutes)
        assertNull(result.deepMinutes)
    }

    @Test
    fun `stage duration is not trusted outside the session`() {
        val result = HealthSleepImporter.build(
            session(
                stages = listOf(
                    RawSleepStage(
                        start = at(today.minusDays(1), "21:00"),
                        end = at(today.minusDays(1), "23:30"),
                        type = RawSleepStageType.LIGHT,
                    )
                )
            ),
            now,
            zone,
        )
        // Only 23:00-23:30 is inside the session.
        assertEquals(30, result!!.lightMinutes)
        assertEquals(30, result.sleepMinutes)
    }

    @Test
    fun `local timezone determines the night window`() {
        val bangkok = ZoneId.of("Asia/Bangkok")
        val localNow = today.atTime(9, 0).atZone(bangkok).toInstant()
        val result = HealthSleepImporter.build(
            RawSleepSession(
                start = today.minusDays(1).atTime(23, 0).atZone(bangkok).toInstant(),
                end = today.atTime(7, 0).atZone(bangkok).toInstant(),
                stages = listOf(
                    RawSleepStage(
                        today.minusDays(1).atTime(23, 0).atZone(bangkok).toInstant(),
                        today.atTime(7, 0).atZone(bangkok).toInstant(),
                        RawSleepStageType.SLEEPING,
                    )
                ),
                sourceLabel = "health",
            ),
            localNow,
            bangkok,
        )
        assertNotNull(result)
        assertEquals(480, result!!.sleepMinutes)
        assertEquals(480, result.inBedMinutes)
    }
}
