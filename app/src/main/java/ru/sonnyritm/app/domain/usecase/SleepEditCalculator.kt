package ru.sonnyritm.app.domain.usecase

import ru.sonnyritm.app.domain.model.SleepConfidence
import ru.sonnyritm.app.domain.model.SleepInterval
import ru.sonnyritm.app.domain.model.SleepNight
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId

sealed interface SleepEditResult {
    data class Success(val night: SleepNight) : SleepEditResult
    data class Error(val message: String) : SleepEditResult
}

/**
 * Applies a manual time correction to a stored night.
 *
 * The record date is the wake-up date (the convention used by every importer),
 * so the wake instant is anchored to that date and the bedtime is the latest
 * matching clock time before it. This keeps the normal "22:45 -> 07:05" case
 * on the correct calendar days and also supports naps shorter than a day.
 *
 * Every derived value is recalculated in one place: duration, intervals,
 * awakenings and the manual-correction flag. Known sleep stages are dropped
 * because after moving the boundaries they can no longer be trusted.
 *
 * Time in bed is never turned into sleep: when the stored record has no real
 * intervals (for example a Health Connect session with stages but without
 * stage timestamps), the sleep duration becomes unknown instead of being
 * replaced by the new bed-to-wake window.
 */
object SleepEditCalculator {
    const val MIN_SLEEP_MINUTES = 5
    private const val MAX_SLEEP_MINUTES = 24 * 60
    private val timePattern = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

    fun edit(
        night: SleepNight,
        bedText: String,
        wakeText: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SleepEditResult {
        val bedLocal = parseTime(bedText)
            ?: return SleepEditResult.Error("Введите время засыпания в формате ЧЧ:ММ, например 22:45.")
        val wakeLocal = parseTime(wakeText)
            ?: return SleepEditResult.Error("Введите время пробуждения в формате ЧЧ:ММ, например 07:05.")

        val wake = night.date.atTime(wakeLocal).atZone(zone).toInstant()
        var bedDate = night.date
        var bed = bedDate.atTime(bedLocal).atZone(zone).toInstant()
        if (!bed.isBefore(wake)) {
            bedDate = bedDate.minusDays(1)
            bed = bedDate.atTime(bedLocal).atZone(zone).toInstant()
        }

        val minutes = Duration.between(bed, wake).toMinutes()
        if (minutes < MIN_SLEEP_MINUTES) {
            return SleepEditResult.Error("Сон не может длиться меньше $MIN_SLEEP_MINUTES минут. Проверьте время.")
        }
        if (minutes >= MAX_SLEEP_MINUTES) {
            return SleepEditResult.Error("Продолжительность должна быть меньше 24 часов. Проверьте даты и время.")
        }

        // Old intervals may fall outside the corrected window. Clip them and
        // merge only real overlaps; gaps between intervals remain awakenings.
        val clipped = night.intervals
            .mapNotNull { interval ->
                val start = maxOf(interval.start, bed)
                val end = minOf(interval.end, wake)
                if (end.isAfter(start)) SleepInterval(start, end) else null
            }
            .sortedBy { it.start }
        val intervals = mergeOverlaps(clipped)
        val hasIntervals = intervals.isNotEmpty()
        val sleepFromIntervals = intervals.sumOf { it.minutes }
        val note = appendManualNote(night.note)

        val corrected = night.copy(
            bedTime = bed,
            wakeTime = wake,
            lastActivity = night.lastActivity?.takeIf { it.isBefore(bed) },
            // Time in bed is known from the corrected boundaries, but it is not
            // sleep. Only real sleep intervals can prove the sleep duration.
            inactivityMinutes = if (hasIntervals) sleepFromIntervals else minutes.toInt(),
            estimatedSleepMinutes = if (hasIntervals) sleepFromIntervals else null,
            awakenings = if (hasIntervals) (intervals.size - 1).coerceAtLeast(0) else 0,
            confidence = if (hasIntervals) {
                if (night.confidence == SleepConfidence.NONE) SleepConfidence.LOW else night.confidence
            } else {
                SleepConfidence.LOW
            },
            intervals = intervals,
            note = note,
            deepSleepMinutes = null,
            remSleepMinutes = null,
            lightSleepMinutes = null,
            manuallyEdited = true,
        )
        return SleepEditResult.Success(corrected)
    }

    fun parseTime(text: String): LocalTime? {
        val value = text.trim()
        val match = timePattern.matchEntire(value) ?: return null
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        return runCatching { LocalTime.of(hour, minute) }.getOrNull()
    }

    private fun mergeOverlaps(intervals: List<SleepInterval>): List<SleepInterval> {
        if (intervals.isEmpty()) return emptyList()
        val result = mutableListOf<SleepInterval>()
        var current = intervals.first()
        for (next in intervals.drop(1)) {
            current = if (!next.start.isAfter(current.end)) {
                SleepInterval(current.start, maxOf(current.end, next.end))
            } else {
                result += current
                next
            }
        }
        result += current
        return result
    }

    private fun appendManualNote(note: String): String {
        if (note.contains("исправлено вручную", ignoreCase = true)) return note
        return listOf(note.trim(), "Время исправлено вручную.").filter { it.isNotEmpty() }.joinToString(" ")
    }
}
