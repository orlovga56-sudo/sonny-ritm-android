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
        val alarm = app.container.alarmRepository.getAlarm(id)
        if (alarm == null) {
            Log.w(TAG, "Wake ignored: alarm $id no longer exists")
            return
        }
        if (AlarmMath.isEventStale(intent.getLongExtra("scheduleRevision", alarm.scheduleRevision), alarm)) {
            Log.w(TAG, "Wake ignored: stale schedule revision ${intent.getLongExtra("scheduleRevision", alarm.scheduleRevision)} for alarm $id")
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
        // A snooze is allowed even for a one-shot alarm that was disabled after
        // its first fire, but never for an alarm that has been deleted.
        val alarm = app.container.alarmRepository.getAlarm(id) ?: return
        if (AlarmMath.isEventStale(intent.getLongExtra("scheduleRevision", alarm.scheduleRevision), alarm)) {
            Log.w(TAG, "Snooze ignored: stale schedule revision for alarm $id")
            return
        }
        startAlarmService(context, alarm, startFull = true, rampMs = null)
    }

    private suspend fun handleMainFire(context: Context, app: SleepRhythmApp, intent: Intent) {
        val id = intent.getLongExtra("alarmId", -1)
        if (id <= 0) return
        val alarm = app.container.alarmRepository.getAlarm(id) ?: return
        if (!alarm.enabled) return
        // Ignore broadcasts that were created for a schedule generation which
        // has already been replaced by a newer one (alarm edited or deleted since
        // the PendingIntent was created).
        if (AlarmMath.isEventStale(intent.getLongExtra("scheduleRevision", alarm.scheduleRevision), alarm)) {
            Log.w(TAG, "Main alarm event ignored as stale for alarm $id, revision=${intent.getLongExtra("scheduleRevision", alarm.scheduleRevision)}")
            return
        }
        app.container.alarmRepository.markTriggered(id, Instant.now())
        startAlarmService(context, alarm, startFull = true, rampMs = null)
        if (alarm.repeatWeekly) {
            // Empty days means "every day"; selected days are filtered by AlarmMath.
            app.container.alarmScheduler.schedule(alarm)
        } else {
            app.container.alarmRepository.setEnabled(id, false)
        }
    }

    private fun startAlarmService(context: Context, alarm: Alarm, startFull: Boolean, rampMs: Long?) {
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", alarm.id)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("startFull", startFull)
            if (rampMs != null) putExtra("rampMs", rampMs)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            Log.w(TAG, "startForegroundService failed, falling back to startService", e)
            context.startService(serviceIntent)
        }
    }
}
