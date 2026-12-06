package ru.sonnyritm.app.presentation.settings

import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import java.time.Instant
import java.time.ZoneId

/**
 * Alarm facts that the diagnostics screen may honestly claim. Only enabled
 * alarms participate: a disabled record can keep an old PendingIntent token,
 * but it is not an active schedule.
 */
internal data class AlarmDiagnostics(
    val enabledAlarms: List<Alarm>,
    val enabledCount: Int,
    val nextTrigger: Instant?,
    val smartWakeConfigured: Boolean,
)

internal fun alarmDiagnostics(
    alarms: List<Alarm>,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): AlarmDiagnostics {
    val enabled = alarms.filter { it.enabled }
    return AlarmDiagnostics(
        enabledAlarms = enabled,
        enabledCount = enabled.size,
        nextTrigger = enabled.mapNotNull { AlarmMath.nextTrigger(it, now, zone) }.minOrNull(),
        smartWakeConfigured = enabled.any { it.gradual && it.windowMinutes > 0 },
    )
}
