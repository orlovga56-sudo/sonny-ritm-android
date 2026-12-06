package ru.sonnyritm.app.presentation.alarm

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import ru.sonnyritm.app.core.alarm.AlarmScheduler
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.design.DeepNavy
import ru.sonnyritm.app.core.design.Orange
import ru.sonnyritm.app.core.design.SleepRhythmTheme
import ru.sonnyritm.app.core.design.TextPrimary
import ru.sonnyritm.app.core.design.TextSecondary
import ru.sonnyritm.app.core.design.Violet
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class AlarmActiveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        (getSystemService(KEYGUARD_SERVICE) as? KeyguardManager)?.requestDismissKeyguard(this, null)

        val alarmId = intent.getLongExtra("alarmId", -1)
        val label = intent.getStringExtra("label") ?: "Подъём"
        val soundKey = intent.getStringExtra("soundKey") ?: "dawn_light"
        val volume = intent.getFloatExtra("volume", 0.9f)
        val louder = intent.getBooleanExtra("louder", false)
        val gradual = intent.getBooleanExtra("gradual", true)
        val snoozeMinutes = intent.getIntExtra("snoozeMinutes", 10)
        val hour = intent.getIntExtra("hour", LocalTime.now().hour)
        val minute = intent.getIntExtra("minute", LocalTime.now().minute)
        val wakeMinutes = intent.getIntExtra("wakeMinutes", 0)
        val scheduleRevision = intent.getLongExtra("scheduleRevision", -1L)
        val startAlarmFull = intent.getBooleanExtra("startFull", true)

        if (!AlarmService.isRunning) {
            val service = Intent(this, AlarmService::class.java).apply {
                action = AlarmService.ACTION_START
                putExtra("alarmId", alarmId)
                putExtra("label", label)
                putExtra("soundKey", soundKey)
                putExtra("volume", volume)
                putExtra("louder", louder)
                putExtra("gradual", gradual)
                putExtra("hour", hour)
                putExtra("minute", minute)
                putExtra("wakeMinutes", wakeMinutes)
                putExtra("snoozeMinutes", snoozeMinutes)
                putExtra("scheduleRevision", scheduleRevision)
                putExtra("startFull", startAlarmFull)
            }
            startForegroundService(service)
        }

        setContent {
            SleepRhythmTheme {
                AlarmActiveScreen(
                    label = label,
                    hour = hour,
                    minute = minute,
                    snoozeMinutes = snoozeMinutes,
                    onStop = {
                        stopService(Intent(this, AlarmService::class.java))
                        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
                        finishAndRemoveTask()
                    },
                    onSnooze = {
                        val alarm = Alarm(
                            id = alarmId,
                            hour = hour,
                            minute = minute,
                            label = label,
                            soundKey = soundKey,
                            volume = volume,
                            louder = louder,
                            gradual = gradual,
                            windowMinutes = wakeMinutes,
                            snoozeMinutes = snoozeMinutes,
                            scheduleRevision = scheduleRevision,
                        )
                        AlarmScheduler(this).scheduleSnooze(alarm, snoozeMinutes)
                        stopService(Intent(this, AlarmService::class.java))
                        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
                        finishAndRemoveTask()
                    },
                )
            }
        }
    }
}

@Composable
private fun AlarmActiveScreen(
    label: String,
    hour: Int,
    minute: Int,
    snoozeMinutes: Int,
    onStop: () -> Unit,
    onSnooze: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "dawn")
    val glow by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(2600), RepeatMode.Reverse),
        label = "glow",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1B1238), Color(0xFF2B1840), Color(0xFF3A2039), DeepNavy)
                )
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Orange.copy(alpha = glow * 0.45f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.06f),
                    radius = size.width * 0.62f,
                ),
                radius = size.width * 0.62f,
                center = Offset(size.width * 0.5f, size.height * 0.06f),
            )
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.WbSunny, null, tint = Orange, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(20.dp))
                Text(
                    "%02d:%02d".format(hour, minute),
                    fontSize = 86.sp,
                    fontWeight = FontWeight.Light,
                    color = TextPrimary,
                    letterSpacing = (-3).sp,
                )
                Text(label, style = MaterialTheme.typography.headlineMedium, color = Orange, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                Text(
                    "Просыпайся мягче. Начинай день лучше.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(110.dp)
                        .background(Orange.copy(alpha = 0.12f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Alarm, null, tint = Orange, modifier = Modifier.size(48.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Время подъёма", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Звук начнёт звучать тихо и постепенно станет громче",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            Column(Modifier.fillMaxWidth()) {
                Button(
                    onClick = onStop,
                    modifier = Modifier.fillMaxWidth().height(58.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = DeepNavy),
                ) {
                    Icon(Icons.Rounded.StopCircle, null)
                    Spacer(Modifier.size(8.dp))
                    Text("Выключить", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(22.dp),
                ) {
                    Icon(Icons.Rounded.Snooze, null, tint = Violet)
                    Spacer(Modifier.size(8.dp))
                    Text("Отложить на $snoozeMinutes мин", color = TextPrimary)
                }
            }
        }
    }
}
