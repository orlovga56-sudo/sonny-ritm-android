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
    /**
     * The last real screen interaction before sleep started. Never the start of
     * the first screen-off interval: that is bedtime, not activity.
     */
    val lastActivity: Instant?,
    val intervals: List<SleepInterval>,
    val inactivityMinutes: Int,
    val estimatedSleepMinutes: Int?,
    val awakenings: Int,
    val confidence: SleepConfidence,
    val reason: String? = null,
    /**
     * Set when the screen is still off at the end of the observation window.
     * Such an interval is never closed with an invented wake-up time.
     */
    val unfinishedSince: Instant? = null,
) {
    /**
     * A night is only saved automatically when the final wake-up is confirmed.
     * If the screen is still off at the end of the window, the last completed
     * interval is not proof that the user woke up for good, so the night must
     * stay a partial result and can only be completed by hand.
     */
    val hasReliableData: Boolean
        get() = confidence != SleepConfidence.NONE &&
            bedTime != null &&
            wakeTime != null &&
            unfinishedSince == null
}

/**
 * Separates every completed screen-off period. A single "night" is deliberately
 * not merged: every awakening remains a separate interval.
 *
 * Important rules:
 * - only SCREEN_ON / KEYGUARD_HIDDEN events close an interval; the 12:00 window
 *   boundary is not treated as a wake-up;
 * - an interval that is still open at the end is reported as unfinished: the
 *   completed intervals are kept for a partial view, but the night is not
 *   reliable and is not saved automatically because the final wake-up is
 *   unconfirmed;
 * - duplicate and out-of-order events are tolerated by sorting and de-duplicating
 *   them before replaying the timeline.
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

        val sorted = events
            .filter { it.at <= cutoff }
            .filter { it.at >= windowStart.minusSeconds(6 * 3600) }
            .distinctBy { it.at to it.type }
            .sortedBy { it.at }

        val closed = mutableListOf<SleepInterval>()
        var open: Instant? = null
        var lastInteraction: Instant? = null

        for (event in sorted) {
            when (event.type) {
                ScreenEventType.SCREEN_OFF, ScreenEventType.KEYGUARD_SHOWN -> {
                    if (open == null) open = event.at
                }
                ScreenEventType.SCREEN_ON, ScreenEventType.KEYGUARD_HIDDEN -> {
                    lastInteraction = event.at
                    val start = open
                    if (start != null && event.at.isAfter(start)) {
                        closed += SleepInterval(start, event.at)
                    }
                    open = null
                }
            }
        }

        val unfinishedSince = open
        val intervals = closed
            .filter { it.start >= windowStart && it.start <= windowEnd }
            .filter { it.minutes >= 10 }
            .sortedBy { it.start }

        if (sorted.isEmpty() || intervals.isEmpty()) {
            val reason = when {
                sorted.isEmpty() -> "Нет системных событий экрана за прошедшую ночь."
                unfinishedSince != null ->
                    "Экран выключен, но система не зафиксировала пробуждение. Время пробуждения не придумывается."
                else -> "Не найдено ни одного завершённого периода сна."
            }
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
                reason = reason,
                unfinishedSince = unfinishedSince,
            )
        }

        val total = intervals.sumOf { it.minutes }
        val first = intervals.first()
        val last = intervals.last()
        // The last interaction that happened before the first sleep interval.
        val activityBeforeSleep = sorted
            .filter {
                (it.type == ScreenEventType.SCREEN_ON || it.type == ScreenEventType.KEYGUARD_HIDDEN) &&
                    !it.at.isAfter(first.start)
            }
            .maxOfOrNull { it.at }
            ?: lastInteraction?.takeIf { it.isBefore(first.start) }

        // An open screen-off period at the end means the final wake-up is not
        // confirmed. Keep the completed intervals for a partial view, but never
        // present the last completed screen-on as the final wake-up and never
        // save the night as a finished, reliable one.
        if (unfinishedSince != null) {
            return SleepDetectionResult(
                date = today,
                bedTime = first.start,
                wakeTime = null,
                lastActivity = activityBeforeSleep,
                intervals = intervals,
                inactivityMinutes = total,
                estimatedSleepMinutes = null,
                awakenings = (intervals.size - 1).coerceAtLeast(0),
                confidence = SleepConfidence.NONE,
                reason = "Экран остаётся выключенным, поэтому окончательное пробуждение не подтверждено. " +
                    "Показаны только завершённые интервалы; ночь не сохранена как завершённая. " +
                    "Время пробуждения можно внести вручную.",
                unfinishedSince = unfinishedSince,
            )
        }

        if (total < 90) {
            return SleepDetectionResult(
                date = today,
                bedTime = first.start,
                wakeTime = last.end,
                lastActivity = activityBeforeSleep,
                intervals = intervals,
                inactivityMinutes = total,
                estimatedSleepMinutes = null,
                awakenings = (intervals.size - 1).coerceAtLeast(0),
                confidence = SleepConfidence.NONE,
                reason = "Недостаточно данных: завершённая неактивность экрана короче 90 минут.",
                unfinishedSince = unfinishedSince,
            )
        }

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
            lastActivity = activityBeforeSleep,
            intervals = intervals,
            inactivityMinutes = total,
            estimatedSleepMinutes = estimated.takeIf { confidence != SleepConfidence.NONE },
            awakenings = (intervals.size - 1).coerceAtLeast(0),
            confidence = confidence,
            reason = if (confidence == SleepConfidence.NONE) "Слишком короткий период неактивности." else null,
            unfinishedSince = unfinishedSince,
        )
    }
}
