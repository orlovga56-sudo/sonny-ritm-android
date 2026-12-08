package ru.sonnyritm.app.core.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmMath
import ru.sonnyritm.app.presentation.alarm.AlarmActiveActivity
import java.time.Instant

data class ScheduleOutcome(
    val triggerAt: Instant?,
    val exact: Boolean,
    val warning: String? = null,
)

class AlarmScheduler(
    private val context: Context,
    /**
     * Best-effort journal callback. Registering a PendingIntent proves nothing
     * about actual delivery, so the event starts in [AlarmFireState.SCHEDULED]
     * and is only advanced by the receiver/service.
     */
    private val onScheduled: (AlarmFireEvent) -> Unit = {},
) {
    private val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExact(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) manager.canScheduleExactAlarms() else true

    fun schedule(alarm: Alarm, now: Instant = Instant.now()): ScheduleOutcome {
        if (!alarm.enabled) {
            cancel(alarm.id)
            return ScheduleOutcome(null, true)
        }
        val trigger = AlarmMath.nextTrigger(alarm, now) ?: return ScheduleOutcome(null, true, "Не удалось рассчитать время")
        // Always drop the previous wake trigger first: it may belong to an older
        // time, an older window, or Smart Wake that has just been disabled.
        cancelWake(alarm.id)
        val exact = canScheduleExact()
        val operation = pendingIntent(alarm, trigger)
        val show = showIntent(alarm, trigger)
        var scheduledExact = false
        if (exact) {
            try {
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(trigger.toEpochMilli(), show), operation)
                scheduledExact = true
            } catch (e: SecurityException) {
                scheduledExact = false
            }
        }
        if (!scheduledExact) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.toEpochMilli(), operation)
        }
        if (alarm.enabled) {
            val wake = AlarmMath.wakeSchedule(alarm, now)
            val alreadyRinging = AlarmService.currentAlarmId == alarm.id && wake != null && !wake.wakeAt.isAfter(now)
            if (wake != null && !alreadyRinging) {
                val fireAt = if (wake.wakeAt.isAfter(now)) wake.wakeAt else now.plusSeconds(1)
                val wakeOperation = wakePendingIntent(alarm, wake.rampMillis)
                var wakeExact = false
                if (exact) {
                    try {
                        // Smart Wake is a soft ramp, not a second alarm: use an
                        // exact broadcast when possible so the ramp starts on
                        // time, but never attach a show intent (that would turn
                        // the screen on half an hour early).
                        manager.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            fireAt.toEpochMilli(),
                            wakeOperation,
                        )
                        wakeExact = true
                    } catch (_: SecurityException) {
                        wakeExact = false
                    }
                }
                if (!wakeExact) {
                    manager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        fireAt.toEpochMilli(),
                        wakeOperation,
                    )
                }
            }
        }
        // The occurrence is registered, but the journal keeps the truth about
        // delivery: a token alone must never be treated as a ringing alarm.
        if (alarm.enabled) {
            onScheduled(AlarmFireEvent.main(alarm.id, trigger.toEpochMilli(), alarm.scheduleRevision, startFull = true))
        }
        return ScheduleOutcome(
            triggerAt = trigger,
            exact = scheduledExact,
            warning = if (!scheduledExact) "Нет разрешения на точные будильники. Время может сдвинуться." else null,
        )
    }

    /**
     * Re-applies every stored alarm. Disabled alarms are cancelled, so a stale
     * PendingIntent from a previous installation cannot ring after a reboot or
     * a time-zone change.
     */
    fun rescheduleAll(alarms: List<Alarm>, now: Instant = Instant.now()) {
        alarms.forEach { alarm ->
            if (alarm.enabled) {
                schedule(alarm, now)
            } else {
                cancel(alarm.id)
            }
        }
    }

    fun cancel(alarmId: Long) {
        pendingIntentForId(alarmId)?.let(manager::cancel)
        cancelWake(alarmId)
        cancelSnooze(alarmId)
    }

    // Cancellation must never create a token. FLAG_UPDATE_CURRENT would create
    // an empty PendingIntent just to cancel it, and diagnostics would then
    // report a token that no scheduled event ever owned.
    private fun cancelSnooze(alarmId: Long) {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_SNOOZE_FIRE)
        PendingIntent.getBroadcast(
            context,
            alarmId.toInt() + 300,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let(manager::cancel)
    }

    private fun cancelWake(alarmId: Long) {
        val wakeIntent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_WAKE)
        PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            wakeIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let(manager::cancel)
    }

    private fun pendingIntentForId(alarmId: Long): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE)
        return PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun wakePendingIntent(alarm: Alarm, rampMillis: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_WAKE)
        intent.putExtra("alarmId", alarm.id)
        intent.putExtra("rampMs", rampMillis)
        intent.putExtra("scheduleRevision", alarm.scheduleRevision)
        return PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun scheduleSnooze(alarm: Alarm, minutes: Int, now: Instant = Instant.now()) {
        val trigger = now.plusSeconds(minutes.coerceAtLeast(1) * 60L)
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_SNOOZE_FIRE
            putExtra("alarmId", alarm.id)
            putExtra("scheduleRevision", alarm.scheduleRevision)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("louder", alarm.louder)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("triggerAt", trigger.toEpochMilli())
        }
        val operation = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + 300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = showIntent(alarm, trigger)
        if (canScheduleExact()) {
            try {
                manager.setAlarmClock(AlarmManager.AlarmClockInfo(trigger.toEpochMilli(), show), operation)
                return
            } catch (_: SecurityException) {
                // Permission was revoked between the check and the call.
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.toEpochMilli(), operation)
        // A snooze is a scheduled occurrence of the same alarm: it must be
        // journaled like any other event so a failed retry is visible in health
        // instead of being silently dropped.
        val snoozeEvent = AlarmFireEvent.snooze(alarm.id, trigger.toEpochMilli(), alarm.scheduleRevision, now = now.toEpochMilli())
        try {
            onScheduled(snoozeEvent)
        } catch (_: Exception) {
        }
    }

    private fun pendingIntent(alarm: Alarm, trigger: Instant): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE
            putExtra("alarmId", alarm.id)
            putExtra("triggerAt", trigger.toEpochMilli())
            putExtra("scheduleRevision", alarm.scheduleRevision)
        }
        return PendingIntent.getBroadcast(
            context,
            alarm.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun showIntent(alarm: Alarm, trigger: Instant, startFull: Boolean = true): PendingIntent {
        val intent = Intent(context, AlarmActiveActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("alarmId", alarm.id)
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("louder", alarm.louder)
            putExtra("gradual", alarm.gradual)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("wakeMinutes", alarm.windowMinutes)
            putExtra("scheduleRevision", alarm.scheduleRevision)
            putExtra("startFull", startFull)
        }
        return PendingIntent.getActivity(
            context,
            alarm.id.toInt() + 9000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
