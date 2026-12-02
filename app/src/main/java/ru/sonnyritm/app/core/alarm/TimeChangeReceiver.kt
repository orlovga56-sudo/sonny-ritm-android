package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp

class TimeChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.alarmRepository.getAlarms()
                    .filter { it.enabled }
                    .forEach { app.container.alarmScheduler.schedule(it) }
            } finally {
                pending.finish()
            }
        }
    }
}
