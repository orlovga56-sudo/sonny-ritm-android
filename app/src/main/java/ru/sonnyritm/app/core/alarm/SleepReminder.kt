package ru.sonnyritm.app.core.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import ru.sonnyritm.app.domain.model.SleepPlanCalculator
import java.time.Instant

/**
 * One-shot evening reminder that the user can enable in the sleep plan. It is
 * scheduled with the system inexact-alarm window on the **wall clock**
 * (RTC_WAKEUP): no exact-alarm permission is needed and the trigger survives
 * clock changes. Cancelled when the plan changes or when the user disables the
 * reminder.
 */
object SleepReminder {
    const val ACTION_SHOW = "ru.sonnyritm.app.SLEEP_REMINDER_SHOW"
    const val EXTRA_BEDTIME_EPOCH_MS = "bedtimeEpochMs"
    private const val REQUEST_CODE = 7003
    private const val TAG = "SleepReminder"
    /** Inexact window: the system may deliver the reminder up to this much later. */
    private const val WINDOW_MS = 10 * 60 * 1000L

    fun schedule(context: Context, atEpochMs: Long, bedtimeEpochMs: Long) {
        val intent = Intent(context, SleepReminderReceiver::class.java)
            .setAction(ACTION_SHOW)
            .putExtra(EXTRA_BEDTIME_EPOCH_MS, bedtimeEpochMs)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = context.getSystemService(AlarmManager::class.java)
        if (manager == null) {
            Log.e(TAG, "AlarmManager is unavailable; evening reminder not scheduled")
            return
        }
        try {
            // Wall-clock trigger, inexact window: no SCHEDULE_EXACT_ALARM needed.
            manager.setWindow(AlarmManager.RTC_WAKEUP, atEpochMs, WINDOW_MS, pending)
            Log.d(TAG, "Evening reminder scheduled at $atEpochMs (bedtime $bedtimeEpochMs)")
        } catch (e: SecurityException) {
            Log.e(TAG, "Evening reminder scheduling was denied", e)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule the evening reminder", e)
        }
    }

    fun cancel(context: Context) {
        val intent = Intent(context, SleepReminderReceiver::class.java).setAction(ACTION_SHOW)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        try {
            manager.cancel(pending)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to cancel the evening reminder", e)
        }
    }

    /**
     * Plans tonight's reminder [minutesBeforeSleep] before [bedtimeEpochMs].
     * Returns true when a reminder was actually scheduled; a trigger already in
     * the past is cancelled instead of fired immediately.
     */
    fun scheduleTonight(context: Context, bedtimeEpochMs: Long, minutesBeforeSleep: Int): Boolean {
        val trigger = SleepPlanCalculator.reminderTriggerEpochMs(
            bedtime = Instant.ofEpochMilli(bedtimeEpochMs),
            minutesBeforeSleep = minutesBeforeSleep,
            now = Instant.now(),
        )
        return if (trigger != null) {
            schedule(context, trigger, bedtimeEpochMs)
            true
        } else {
            cancel(context)
            false
        }
    }
}
