package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> Unit
            else -> return
        }
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.alarmRepository.getAlarms()
                    .filter { it.enabled }
                    .forEach { app.container.alarmScheduler.schedule(it) }
            } catch (e: Exception) {
                Log.e("BootReceiver", "Failed to restore alarms after boot", e)
            } finally {
                pending.finish()
            }
        }
    }
}
