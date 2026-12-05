package ru.sonnyritm.app.core.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp

/**
 * Android 12+ sends this when the user grants or revokes the "alarms & reminders"
 * permission from system settings. Alarms created while the permission was
 * missing were inexact, so they are re-created as soon as it is granted.
 */
class ExactAlarmPermissionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        val app = context.applicationContext as SleepRhythmApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.rescheduleAlarms()
            } catch (e: Exception) {
                Log.e("ExactAlarmPermission", "Failed to reschedule alarms", e)
            } finally {
                pending.finish()
            }
        }
    }
}
