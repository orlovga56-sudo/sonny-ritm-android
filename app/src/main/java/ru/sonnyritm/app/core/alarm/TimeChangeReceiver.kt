package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIME_CHANGED &&
            intent.action != Intent.ACTION_TIMEZONE_CHANGED &&
            intent.action != Intent.ACTION_DATE_CHANGED
        ) {
            return
        }
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.alarmScheduler.rescheduleAll(
                    app.container.alarmRepository.getAlarms()
                )
                // A manual clock change or a time-zone switch shifts every
                // absolute trigger: rebuild the evening reminder for the new
                // wall clock as well. Occurrences of the shifted events stay
                // repaired through the same durable journal.
                app.container.alarmFireRecovery.recover()
                EveningReminderRestorer.restore(context)
            } catch (e: Exception) {
                Log.e("TimeChangeReceiver", "Failed to reschedule alarms after time change", e)
            } finally {
                pending.finish()
            }
        }
    }
}
