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
            // LOCKED_BOOT_COMPLETED is intentionally not handled: the app is
            // not direct-boot aware and its credential-protected Room database
            // is unreadable before the first unlock. BOOT_COMPLETED arrives
            // after unlock and reschedules everything.
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> Unit
            else -> return
        }
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.alarmScheduler.rescheduleAll(
                    app.container.alarmRepository.getAlarms()
                )
                // Restore occurrences that were delivered before a crash or a
                // reboot but never confirmed playback.
                app.container.alarmFireRecovery.recover()
                // The evening reminder lives only in AlarmManager memory: after
                // a reboot or an app update it must be rebuilt from the
                // persisted plan and the next enabled alarm.
                EveningReminderRestorer.restore(context)
            } catch (e: Exception) {
                Log.e("BootReceiver", "Failed to restore alarms after boot", e)
            } finally {
                pending.finish()
            }
        }
    }
}
