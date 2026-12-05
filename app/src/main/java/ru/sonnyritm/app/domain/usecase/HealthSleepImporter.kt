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

        val resolved = resolveMinutes(clipped, inBedMinutes)

        return HealthSleepImport(
            bedTime = session.start,
            wakeTime = session.end,
            sleepMinutes = resolved.sleepMinutes.takeIf { it > 0 },
            inBedMinutes = inBedMinutes,
            deepMinutes = resolved.deepMinutes.takeIf { it > 0 },
            remMinutes = resolved.remMinutes.takeIf { it > 0 },
            lightMinutes = resolved.lightMinutes.takeIf { it > 0 },
            sourceLabel = session.sourceLabel,
        )
    }

    private data class ResolvedMinutes(
        val sleepMinutes: Int,
        val deepMinutes: Int,
        val remMinutes: Int,
        val lightMinutes: Int,
    )

    /**
     * Builds a disjoint timeline so contradictory, overlapping stage records
     * cannot be counted twice. If a source reports different stages for the
     * same instant, the more specific/safer stage wins: AWAKE first (it removes
     * time from sleep), then DEEP, REM, LIGHT and generic SLEEPING. UNKNOWN is
     * never counted as sleep.
     *
     * The resulting deep+REM+light sum can never exceed the sleep total, and the
     * sleep total can never exceed time in bed.
     */
    private fun resolveMinutes(stages: List<RawSleepStage>, inBedMinutes: Int): ResolvedMinutes {
        if (stages.isEmpty()) return ResolvedMinutes(0, 0, 0, 0)

        val boundaries = stages
            .flatMap { listOf(it.start, it.end) }
            .distinct()
            .sorted()

        var deepSeconds = 0L
        var remSeconds = 0L
        var lightSeconds = 0L
        var genericSleepSeconds = 0L

        for (index in 0 until boundaries.size - 1) {
            val segmentStart = boundaries[index]
            val segmentEnd = boundaries[index + 1]
            if (!segmentEnd.isAfter(segmentStart)) continue

            // Boundaries contain every stage edge, so an overlapping stage
            // covers the whole segment.
            val winner = stages
                .asSequence()
                .filter { !it.start.isAfter(segmentStart) && !it.end.isBefore(segmentEnd) }
                .minByOrNull { priority(it.type) }
                ?.type
                ?: continue

            val seconds = Duration.between(segmentStart, segmentEnd).seconds
            when (winner) {
                RawSleepStageType.DEEP -> deepSeconds += seconds
                RawSleepStageType.REM -> remSeconds += seconds
                RawSleepStageType.LIGHT -> lightSeconds += seconds
                RawSleepStageType.SLEEPING -> genericSleepSeconds += seconds
                RawSleepStageType.AWAKE, RawSleepStageType.UNKNOWN -> Unit
            }
        }

        val sleepMinutes = ((deepSeconds + remSeconds + lightSeconds + genericSleepSeconds) / 60L)
            .toInt()
            .coerceAtMost(inBedMinutes)
        return ResolvedMinutes(
            sleepMinutes = sleepMinutes,
            deepMinutes = (deepSeconds / 60L).toInt(),
            remMinutes = (remSeconds / 60L).toInt(),
            lightMinutes = (lightSeconds / 60L).toInt(),
        )
    }

    private fun priority(type: RawSleepStageType): Int = when (type) {
        RawSleepStageType.AWAKE -> 0
        RawSleepStageType.DEEP -> 1
        RawSleepStageType.REM -> 2
        RawSleepStageType.LIGHT -> 3
        RawSleepStageType.SLEEPING -> 4
        RawSleepStageType.UNKNOWN -> 5
    }
}
