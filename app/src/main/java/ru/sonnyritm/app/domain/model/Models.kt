package ru.sonnyritm.app.domain.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate

enum class SleepSource { AUTO, MANUAL, HEALTH_CONNECT }

enum class SleepConfidence { NONE, LOW, MEDIUM, HIGH }

/**
 * How much the app really knows about a night. It is derived from the stored
 * data, so the UI can never show "sleep duration" when only time in bed is
 * known.
 */
enum class SleepDataQuality { NONE, SCREEN_ESTIMATE, MANUAL_ESTIMATE, IN_BED_ONLY, HEALTH_STAGES }

data class SleepInterval(
    val start: Instant,
    val end: Instant,
) {
    val minutes: Int get() = ((end.toEpochMilli() - start.toEpochMilli()) / 60_000L).toInt().coerceAtLeast(0)
}

data class SleepNight(
    val id: Long = 0,
    val date: LocalDate,
    val bedTime: Instant,
    val wakeTime: Instant,
    val lastActivity: Instant? = null,
    val inactivityMinutes: Int = 0,
    /**
     * Actual sleep duration when it is known. `null` means the source only
     * provided time in bed; the UI must show [inBedMinutes] instead of
     * inventing a sleep duration.
     */
    val estimatedSleepMinutes: Int? = null,
    val awakenings: Int = 0,
    val confidence: SleepConfidence = SleepConfidence.NONE,
    val source: SleepSource = SleepSource.MANUAL,
    val intervals: List<SleepInterval> = emptyList(),
    val note: String = "",
    val deepSleepMinutes: Int? = null,
    val remSleepMinutes: Int? = null,
    val lightSleepMinutes: Int? = null,
    /** True when the user corrected the times of this record by hand. */
    val manuallyEdited: Boolean = false,
) {
    val inBedMinutes: Int
        get() = ((wakeTime.toEpochMilli() - bedTime.toEpochMilli()) / 60_000L).toInt().coerceAtLeast(0)

    val hasStageData: Boolean
        get() = deepSleepMinutes != null || remSleepMinutes != null || lightSleepMinutes != null

    val dataQuality: SleepDataQuality
        get() = when {
            estimatedSleepMinutes == null && source == SleepSource.HEALTH_CONNECT -> SleepDataQuality.IN_BED_ONLY
            estimatedSleepMinutes == null -> SleepDataQuality.NONE
            hasStageData -> SleepDataQuality.HEALTH_STAGES
            manuallyEdited || source == SleepSource.MANUAL -> SleepDataQuality.MANUAL_ESTIMATE
            else -> SleepDataQuality.SCREEN_ESTIMATE
        }
}

data class Alarm(
    val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val label: String = "Подъём",
    val days: Set<DayOfWeek> = emptySet(),
    val soundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    val volume: Float = 0.9f,
    /** Optional +6 dB loudness enhancement; never raises the system volume. */
    val louder: Boolean = false,
    /** Built-in melody that plays when the primary melody is unavailable. */
    val fallbackSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    val gradual: Boolean = true,
    val windowMinutes: Int = 0,
    val enabled: Boolean = true,
    val repeatWeekly: Boolean = true,
    val snoozeMinutes: Int = 10,
    val lastTriggered: Instant? = null,
    /** Internal generation of the schedule; used to drop stale alarm events. */
    val scheduleRevision: Long = 0L,
) {
    val timeText: String get() = "%02d:%02d".format(hour, minute)
}

data class Wellbeing(
    val date: LocalDate,
    val score: Int,
    val note: String = "",
)

data class SleepStats(
    val nights: Int = 0,
    val avgSleepMinutes: Int? = null,
    val avgBedMinutes: Int? = null,
    val avgWakeMinutes: Int? = null,
    val avgInactivityMinutes: Int? = null,
    val avgAwakenings: Double? = null,
    val avgWellbeing: Double? = null,
    val regularityMinutes: Int? = null,
    val nightsWithData: Int = 0,
)

data class Recommendation(
    val title: String,
    val body: String,
    val kind: Kind,
) {
    enum class Kind { RHYTHM, SCREEN, EVENING, MORNING, COMFORT }
}

data class UserSettings(
    val onboardingComplete: Boolean = false,
    val displayName: String = "",
    val sleepLatencyMinutes: Int = 15,
    val teenMode: Boolean = false,
    val manualSleepStartedAt: Long? = null,
    val healthConnectEnabled: Boolean = false,
    val useAutomaticTracking: Boolean = true,
    val morningPlan: String = "",
    /** Melody used only when a new alarm is created. Existing alarms keep theirs. */
    val alarmDefaultSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    val alarmDefaultVolume: Float = 0.9f,
    val alarmDefaultLouder: Boolean = false,
    /** Built-in fallback melody used when an alarm's primary melody is missing. */
    val alarmDefaultFallbackSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
    // Personal sleep preparation plan (not a medical recommendation).
    val sleepPlanDesiredMinutes: Int = 480,
    val sleepPlanBedtimeMinutes: Int? = null,
    val eveningReminderEnabled: Boolean = false,
    val eveningReminderMinutesBeforeSleep: Int = 10,
    /** Per-weekday overrides; a day absent here inherits the shared plan above. */
    val weeklySleepPlan: WeeklySleepPlan = WeeklySleepPlan(),
) {
    /** Shared plan as a [SleepPlan] value object. */
    val sharedSleepPlan: SleepPlan
        get() = SleepPlan(sleepPlanDesiredMinutes, sleepPlanBedtimeMinutes, eveningReminderEnabled, eveningReminderMinutesBeforeSleep)

    /** Effective plan for the evening before [wakeTime]. */
    fun sleepPlanFor(wakeTime: Instant, zone: ZoneId = ZoneId.systemDefault()): SleepPlan =
        SleepPlanCalculator.planForWake(wakeTime, weeklySleepPlan, sharedSleepPlan, zone)
}

enum class HealthAvailability { AVAILABLE, UPDATE_REQUIRED, NOT_INSTALLED, ERROR }

data class HealthSleepImport(
    val bedTime: Instant,
    val wakeTime: Instant,
    /** Sum of known sleep stages. `null` when the source supplied no stages. */
    val sleepMinutes: Int?,
    val inBedMinutes: Int,
    val deepMinutes: Int?,
    val remMinutes: Int?,
    val lightMinutes: Int?,
    val sourceLabel: String,
) {
    val hasStages: Boolean get() = deepMinutes != null || remMinutes != null || lightMinutes != null
    val quality: SleepDataQuality
        get() = if (hasStages) SleepDataQuality.HEALTH_STAGES else SleepDataQuality.IN_BED_ONLY
}

enum class HealthImportStatus { IMPORTED, UPDATED, SKIPPED, NO_DATA, NOT_AVAILABLE }

data class HealthImportOutcome(
    val status: HealthImportStatus,
    val import: HealthSleepImport? = null,
    val reason: String? = null,
)

data class WakeSchedule(
    val wakeAt: Instant,
    val mainAt: Instant,
    val rampMillis: Long,
)

object AlarmMath {
    fun nextTrigger(alarm: Alarm, now: Instant, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Instant? {
        if (!alarm.enabled) return null
        val zoned = now.atZone(zone)
        for (offset in 0..7) {
            val date = zoned.toLocalDate().plusDays(offset.toLong())
            if (alarm.repeatWeekly && alarm.days.isNotEmpty() && date.dayOfWeek !in alarm.days) continue
            val candidate = date.atTime(alarm.hour, alarm.minute).atZone(zone).toInstant()
            if (candidate.isAfter(now)) return candidate
        }
        return null
    }

    /**
     * Soft wake must start [Alarm.windowMinutes] before the main alarm.
     * If the user sets an alarm that is already inside the window, wake starts
     * immediately and ramps for the remaining time, so it still reaches the
     * target volume by the main trigger.
     */
    fun wakeSchedule(
        alarm: Alarm,
        now: Instant,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): WakeSchedule? {
        if (!alarm.enabled || !alarm.gradual || alarm.windowMinutes <= 0) return null
        val main = nextTrigger(alarm, now, zone) ?: return null
        val wakeAt = main.minusSeconds(alarm.windowMinutes * 60L)
        return if (wakeAt.isAfter(now)) {
            WakeSchedule(wakeAt, main, alarm.windowMinutes * 60_000L)
        } else {
            val remaining = main.toEpochMilli() - now.toEpochMilli()
            WakeSchedule(now, main, remaining.coerceAtLeast(10_000L))
        }
    }

    /**
     * A wake broadcast is only valid if the alarm still exists, is enabled,
     * still has Smart Wake enabled and the broadcast is inside its wake window.
     * A stale PendingIntent (changed time, deleted alarm, reboot) must not play.
     */
    fun isWakeDue(
        alarm: Alarm,
        now: Instant,
        zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    ): Boolean {
        if (!alarm.enabled || !alarm.gradual || alarm.windowMinutes <= 0) return false
        val main = nextTrigger(alarm, now, zone) ?: return false
        val wakeAt = main.minusSeconds(alarm.windowMinutes * 60L)
        val earliest = wakeAt.minusSeconds(120)
        return !now.isBefore(earliest) && now.isBefore(main)
    }

    /**
     * A broadcast created before a schedule change carries the revision that was
     * current at that moment. After an edit of the alarm the stored revision is
     * bumped, so an event carrying a different revision is stale and must be
     * ignored instead of firing based on assumptions.
     */
    fun isEventStale(intentRevision: Long, alarm: Alarm): Boolean = intentRevision != alarm.scheduleRevision

    enum class FireEventCheck { ACCEPTED, MISSING_DATA, STALE_REVISION, OUT_OF_WINDOW }

    /**
     * Validates a main-fire broadcast before any database write.
     *
     * A missing extra is never treated as revision 0 or "now": such an event
     * must be rejected instead of becoming accidentally valid. The delivery
     * window is deliberately generous because AlarmManager may deliver late
     * after Doze, but an event from a previous week or one from a changed clock
     * far in the future is not a normal delayed alarm.
     */
    fun checkMainFireEvent(
        alarm: Alarm,
        hasRevision: Boolean,
        intentRevision: Long,
        hasTriggerAt: Boolean,
        triggerAtMillis: Long,
        nowMillis: Long,
        maxDelayMs: Long = 24 * 60 * 60 * 1000L,
        maxEarlyMs: Long = 15 * 60 * 1000L,
    ): FireEventCheck {
        if (!hasRevision || !hasTriggerAt || triggerAtMillis <= 0L) return FireEventCheck.MISSING_DATA
        if (isEventStale(intentRevision, alarm)) return FireEventCheck.STALE_REVISION
        if (triggerAtMillis < nowMillis - maxDelayMs) return FireEventCheck.OUT_OF_WINDOW
        if (triggerAtMillis > nowMillis + maxEarlyMs) return FireEventCheck.OUT_OF_WINDOW
        return FireEventCheck.ACCEPTED
    }

    fun dayMask(days: Set<DayOfWeek>): Int = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }

    fun daysFromMask(mask: Int): Set<DayOfWeek> =
        DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()
}
