package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.AlarmMath

class AlarmActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_ACTION_STOP"
        const val ACTION_SNOOZE = "ru.sonnyritm.app.ALARM_ACTION_SNOOZE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SleepRhythmApp
        if (intent.action == ACTION_STOP) {
            context.stopService(Intent(context, AlarmService::class.java))
            NotificationManagerCompat.from(context).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
            return
        }
        if (intent.action == ACTION_SNOOZE) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val id = intent.getLongExtra("alarmId", -1)
                    val alarm = app.container.alarmRepository.getAlarm(id)
                    if (alarm == null) {
                        Log.w("AlarmActionReceiver", "Snooze ignored: alarm $id no longer exists")
                    } else if (!intent.hasExtra("scheduleRevision") ||
                        AlarmMath.isEventStale(intent.getLongExtra("scheduleRevision", -1L), alarm)
                    ) {
                        Log.w("AlarmActionReceiver", "Snooze ignored: notification belongs to an older schedule")
                    } else {
                        app.container.alarmScheduler.scheduleSnooze(
                            alarm,
                            intent.getIntExtra("snoozeMinutes", alarm.snoozeMinutes),
                        )
                    }
                } catch (e: Exception) {
                    Log.e("AlarmActionReceiver", "Snooze failed", e)
                } finally {
                    context.stopService(Intent(context, AlarmService::class.java))
                    NotificationManagerCompat.from(context).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
                    pending.finish()
                }
            }
        }
    }
}
