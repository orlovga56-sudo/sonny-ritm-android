package ru.sonnyritm.app.domain.usecase

import ru.sonnyritm.app.domain.model.HealthSleepImport
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

enum class RawSleepStageType { DEEP, REM, LIGHT, SLEEPING, AWAKE, UNKNOWN }

data class RawSleepStage(
    val start: Instant,
    val end: Instant,
    val type: RawSleepStageType,
)

/** A source-agnostic sleep session, so the import rules are unit-testable. */
data class RawSleepSession(
    val start: Instant,
    val end: Instant,
    val stages: List<RawSleepStage>,
    val sourceLabel: String,
)

/**
 * Turns a Health Connect sleep session into a night record without inventing
 * data:
 * - only finished sessions that end inside the previous night window qualify;
 * - sleep duration is the union of known sleep stages, not the time in bed;
 * - when the source has no stages, the sleep duration stays unknown;
 * - duplicate/overlapping stages are counted once.
 */
object HealthSleepImporter {
    const val MIN_SESSION_MINUTES = 60
    private const val MAX_SESSION_MINUTES = 24 * 60
    private const val FUTURE_TOLERANCE_SECONDS = 120L

    fun build(
        session: RawSleepSession,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HealthSleepImport? {
        if (!session.end.isAfter(session.start)) return null
        if (session.end.isAfter(now.plusSeconds(FUTURE_TOLERANCE_SECONDS))) return null

        val inBedMinutes = Duration.between(session.start, session.end).toMinutes().toInt()
        if (inBedMinutes < MIN_SESSION_MINUTES || inBedMinutes >= MAX_SESSION_MINUTES) return null

        val today = now.atZone(zone).toLocalDate()
        val windowStart = today.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
        val windowEnd = today.atTime(12, 0).atZone(zone).toInstant()
        // A daytime nap or an old record must not be imported as "last night".
        if (session.end.isBefore(windowStart) || session.end.isAfter(windowEnd)) return null
        if (session.start.isAfter(windowEnd)) return null

        val clipped = session.stages.mapNotNull { stage ->
            if (!stage.end.isAfter(stage.start)) return@mapNotNull null
            val start = maxOf(stage.start, session.start)
            val end = minOf(stage.end, session.end)
            if (end.isAfter(start)) RawSleepStage(start, end, stage.type) else null
        }

        val deep = unionMinutes(clipped.filter { it.type == RawSleepStageType.DEEP })
        val rem = unionMinutes(clipped.filter { it.type == RawSleepStageType.REM })
        val light = unionMinutes(clipped.filter { it.type == RawSleepStageType.LIGHT })
        val sleep = unionMinutes(
            clipped.filter {
                it.type == RawSleepStageType.DEEP ||
                    it.type == RawSleepStageType.REM ||
                    it.type == RawSleepStageType.LIGHT ||
                    it.type == RawSleepStageType.SLEEPING
            }
        )

        return HealthSleepImport(
            bedTime = session.start,
            wakeTime = session.end,
            sleepMinutes = sleep.takeIf { it > 0 }?.coerceAtMost(inBedMinutes),
            inBedMinutes = inBedMinutes,
            deepMinutes = deep.takeIf { it > 0 },
            remMinutes = rem.takeIf { it > 0 },
            lightMinutes = light.takeIf { it > 0 },
            sourceLabel = session.sourceLabel,
        )
    }

    private fun unionMinutes(stages: List<RawSleepStage>): Int {
        if (stages.isEmpty()) return 0
        val sorted = stages.sortedBy { it.start }
        var total = 0L
        var currentStart = sorted.first().start
        var currentEnd = sorted.first().end
        for (stage in sorted.drop(1)) {
            if (!stage.start.isAfter(currentEnd)) {
                if (stage.end.isAfter(currentEnd)) currentEnd = stage.end
            } else {
                total += Duration.between(currentStart, currentEnd).toMinutes()
                currentStart = stage.start
                currentEnd = stage.end
            }
        }
        total += Duration.between(currentStart, currentEnd).toMinutes()
        return total.toInt()
    }
}
