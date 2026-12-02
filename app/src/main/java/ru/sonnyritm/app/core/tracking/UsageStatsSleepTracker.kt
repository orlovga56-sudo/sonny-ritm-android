package ru.sonnyritm.app.core.tracking

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.time.Instant

object UsageAccess {
    fun hasAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

class UsageStatsSleepTracker(
    private val context: Context,
    private val algorithm: SleepDetectionAlgorithm = SleepDetectionAlgorithm(),
) {
    fun hasAccess(): Boolean = UsageAccess.hasAccess(context)

    fun readEvents(from: Instant, to: Instant): List<ScreenEvent> {
        if (!hasAccess()) return emptyList()
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = manager.queryEvents(from.toEpochMilli(), to.toEpochMilli())
        val result = mutableListOf<ScreenEvent>()
        val usageEvent = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(usageEvent)
            val type = when (usageEvent.eventType) {
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> ScreenEventType.SCREEN_OFF
                UsageEvents.Event.SCREEN_INTERACTIVE -> ScreenEventType.SCREEN_ON
                UsageEvents.Event.KEYGUARD_SHOWN -> ScreenEventType.KEYGUARD_SHOWN
                UsageEvents.Event.KEYGUARD_HIDDEN -> ScreenEventType.KEYGUARD_HIDDEN
                else -> null
            }
            if (type != null) {
                result += ScreenEvent(Instant.ofEpochMilli(usageEvent.timeStamp), type)
            }
        }
        return result
    }

    fun detectLastNight(now: Instant, latencyMinutes: Int): SleepDetectionResult {
        val from = now.minusSeconds(30 * 3600)
        val events = readEvents(from, now)
        return algorithm.detect(events, now, latencyMinutes)
    }
}
