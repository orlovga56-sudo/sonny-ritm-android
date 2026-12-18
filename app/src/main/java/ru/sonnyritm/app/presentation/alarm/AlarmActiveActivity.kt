package ru.sonnyritm.app.presentation.alarm

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import ru.sonnyritm.app.MainActivity
import ru.sonnyritm.app.core.alarm.ActiveAlarmSession
import ru.sonnyritm.app.core.alarm.AlarmActionReceiver
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.design.Accent
import ru.sonnyritm.app.core.design.AccentText
import ru.sonnyritm.app.core.design.CardNavyLight
import ru.sonnyritm.app.core.design.DeepNavy
import ru.sonnyritm.app.core.design.SleepRhythmTheme
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary

/**
 * Full-screen alarm screen. It is opened by the ringing service's full-screen
 * intent, but the very same PendingIntent is also the `setAlarmClock` show
 * intent: the user can tap the status-bar alarm icon hours before the alarm
 * fires. The screen therefore never starts playback itself; it only renders a
 * session that [AlarmService] already runs for this exact alarm.
 */
class AlarmActiveActivity : ComponentActivity() {
    private var screenWakeLock: PowerManager.WakeLock? = null
    /** Everything currently shown and targeted by Stop/Snooze. */
    private var screenState by mutableStateOf<ActiveAlarmSession?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No requestDismissKeyguard() here on purpose: the alarm screen must be
        // fully usable over the keyguard (time, label, Stop and Snooze are
        // visible and tappable), but the device must stay locked. Dismissing
        // the keyguard automatically would silently unlock the phone.

        // Only the main alarm may be snoozed from here; snoozing a Smart Wake
        // ramp would leave the main alarm scheduled and ring twice. Smart Wake
        // still opens this screen over the keyguard, but with Stop only.
        //
        // The service's active session is authoritative: the last intent may
        // belong to the preempted quiet-wake alarm after a different alarm
        // took over, and stale quiet-wake intents must not revert the UI.
        val initial = AlarmService.activeAlarm.value

        if (initial == null) {
            // Not a fire: open the app instead of showing a stale alarm screen.
            Log.w(TAG, "Opened without a ringing session; opening the app instead")
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
            finish()
            return
        }

        screenState = initial
        turnScreenOnAndKeepItOn(initial.ringLimitMs)

        setContent {
            val state = screenState
            if (state != null) {
                SleepRhythmTheme {
                    AlarmActiveScreen(
                        label = state.label,
                        hour = state.hour,
                        minute = state.minute,
                        snoozeMinutes = state.snoozeMinutes,
                        canSnooze = !state.quietWake,
                        onStop = {
                            // The service owns the stop decision (it knows whether
                            // this alarm is the ringing one or a queued one), so the
                            // command goes straight to the service.
                            startService(
                                Intent(this, AlarmService::class.java)
                                    .setAction(AlarmService.ACTION_STOP)
                                    .putExtra("alarmId", state.alarmId),
                            )
                            // finish(), not finishAndRemoveTask(): the alarm screen
                            // usually joins the existing application task (same
                            // affinity), so removing the task would also close the
                            // main screen. A plain finish returns to the app, and
                            // still removes the task when this activity is its root.
                            finish()
                        },
                        onSnooze = {
                            // The receiver re-reads the alarm from Room and checks
                            // the revision, so a stale screen can never snooze an
                            // edited or deleted alarm.
                            sendBroadcast(
                                Intent(this, AlarmActionReceiver::class.java)
                                    .setAction(AlarmActionReceiver.ACTION_SNOOZE)
                                    .putExtra("alarmId", state.alarmId)
                                    .putExtra("snoozeMinutes", state.snoozeMinutes)
                                    .putExtra("scheduleRevision", state.scheduleRevision),
                            )
                            finish()
                        },
                    )
                }
            }
        }

        // Follow the ringing service session for the whole activity lifetime:
        // a main alarm preempting the quiet ramp updates this screen, and an
        // external stop (notification action, audio loss, service reset)
        // closes it instead of leaving stale, still-clickable alarm UI.
        lifecycleScope.launch {
            AlarmService.activeAlarm.collect { live ->
                if (live == null) {
                    screenState = null
                    if (!isFinishing && !isDestroyed) finish()
                } else if (live != screenState) {
                    screenState = live
                    turnScreenOnAndKeepItOn(live.ringLimitMs)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Always resolve the live session from the service. Delayed intents
        // may carry an older quiet-wake state or another alarm's extras and
        // must never override what is actually ringing right now.
        val live = AlarmService.activeAlarm.value
        if (live != null) {
            screenState = live
            turnScreenOnAndKeepItOn(live.ringLimitMs)
        } else {
            screenState = null
            if (!isFinishing) finish()
        }
    }

    /**
     * Turns the display on and keeps it on while the alarm screen is visible.
     * `setTurnScreenOn` is the official API, but some vendors ignore it when
     * the activity is opened from a full-screen notification; the bright wake
     * lock is the same fallback the system clock uses, so the user never has
     * to press the power button just to see and dismiss the alarm.
     */
    @Suppress("DEPRECATION")
    private fun turnScreenOnAndKeepItOn(ringLimitMs: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        )

        releaseScreenWakeLock()
        val power = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        val lock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "SleepRhythm:AlarmScreen",
        ).apply { setReferenceCounted(false) }
        screenWakeLock = lock
        runCatching { lock.acquire(ringLimitMs + SCREEN_WAKE_LOCK_MARGIN_MS) }
            .onFailure { Log.w(TAG, "Alarm screen wake lock failed", it) }
    }

    private fun releaseScreenWakeLock() {
        screenWakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
                .onFailure { Log.w(TAG, "Alarm screen wake lock release failed", it) }
        }
        screenWakeLock = null
    }

    override fun onDestroy() {
        releaseScreenWakeLock()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AlarmActiveActivity"
        /** Extra time above the session's auto-stop limit, so the display cannot go dark early. */
        const val SCREEN_WAKE_LOCK_MARGIN_MS = 60_000L
    }
}

@Composable
internal fun AlarmActiveScreen(
    label: String,
    hour: Int,
    minute: Int,
    snoozeMinutes: Int,
    canSnooze: Boolean,
    onStop: () -> Unit,
    onSnooze: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(DeepNavy)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(24.dp))
                Text(
                    if (canSnooze) "Будильник" else "Мягкое пробуждение",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    "%02d:%02d".format(hour, minute),
                    fontSize = 88.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextPrimary,
                    letterSpacing = (-1).sp,
                    lineHeight = 92.sp,
                )
                Spacer(Modifier.height(12.dp))
                Text(label, style = MaterialTheme.typography.headlineMedium, color = AccentText, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Text(
                    if (canSnooze) "Пора вставать."
                    else "Тихое пробуждение уже идёт · основной будильник прозвенит в своё время",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Box(
                Modifier
                    .size(96.dp)
                    .background(CardNavyLight, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "%02d".format(minute),
                    style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                    color = Accent,
                )
            }

            Column(Modifier.fillMaxWidth()) {
                Button(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color(0xFF1A1714)),
                ) {
                    Icon(Icons.Rounded.StopCircle, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (canSnooze) "Выключить" else "Остановить звук", style = MaterialTheme.typography.titleMedium)
                }
                if (canSnooze) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onSnooze,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Snooze, null, tint = TextSecondary)
                        Spacer(Modifier.width(8.dp))
                        Text("Отложить на $snoozeMinutes мин", color = TextPrimary)
                    }
                }
            }
        }
    }
}
