package ru.sonnyritm.app.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * User-configured sleep preparation plan. Everything here is a personal
 * estimate, not a medical recommendation: the app never claims to know the real
 * sleep phase timing.
 */
data class SleepPlan(
    val desiredSleepMinutes: Int = 480,
    val bedtimeMinutes: Int? = null,
    val eveningReminderEnabled: Boolean = false,
    val eveningReminderMinutesBeforeSleep: Int = 10,
)

data class SleepPlanTiming(
    val bedtime: Instant,
    val wakeEstimate: Instant,
    val minutesToBedtime: Long,
)

/**
 * Pure sleep-plan calculation. The bedtime is either the user override or the
 * wake-time estimate minus the desired sleep duration. Times are handled in
 * the system zone so daylight-saving transitions are not distorted.
 */
object SleepPlanCalculator {
    fun bedtime(wakeTime: Instant, desiredSleepMinutes: Int, bedtimeOverrideMinutes: Int?): Instant {
        val override = bedtimeOverrideMinutes?.takeIf { it in 0..1439 }
        if (override != null) {
            val zone = ZoneId.systemDefault()
            return wakeTime.atZone(zone).toLocalDate()
                .atStartOfDay(zone)
                .plusMinutes(override.toLong())
                .toInstant()
        }
        return wakeTime.minusSeconds(desiredSleepMinutes * 60L)
    }

    fun minutesToBedtime(bedtime: Instant, now: Instant): Long =
        ((bedtime.epochSecond - now.epochSecond) / 60L).coerceAtLeast(0L)

    fun formatClock(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
}
