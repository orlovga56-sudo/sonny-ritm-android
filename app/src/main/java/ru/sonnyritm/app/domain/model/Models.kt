package ru.sonnyritm.app.domain.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

enum class SleepSource { AUTO, MANUAL, HEALTH_CONNECT }

enum class SleepConfidence { NONE, LOW, MEDIUM, HIGH }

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
    val estimatedSleepMinutes: Int? = null,
    val awakenings: Int = 0,
    val confidence: SleepConfidence = SleepConfidence.NONE,
    val source: SleepSource = SleepSource.MANUAL,
    val intervals: List<SleepInterval> = emptyList(),
    val note: String = "",
)

data class Alarm(
    val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val label: String = "Подъём",
    val days: Set<DayOfWeek> = emptySet(),
    val soundKey: String = "dawn_light",
    val volume: Float = 0.8f,
    val vibrate: Boolean = true,
    val gradual: Boolean = true,
    val windowMinutes: Int = 0,
    val enabled: Boolean = true,
    val repeatWeekly: Boolean = true,
    val snoozeMinutes: Int = 10,
    val lastTriggered: Instant? = null,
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
)

enum class HealthAvailability { AVAILABLE, UPDATE_REQUIRED, NOT_INSTALLED, ERROR }

data class HealthSleepImport(
    val bedTime: Instant,
    val wakeTime: Instant,
    val deepMinutes: Int?,
    val remMinutes: Int?,
    val lightMinutes: Int?,
    val sourceLabel: String,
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

    fun dayMask(days: Set<DayOfWeek>): Int = days.fold(0) { acc, d -> acc or (1 shl (d.value - 1)) }

    fun daysFromMask(mask: Int): Set<DayOfWeek> =
        DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()
}
