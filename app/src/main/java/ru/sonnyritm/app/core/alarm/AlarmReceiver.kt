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
        const val ACTION_RETRY = "ru.sonnyritm.app.ALARM_RETRY"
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
                    ACTION_RETRY -> handleRetry(context, app, intent)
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
     * The wake alarm is only a helper: always re-read the alarm from Room. A
     * pending intent created before the user changed or deleted the alarm must
     * not start playback. The main alarm is scheduled independently.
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
        val alarm = app.container.alarmRepository.getAlarm(id) ?: run {
            Log.w(TAG, "Snooze ignored: alarm $id no longer exists")
            return
        }
        val intentRevision = intent.getLongExtra("scheduleRevision", -1)
        if (intentRevision > alarm.scheduleRevision) {
            Log.w(TAG, "Snooze ignored: event revision $intentRevision is newer than alarm ${alarm.scheduleRevision}")
            return
        }
        val triggerAt = intent.getLongExtra("triggerAt", System.currentTimeMillis()).toLong()
        val snoozeEvent = AlarmFireEvent.snooze(id, triggerAt, alarm.scheduleRevision)
        val existing = app.container.alarmFireJournal.begin(snoozeEvent)
        if (!AlarmFirePolicy.acceptsDelivery(existing)) {
            Log.d(TAG, "Snooze ignored: event ${snoozeEvent.eventKey} is already finished")
            return
        }
        if (!startAlarmService(context, alarm, startFull = true, rampMs = null, event = snoozeEvent, attempt = AlarmFirePolicy.nextAttempt(snoozeEvent))) {
            NotificationHelper.alarmStartFailedNotification(context, alarm)
        }
    }

    /**
     * Retry entry for an alarm occurrence that could not prove playback yet.
     * Runs only while the event is unfinished and the attempt budget allows it.
     */
    private suspend fun handleRetry(context: Context, app: SleepRhythmApp, intent: Intent) {
        val eventKey = intent.getStringExtra("fireEventKey") ?: return
        val event = app.container.alarmFireJournal.get(eventKey) ?: return
        if (!AlarmFirePolicy.acceptsDelivery(event)) {
            Log.d(TAG, "Retry ignored: event $eventKey is finished")
            return
        }
        if (AlarmFirePolicy.exhausted(event)) {
            Log.e(TAG, "Retry stopped for $eventKey: attempts exhausted")
            app.container.alarmFireJournal.transition(eventKey, AlarmFireState.FAILED, "Попытки запуска звука исчерпаны")
            val alarm = app.container.alarmRepository.getAlarm(event.alarmId)
            if (alarm != null) NotificationHelper.alarmStartFailedNotification(context, alarm)
            return
        }
        val alarm = app.container.alarmRepository.getAlarm(event.alarmId) ?: run {
            app.container.alarmFireJournal.transition(eventKey, AlarmFireState.FAILED, "Будильник удалён", force = true)
            return
        }
        if (AlarmFirePolicy.staleAgainst(event, alarm.scheduleRevision)) {
            app.container.alarmFireJournal.transition(eventKey, AlarmFireState.CANCELED, "Будильник изменён", force = true)
            return
        }
        if (!alarm.enabled) {
            app.container.alarmFireJournal.transition(eventKey, AlarmFireState.CANCELED, "Будильник отключён пользователем", force = true)
            return
        }
        val attempt = AlarmFirePolicy.nextAttempt(event)
        val next = app.container.alarmFireJournal.beginAttempt(eventKey, AlarmFireState.SERVICE_START_REQUESTED) ?: return
        // The retry to start is attempt `attempt`; the back-off is counted from
        // the attempts that already started (the failed one).
        val delay = AlarmFirePolicy.retryDelayMs(attempt - 1)
        if (!startAlarmService(context, alarm, startFull = event.startFull, rampMs = null, event = next, attempt = attempt)) {
            app.container.alarmFireJournal.transition(eventKey, AlarmFireState.RETRY_PENDING, "Запуск сервиса отклонён", force = true, attempts = attempt)
            // The retry is re-armed right here, from the retry receiver, so a
            // rejected start never leaves the occurrence without a next chance.
            AlarmRetryScheduler(context).arm(next, delay, Instant.now())
        }
        return Unit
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
        // receivers delivered the same triggerAt cannot both start playback. The
        // journal wraps that claim and records the delivery attempt before
        // playback, so a failed start can be retried safely and a duplicate can
        // be recognised after a process restart.
        val event = AlarmFireEvent.main(
            alarmId = id,
            triggerAt = triggerAtMillis,
            revision = revision,
            startFull = true,
            state = AlarmFireState.RECEIVED,
            now = nowMillis,
        )
        val existing = app.container.alarmFireJournal.begin(event)
        if (!AlarmFirePolicy.acceptsDelivery(existing)) {
            Log.w(TAG, "Main alarm event already finished for alarm $id at $triggerAtMillis: ${existing.state}")
            return
        }
        val claimedNow = if (existing.claimed) {
            true
        } else {
            app.container.alarmRepository.claimTrigger(id, revision, Instant.ofEpochMilli(triggerAtMillis)).let { claimed ->
                if (claimed) {
                    app.container.alarmFireJournal.markClaimed(event.eventKey, AlarmFireState.ACCEPTED)
                }
                claimed
            }
        }
        if (!claimedNow) {
            val stored = app.container.alarmRepository.getAlarm(id)
            if (stored?.lastTriggered?.toEpochMilli() != triggerAtMillis) {
                app.container.alarmFireJournal.transition(event.eventKey, AlarmFireState.CANCELED, "Событие устарело до обработки", force = true)
                return
            }
        }
        // Persist the outcome of this trigger BEFORE playback. A one-shot alarm
        // stays enabled until playback is confirmed, so a failed start retries
        // instead of losing the alarm; a weekly alarm already got its next
        // occurrence scheduled before playback even starts.
        if (alarm.repeatWeekly) {
            try {
                app.container.alarmScheduler.schedule(
                    alarm.copy(lastTriggered = Instant.ofEpochMilli(triggerAtMillis)),
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to schedule the next weekly occurrence of alarm $id", e)
            }
        }
        val started = startAlarmService(context, alarm, startFull = true, rampMs = null, event = event, attempt = AlarmFirePolicy.nextAttempt(event))
        if (!started) {
            NotificationHelper.alarmStartFailedNotification(context, alarm)
        }
    }

    private fun startAlarmService(
        context: Context,
        alarm: Alarm,
        startFull: Boolean,
        rampMs: Long?,
        event: AlarmFireEvent? = null,
        attempt: Int = 1,
    ): Boolean {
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
            event?.let {
                putExtra("fireEventKey", it.eventKey)
                putExtra("triggerAt", it.triggerAt)
                putExtra("repeatWeekly", alarm.repeatWeekly)
                putExtra("attempt", attempt)
            }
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
