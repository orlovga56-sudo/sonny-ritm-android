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

/**
 * Per-weekday sleep plan. A null field means "inherit the shared plan", so a
 * user who only set the v1.4.4 shared plan keeps exactly that for every day.
 */
data class DaySleepPlan(
    val desiredSleepMinutes: Int? = null,
    val bedtimeMinutes: Int? = null,
    val eveningReminderEnabled: Boolean? = null,
    val eveningReminderMinutesBeforeSleep: Int? = null,
) {
    val isEmpty: Boolean
        get() = desiredSleepMinutes == null && bedtimeMinutes == null &&
            eveningReminderEnabled == null && eveningReminderMinutesBeforeSleep == null

    /** Resolves this day against the shared plan. */
    fun resolve(shared: SleepPlan): SleepPlan = SleepPlan(
        desiredSleepMinutes = desiredSleepMinutes ?: shared.desiredSleepMinutes,
        bedtimeMinutes = bedtimeMinutes ?: shared.bedtimeMinutes,
        eveningReminderEnabled = eveningReminderEnabled ?: shared.eveningReminderEnabled,
        eveningReminderMinutesBeforeSleep = eveningReminderMinutesBeforeSleep ?: shared.eveningReminderMinutesBeforeSleep,
    )
}

/** The seven weekday plans keyed by ISO day-of-week (Monday = 1 … Sunday = 7). */
data class WeeklySleepPlan(val days: Map<Int, DaySleepPlan> = emptyMap()) {
    fun forDay(isoDayOfWeek: Int): DaySleepPlan = days[isoDayOfWeek] ?: DaySleepPlan()

    /** The effective plan for [isoDayOfWeek] after inheriting the shared values. */
    fun resolve(isoDayOfWeek: Int, shared: SleepPlan): SleepPlan = forDay(isoDayOfWeek).resolve(shared)

    fun with(isoDayOfWeek: Int, plan: DaySleepPlan): WeeklySleepPlan {
        require(isoDayOfWeek in 1..7) { "ISO day of week must be 1..7" }
        val next = days.toMutableMap()
        if (plan.isEmpty) next.remove(isoDayOfWeek) else next[isoDayOfWeek] = plan
        return WeeklySleepPlan(next)
    }

    /** Compact "1:480|2:480,1380" style encoding for DataStore and backups. */
    fun encode(): String = (1..7).mapNotNull { day ->
        val plan = days[day] ?: return@mapNotNull null
        if (plan.isEmpty) return@mapNotNull null
        listOf(
            day.toString(),
            plan.desiredSleepMinutes?.toString() ?: "",
            plan.bedtimeMinutes?.toString() ?: "",
            plan.eveningReminderEnabled?.let { if (it) "1" else "0" } ?: "",
            plan.eveningReminderMinutesBeforeSleep?.toString() ?: "",
        ).joinToString(":")
    }.joinToString("|")

    companion object {
        fun decode(raw: String?): WeeklySleepPlan {
            if (raw.isNullOrBlank()) return WeeklySleepPlan()
            val days = mutableMapOf<Int, DaySleepPlan>()
            raw.split('|').forEach { part ->
                val fields = part.split(':')
                if (fields.size != 5) return@forEach
                val day = fields[0].toIntOrNull()?.takeIf { it in 1..7 } ?: return@forEach
                val plan = DaySleepPlan(
                    desiredSleepMinutes = fields[1].toIntOrNull()?.takeIf { it in 240..600 },
                    bedtimeMinutes = fields[2].toIntOrNull()?.takeIf { it in 0..1439 },
                    eveningReminderEnabled = when (fields[3]) { "1" -> true; "0" -> false; else -> null },
                    eveningReminderMinutesBeforeSleep = fields[4].toIntOrNull()?.takeIf { it in 0..120 },
                )
                if (!plan.isEmpty) days[day] = plan
            }
            return WeeklySleepPlan(days)
        }
    }
}

data class SleepPlanTiming(
    val bedtime: Instant,
    val wakeEstimate: Instant,
    val minutesToBedtime: Long,
)

/**
 * Pure sleep-plan calculation. The bedtime is either the user override or the
 * wake-time estimate minus the desired sleep duration. Times are handled in
 * the given [zone] (the system zone by default) so daylight-saving transitions
 * are not distorted.
 */
object SleepPlanCalculator {
    /**
     * Resolves the bedtime for a [wakeTime]. With a manual [bedtimeOverrideMinutes]
     * the user's wall-clock time is placed on the **evening before** the wake,
     * i.e. the previous calendar day in [zone]. Example: wake 06:30 with a
     * 23:00 bedtime → 23:00 the day before, never 23:00 after the alarm.
     * Without an override the bedtime is simply wake − desired sleep.
     */
    fun bedtime(
        wakeTime: Instant,
        desiredSleepMinutes: Int,
        bedtimeOverrideMinutes: Int?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Instant {
        val override = bedtimeOverrideMinutes?.takeIf { it in 0..1439 }
        if (override != null) {
            val overrideLocal = LocalTime.of(override / 60, override % 60)
            return wakeTime.atZone(zone).toLocalDate()
                .minusDays(1)
                .atTime(overrideLocal)
                .atZone(zone)
                .toInstant()
        }
        return wakeTime.minusSeconds(desiredSleepMinutes * 60L)
    }

    fun minutesToBedtime(bedtime: Instant, now: Instant): Long {
        val diffMillis = bedtime.toEpochMilli() - now.toEpochMilli()
        return kotlin.math.max(0, diffMillis / 60_000L)
    }

    /**
     * ISO day of week (Mon = 1 … Sun = 7) of the **evening** the bedtime falls
     * on for a given [wakeTime]. The evening belongs to the previous calendar
     * day, so a Monday 06:30 alarm has a Sunday-evening bedtime.
     */
    fun bedtimeDayOfWeek(wakeTime: Instant, zone: ZoneId = ZoneId.systemDefault()): Int =
        wakeTime.atZone(zone).toLocalDate().minusDays(1).dayOfWeek.value

    /** The effective plan for the evening before [wakeTime]. */
    fun planForWake(wakeTime: Instant, weekly: WeeklySleepPlan, shared: SleepPlan, zone: ZoneId = ZoneId.systemDefault()): SleepPlan =
        weekly.resolve(bedtimeDayOfWeek(wakeTime, zone), shared)

    /**
     * Absolute wall-clock trigger of the evening reminder: [minutesBeforeSleep]
     * before [bedtime]. Returns null when the trigger is already in the past
     * (nothing to schedule — firing immediately would be a nag).
     */
    fun reminderTriggerEpochMs(bedtime: Instant, minutesBeforeSleep: Int, now: Instant): Long? {
        val trigger = bedtime.toEpochMilli() - minutesBeforeSleep.coerceAtLeast(0) * 60_000L
        return trigger.takeIf { it > now.toEpochMilli() }
    }

    fun formatClock(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
}
