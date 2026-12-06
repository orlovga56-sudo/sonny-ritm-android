package ru.sonnyritm.app.domain.backup

import kotlinx.serialization.Serializable

/**
 * Versioned, self-describing JSON backup. The format name and integer version
 * let future releases migrate old files safely instead of guessing.
 */
@Serializable
data class BackupFile(
    val format: String = BackupCodec.FORMAT,
    val version: Int = BackupCodec.CURRENT_VERSION,
    val exportedAt: Long = 0,
    val appVersion: String = "",
    val nights: List<BackupNight> = emptyList(),
    val alarms: List<BackupAlarm> = emptyList(),
    val wellbeing: List<BackupWellbeing> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
)

@Serializable
data class BackupNight(
    val date: String,
    val bedTime: Long,
    val wakeTime: Long,
    val lastActivity: Long? = null,
    val inactivityMinutes: Int = 0,
    val estimatedSleepMinutes: Int? = null,
    val awakenings: Int = 0,
    val confidence: String = "NONE",
    val source: String = "MANUAL",
    val note: String = "",
    val deepSleepMinutes: Int? = null,
    val remSleepMinutes: Int? = null,
    val lightSleepMinutes: Int? = null,
    val manuallyEdited: Boolean = false,
    val intervals: List<BackupInterval> = emptyList(),
)

@Serializable
data class BackupInterval(val start: Long, val end: Long)

@Serializable
data class BackupAlarm(
    val hour: Int,
    val minute: Int,
    val label: String = "Подъём",
    val daysMask: Int = 0,
    val soundKey: String = "dawn_light",
    val volume: Float = 0.9f,
    val louder: Boolean = false,
    val fallbackSoundKey: String = "dawn_light",
    val gradual: Boolean = true,
    val windowMinutes: Int = 0,
    val enabled: Boolean = true,
    val repeatWeekly: Boolean = true,
    val snoozeMinutes: Int = 10,
    val lastTriggered: Long? = null,
)

@Serializable
data class BackupWellbeing(
    val date: String,
    val score: Int,
    val note: String = "",
)

@Serializable
data class BackupSettings(
    val onboardingComplete: Boolean = false,
    val displayName: String = "",
    val sleepLatencyMinutes: Int = 15,
    val teenMode: Boolean = false,
    val healthConnectEnabled: Boolean = false,
    val useAutomaticTracking: Boolean = true,
    val morningPlan: String = "",
    val alarmDefaultSoundKey: String = "dawn_light",
    val alarmDefaultVolume: Float = 0.9f,
    val alarmDefaultLouder: Boolean = false,
    val alarmDefaultFallbackSoundKey: String = "dawn_light",
    // Sleep plan (v1.4.4+). Old backups without these fields fall back to the
    // same safe defaults as a fresh install: 8 h, no manual bedtime, reminder off.
    val sleepPlanDesiredMinutes: Int = 480,
    val sleepPlanBedtimeMinutes: Int? = null,
    val eveningReminderEnabled: Boolean = false,
    val eveningReminderMinutesBeforeSleep: Int = 10,
    /** Per-weekday overrides in the compact [WeeklySleepPlan.encode] form. */
    val weeklySleepPlan: String = "",
    // `UserSettings.manualSleepStartedAt` is intentionally not backed up: it is
    // a transient "sleep started" marker. Restoring an old value could create
    // an implausibly long manual sleep, so the current value is left untouched.
)

data class BackupSummary(
    val nightsImported: Int = 0,
    val nightsSkipped: Int = 0,
    val alarmsImported: Int = 0,
    val alarmsSkipped: Int = 0,
    val wellbeingImported: Int = 0,
    val wellbeingSkipped: Int = 0,
    val settingsRestored: Boolean = false,
)
