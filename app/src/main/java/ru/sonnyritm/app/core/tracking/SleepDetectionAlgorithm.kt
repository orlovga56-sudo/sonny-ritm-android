package ru.sonnyritm.app.core.tracking

import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ScreenEventType { SCREEN_OFF, SCREEN_ON, KEYGUARD_SHOWN, KEYGUARD_HIDDEN }

data class ScreenEvent(val at: Instant, val type: ScreenEventType)

data class SleepDetectionResult(
    val date: LocalDate,
    val bedTime: Instant?,
    val wakeTime: Instant?,
    val lastActivity: Instant?,
    val intervals: List<SleepInterval>,
    val inactivityMinutes: Int,
    val estimatedSleepMinutes: Int?,
    val awakenings: Int,
    val confidence: SleepConfidence,
    val reason: String? = null,
) {
    val hasReliableData: Boolean get() = confidence != SleepConfidence.NONE && bedTime != null && wakeTime != null
}

/**
 * Separates every screen-off period. A single "night" is deliberately not merged:
 * every awakening remains a separate interval, and the result explicitly says
 * that sleep duration is approximate.
 */
class SleepDetectionAlgorithm(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun detect(
        events: List<ScreenEvent>,
        now: Instant,
        sleepLatencyMinutes: Int,
    ): SleepDetectionResult {
        val today = now.atZone(zone).toLocalDate()
        val windowStart = today.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
        val windowEnd = today.atTime(12, 0).atZone(zone).toInstant()
        val cutoff = minOf(now, windowEnd)

        val sorted = events.filter { it.at <= cutoff }.sortedBy { it.at }
        val raw = mutableListOf<SleepInterval>()
        var open: Instant? = null
        var sawScreenEvent = false

        for (event in sorted) {
            if (event.at < windowStart.minusSeconds(6 * 3600)) continue
            when (event.type) {
                ScreenEventType.SCREEN_OFF, ScreenEventType.KEYGUARD_SHOWN -> {
                    sawScreenEvent = true
                    if (open == null) open = event.at
                }
                ScreenEventType.SCREEN_ON, ScreenEventType.KEYGUARD_HIDDEN -> {
                    sawScreenEvent = true
                    val start = open
                    if (start != null && event.at.isAfter(start)) {
                        raw += SleepInterval(start, event.at)
                    }
                    open = null
                }
            }
        }
        if (open != null && now.atZone(zone).hour >= 5) {
            raw += SleepInterval(open!!, cutoff)
        }

        val intervals = raw
            .filter { it.start >= windowStart && it.start <= windowEnd }
            .filter { it.minutes >= 10 }
            .sortedBy { it.start }

        if (!sawScreenEvent || intervals.isEmpty()) {
            return SleepDetectionResult(
                date = today,
                bedTime = null,
                wakeTime = null,
                lastActivity = null,
                intervals = emptyList(),
                inactivityMinutes = 0,
                estimatedSleepMinutes = null,
                awakenings = 0,
                confidence = SleepConfidence.NONE,
                reason = "Нет достоверных системных событий экрана за прошедшую ночь.",
            )
        }

        val total = intervals.sumOf { it.minutes }
        if (total < 90) {
            return SleepDetectionResult(
                date = today,
                bedTime = intervals.first().start,
                wakeTime = intervals.last().end,
                lastActivity = intervals.first().start,
                intervals = intervals,
                inactivityMinutes = total,
                estimatedSleepMinutes = null,
                awakenings = (intervals.size - 1).coerceAtLeast(0),
                confidence = SleepConfidence.NONE,
                reason = "Недостаточно данных: неактивность экрана короче 90 минут.",
            )
        }

        val first = intervals.first()
        val last = intervals.last()
        val estimated = (total - sleepLatencyMinutes.coerceAtLeast(0)).coerceAtLeast(0)
        val confidence = when {
            total >= 5 * 60 -> SleepConfidence.MEDIUM
            total >= 2 * 60 -> SleepConfidence.LOW
            else -> SleepConfidence.NONE
        }
        return SleepDetectionResult(
            date = today,
            bedTime = first.start,
            wakeTime = last.end,
            lastActivity = first.start,
            intervals = intervals,
            inactivityMinutes = total,
            estimatedSleepMinutes = estimated.takeIf { confidence != SleepConfidence.NONE },
            awakenings = (intervals.size - 1).coerceAtLeast(0),
            confidence = confidence,
            reason = if (confidence == SleepConfidence.NONE) "Слишком короткий период неактивности." else null,
        )
    }
}
