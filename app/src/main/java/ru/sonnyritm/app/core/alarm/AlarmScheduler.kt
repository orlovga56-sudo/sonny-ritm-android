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

class AlarmScheduler(private val context: Context) {
    private val manager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExact(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) manager.canScheduleExactAlarms() else true

    fun schedule(alarm: Alarm, now: Instant = Instant.now()): ScheduleOutcome {
        if (!alarm.enabled) {
            cancel(alarm.id)
            return ScheduleOutcome(null, true)
        }
        val trigger = AlarmMath.nextTrigger(alarm, now) ?: return ScheduleOutcome(null, true, "Не удалось рассчитать время")
        val exact = canScheduleExact()
        val operation = pendingIntent(alarm, trigger)
        val show = showIntent(alarm, trigger)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && exact) {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(trigger.toEpochMilli(), show), operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.toEpochMilli(), operation)
        }
        if (alarm.enabled && alarm.gradual && alarm.windowMinutes > 0) {
            val wakeTrigger = trigger.minusSeconds(alarm.windowMinutes * 60L)
            if (wakeTrigger.isAfter(now)) {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    wakeTrigger.toEpochMilli(),
                    wakePendingIntent(alarm, wakeTrigger),
                )
            }
        }
        return ScheduleOutcome(
            triggerAt = trigger,
            exact = exact,
            warning = if (!exact) "Нет разрешения на точные будильники. Время может сдвинуться." else null,
        )
    }

    fun cancel(alarmId: Long) {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE)
        val pi = PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.cancel(pi)
        val wakeIntent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_WAKE)
        val wakePi = PendingIntent.getBroadcast(
            context,
            alarmId.toInt(),
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.cancel(wakePi)
    }

    private fun wakePendingIntent(alarm: Alarm, trigger: Instant): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_WAKE)
        intent.putExtra("alarmId", alarm.id)
        intent.putExtra("label", alarm.label)
        intent.putExtra("soundKey", alarm.soundKey)
        intent.putExtra("volume", alarm.volume)
        intent.putExtra("vibrate", alarm.vibrate)
        intent.putExtra("hour", alarm.hour)
        intent.putExtra("minute", alarm.minute)
        intent.putExtra("wakeMinutes", alarm.windowMinutes)
        intent.putExtra("snoozeMinutes", alarm.snoozeMinutes)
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
            putExtra("label", alarm.label)
            putExtra("soundKey", alarm.soundKey)
            putExtra("volume", alarm.volume)
            putExtra("gradual", alarm.gradual)
            putExtra("vibrate", alarm.vibrate)
            putExtra("hour", alarm.hour)
            putExtra("minute", alarm.minute)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
        }
        val operation = PendingIntent.getBroadcast(
            context,
            alarm.id.toInt() + 300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val show = showIntent(alarm, trigger)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && canScheduleExact()) {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(trigger.toEpochMilli(), show), operation)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger.toEpochMilli(), operation)
        }
    }

    private fun pendingIntent(alarm: Alarm, trigger: Instant): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE
            putExtra("alarmId", alarm.id)
            putExtra("triggerAt", trigger.toEpochMilli())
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
            putExtra("gradual", alarm.gradual)
            putExtra("vibrate", alarm.vibrate)
            putExtra("snoozeMinutes", alarm.snoozeMinutes)
            putExtra("wakeMinutes", alarm.windowMinutes)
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
