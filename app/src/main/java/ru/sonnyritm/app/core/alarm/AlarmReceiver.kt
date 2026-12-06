package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import java.time.Instant

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_FIRE = "ru.sonnyritm.app.ALARM_FIRE"
        const val ACTION_SNOOZE_FIRE = "ru.sonnyritm.app.ALARM_SNOOZE_FIRE"
        const val ACTION_WAKE = "ru.sonnyritm.app.ALARM_WAKE"
        private const val TAG = "AlarmReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_WAKE -> handleWake(context, app, intent)
                    ACTION_SNOOZE_FIRE -> handleSnooze(context, app, intent)
                    else -> handleMainFire(context, app, intent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle ${intent.action}", e)
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * The wake alarm is only a helper: always re-read the alarm from Room.
     * A pending intent created before the user changed or deleted the alarm
     * must not start playback. The main alarm is scheduled independently.
     */
    private suspend fun handleWake(context: Context, app: SleepRhythmApp, intent: Intent) {
        val now = Instant.now()
        val id = intent.getLongExtra("alarmId", -1)
        if (id <= 0) return
        if (!intent.hasExtra("scheduleRevision")) {
            Log.w(TAG, "Wake ignored: event has no schedule revision")
            return
        }
        val intentRevision = intent.getLongExtra("scheduleRevision", -1)
        val alarm = app.container.alarmRepository.getAlarm(id)
        if (alarm == null) {
            Log.w(TAG, "Wake ignored: alarm $id no longer exists")
            return
        }
        if (AlarmMath.isEventStale(intentRevision, alarm)) {
            Log.w(TAG, "Wake ignored: stale schedule revision $intentRevision for alarm $id")
            return
        }
        if (!AlarmMath.isWakeDue(alarm, now)) {
            Log.w(TAG, "Wake ignored: alarm $id is disabled, changed or outside its wake window")
            return
        }
        val main = AlarmMath.nextTrigger(alarm, now) ?: return
        val rampMs = (main.toEpochMilli() - now.toEpochMilli()).coerceAtLeast(10_000L)
        Log.d(TAG, "Wake accepted for alarm $id, rampMs=$rampMs")
        startAlarmService(context, alarm, startFull = false, rampMs = rampMs)
    }

    private suspend fun handleSnooze(context: Context, app: SleepRhythmApp, intent: Intent) {
        val id = intent.getLongExtra("alarmId", -1)
        if (id <= 0) return
        if (!intent.hasExtra("scheduleRevision")) {
            Log.w(TAG, "Snooze ignored: event has no schedule revision")
            return
        }
        // A snooze is an explicit one-shot request from the user. It is allowed
        // even for a one-shot alarm that was disabled after its first fire, and
        // it survives a later edit of the same alarm: otherwise changing the
        // alarm time would silently cancel an already requested snooze. Only a
        // deleted alarm invalidates it. Pressing "Snooze" on an old notification
        // is still rejected by AlarmActionReceiver, where the revision check
        // distinguishes a stale UI action from an already scheduled timer.
        val alarm = app.container.alarmRepository.getAlarm(id)
        if (alarm == null) {
            Log.w(TAG, "Snooze ignored: alarm $id no longer exists")
            return
        }
        val intentRevision = intent.getLongExtra("scheduleRevision", -1)
        if (intentRevision > alarm.scheduleRevision) {
            Log.w(TAG, "Snooze ignored: event revision $intentRevision is newer than alarm ${alarm.scheduleRevision}")
            return
        }
        if (!startAlarmService(context, alarm, startFull = true, rampMs = null)) {
            NotificationHelper.alarmStartFailedNotification(context, alarm)
        }
    }

    private suspend fun handleMainFire(context: Context, app: SleepRhythmApp, intent: Intent) {
        val id = intent.getLongExtra("alarmId", -1)
        if (id <= 0) return
        val alarm = app.container.alarmRepository.getAlarm(id) ?: return
        if (!alarm.enabled) return
        val nowMillis = System.currentTimeMillis()
        val triggerAtMillis = intent.getLongExtra("triggerAt", -1L)
        val revision = intent.getLongExtra("scheduleRevision", -1L)
        val check = AlarmMath.checkMainFireEvent(
            alarm = alarm,
            hasRevision = intent.hasExtra("scheduleRevision"),
            intentRevision = revision,
            hasTriggerAt = intent.hasExtra("triggerAt"),
            triggerAtMillis = triggerAtMillis,
            nowMillis = nowMillis,
        )
        if (check != AlarmMath.FireEventCheck.ACCEPTED) {
            Log.w(TAG, "Main alarm event rejected for alarm $id: $check")
            return
        }
        // This is the single idempotency gate. Room performs the revision check,
        // the enabled check and the trigger comparison inside one UPDATE, so two
        // receivers delivered the same triggerAt cannot both start playback.
        if (!app.container.alarmRepository.claimTrigger(id, revision, Instant.ofEpochMilli(triggerAtMillis))) {
            Log.w(TAG, "Main alarm event already handled for alarm $id at $triggerAtMillis")
            return
        }
        // Persist the outcome of this trigger BEFORE starting playback. If the
        // service cannot start, a one-shot alarm must not stay enabled and ring
        // again tomorrow, and a weekly alarm must already point at its next
        // occurrence; the user is told about the failure instead of oversleeping.
        if (alarm.repeatWeekly) {
            // Empty days means "every day"; selected days are filtered by AlarmMath.
            app.container.alarmScheduler.schedule(
                alarm.copy(lastTriggered = Instant.ofEpochMilli(triggerAtMillis)),
            )
        } else {
            app.container.alarmRepository.disableAfterOneShotTrigger(
                id = id,
                revision = revision,
                triggerAt = Instant.ofEpochMilli(triggerAtMillis),
            )
        }
        if (!startAlarmService(context, alarm, startFull = true, rampMs = null)) {
            NotificationHelper.alarmStartFailedNotification(context, alarm)
        }
    }

    /** @return false when neither foreground nor plain service start was accepted. */
    private fun startAlarmService(context: Context, alarm: Alarm, startFull: Boolean, rampMs: Long?): Boolean {
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", alarm.id)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("louder", alarm.louder)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("scheduleRevision", alarm.scheduleRevision)
            putExtra("startFull", startFull)
            putExtra("fallbackSoundKey", alarm.fallbackSoundKey)
            if (rampMs != null) putExtra("rampMs", rampMs)
        }
        return try {
            ContextCompat.startForegroundService(context, serviceIntent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "startForegroundService failed, falling back to startService", e)
            try {
                context.startService(serviceIntent)
                true
            } catch (e2: Exception) {
                Log.e(TAG, "Alarm service could not be started for alarm ${alarm.id}", e2)
                false
            }
        }
    }
}
