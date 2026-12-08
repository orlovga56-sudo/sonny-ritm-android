package ru.sonnyritm.app.core.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.Instant

/**
 * Bounded retry mechanism for an alarm occurrence that was delivered by
 * AlarmManager but whose sound could not be confirmed.
 *
 * It deliberately uses AlarmManager and not WorkManager: the whole point is to
 * stay close to the scheduled time, and a deferrable background job has no such
 * guarantee. The retry is a separate PendingIntent keyed by the event, so it
 * survives process death and can be cancelled as soon as playback is confirmed.
 */
class AlarmRetryScheduler(private val context: Context) {
    private val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun arm(event: AlarmFireEvent, delayMs: Long, now: Instant = Instant.now()) {
        val triggerAt = now.toEpochMilli() + delayMs.coerceAtLeast(1_000L)
        val operation = pendingIntent(event, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        try {
            if (canScheduleExact()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            }
            Log.d(TAG, "Retry armed for ${event.eventKey} in ${delayMs}ms (attempt ${event.attempts})")
        } catch (e: SecurityException) {
            // Exact access can be revoked between the check and the call.
            runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation) }
                .onFailure { Log.e(TAG, "Retry could not be armed for ${event.eventKey}", it) }
        } catch (e: Exception) {
            Log.e(TAG, "Retry could not be armed for ${event.eventKey}", e)
        }
    }

    fun cancel(eventKey: String) {
        val event = AlarmFireEvent(
            eventKey = eventKey,
            alarmId = 0,
            scheduleRevision = 0,
            triggerAt = 0,
            startFull = true,
            state = AlarmFireState.SERVICE_START_REQUESTED,
            createdAt = 0,
            updatedAt = 0,
        )
        val operation = pendingIntent(event, PendingIntent.FLAG_NO_CREATE) ?: return
        runCatching { manager.cancel(operation) }
            .onFailure { Log.w(TAG, "Retry cancel failed for $eventKey", it) }
    }

    /** Arms the bounded retry for an occurrence that failed to start. */
    fun armForEvent(
        eventKey: String,
        alarmId: Long,
        revision: Long,
        triggerAt: Long,
        startFull: Boolean,
        attempts: Int,
    ) {
        val now = System.currentTimeMillis()
        arm(
            AlarmFireEvent(
                eventKey = eventKey,
                alarmId = alarmId,
                scheduleRevision = revision,
                triggerAt = triggerAt,
                startFull = startFull,
                state = AlarmFireState.RETRY_PENDING,
                attempts = attempts,
                createdAt = now,
                updatedAt = now,
            ),
            AlarmFirePolicy.retryDelayMs(attempts),
            java.time.Instant.ofEpochMilli(now),
        )
    }

    private fun pendingIntent(event: AlarmFireEvent, baseFlags: Int): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_RETRY
            putExtra("fireEventKey", event.eventKey)
        }
        val flags = baseFlags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode(event.eventKey), intent, flags)
    }

    private fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()

    companion object {
        private const val TAG = "AlarmRetryScheduler"

        /**
         * A stable request code per event. The offset keeps it away from the
         * small numeric alarm ids used by the main/wake/snooze intents.
         */
        fun requestCode(eventKey: String): Int =
            (eventKey.hashCode() and 0x0FFFFFFF) + 0x40000000
    }
}
