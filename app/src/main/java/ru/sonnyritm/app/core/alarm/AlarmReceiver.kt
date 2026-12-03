package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import java.time.Instant

class AlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_FIRE = "ru.sonnyritm.app.ALARM_FIRE"
        const val ACTION_SNOOZE_FIRE = "ru.sonnyritm.app.ALARM_SNOOZE_FIRE"
        const val ACTION_WAKE = "ru.sonnyritm.app.ALARM_WAKE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == ACTION_WAKE) {
                    startService(context, intent)
                    return@launch
                }
                if (intent.action == ACTION_SNOOZE_FIRE) {
                    startService(context, intent)
                    return@launch
                }
                val id = intent.getLongExtra("alarmId", -1)
                if (id <= 0) return@launch
                val alarm = app.container.alarmRepository.getAlarm(id) ?: return@launch
                if (!alarm.enabled) return@launch
                app.container.alarmRepository.markTriggered(id, Instant.now())
                val serviceIntent = Intent(context, AlarmService::class.java).apply {
                    action = AlarmService.ACTION_START
                    putExtra("alarmId", alarm.id)
                    putExtra("label", alarm.label)
                    putExtra("soundKey", alarm.soundKey)
                    putExtra("volume", alarm.volume)
                    putExtra("gradual", alarm.gradual)
                    putExtra("vibrate", alarm.vibrate)
                    putExtra("hour", alarm.hour)
                    putExtra("minute", alarm.minute)
                    putExtra("wakeMinutes", alarm.windowMinutes)
                    putExtra("snoozeMinutes", alarm.snoozeMinutes)
                    putExtra("startFull", true)
                }
                try {
                    ContextCompat.startForegroundService(context, serviceIntent)
                } catch (_: Exception) {
                    context.startService(serviceIntent)
                }
                if (alarm.repeatWeekly && alarm.days.isNotEmpty()) {
                    app.container.alarmScheduler.schedule(alarm)
                } else {
                    app.container.alarmRepository.setEnabled(id, false)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun startService(context: Context, intent: Intent) {
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", intent.getLongExtra("alarmId", -1))
            putExtra("label", intent.getStringExtra("label"))
            putExtra("soundKey", intent.getStringExtra("soundKey"))
            putExtra("volume", intent.getFloatExtra("volume", 0.8f))
            putExtra("gradual", intent.getBooleanExtra("gradual", true))
            putExtra("vibrate", intent.getBooleanExtra("vibrate", true))
            putExtra("hour", intent.getIntExtra("hour", 7))
            putExtra("minute", intent.getIntExtra("minute", 0))
            putExtra("wakeMinutes", intent.getIntExtra("wakeMinutes", 0))
            putExtra("snoozeMinutes", intent.getIntExtra("snoozeMinutes", 10))
            putExtra("startFull", intent.action != AlarmReceiver.ACTION_WAKE)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (_: Exception) {
            context.startService(serviceIntent)
        }
    }
}
