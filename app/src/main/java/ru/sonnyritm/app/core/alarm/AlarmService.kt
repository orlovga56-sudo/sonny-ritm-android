package ru.sonnyritm.app.core.alarm

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import ru.sonnyritm.app.R
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm

class AlarmService : Service() {
    companion object {
        const val ACTION_START = "ru.sonnyritm.app.ALARM_SERVICE_START"
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_SERVICE_STOP"
        @Volatile var isRunning: Boolean = false
            private set
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var alarm: Alarm? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentVolume = 0.05f

    private val ramp = object : Runnable {
        override fun run() {
            val a = alarm ?: return
            if (!a.gradual) return
            currentVolume = (currentVolume + 0.04f).coerceAtMost(a.volume)
            player?.setVolume(currentVolume, currentVolume)
            if (currentVolume < a.volume) handler.postDelayed(this, 1500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        NotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val id = intent?.getLongExtra("alarmId", -1) ?: -1
        val label = intent?.getStringExtra("label") ?: "Подъём"
        val soundKey = intent?.getStringExtra("soundKey") ?: "dawn_light"
        val volume = intent?.getFloatExtra("volume", 0.8f) ?: 0.8f
        val gradual = intent?.getBooleanExtra("gradual", true) ?: true
        val vibrate = intent?.getBooleanExtra("vibrate", true) ?: true
        val hour = intent?.getIntExtra("hour", 7) ?: 7
        val minute = intent?.getIntExtra("minute", 0) ?: 0
        val snooze = intent?.getIntExtra("snoozeMinutes", 10) ?: 10
        val model = Alarm(
            id = id,
            hour = hour,
            minute = minute,
            label = label,
            soundKey = soundKey,
            volume = volume,
            gradual = gradual,
            vibrate = vibrate,
            snoozeMinutes = snooze,
        )
        alarm = model
        startForeground(NotificationHelper.ALARM_NOTIFICATION_ID, NotificationHelper.alarmNotification(this, model))
        startPlayback(model)
        acquireWakeLock()
        return START_NOT_STICKY
    }

    private fun startPlayback(model: Alarm) {
        player?.release()
        player = null
        val resId = when (model.soundKey) {
            "soft_rain" -> R.raw.soft_rain
            "morning_bells" -> R.raw.morning_bells
            else -> R.raw.dawn_light
        }
        val created = try {
            MediaPlayer.create(this, resId)
        } catch (e: Exception) {
            Log.e("AlarmService", "MediaPlayer.create failed for soundKey=${model.soundKey}", e)
            null
        }
        Log.d("AlarmService", "startPlayback soundKey=${model.soundKey} resId=$resId created=${created != null}")
        if (created != null) {
            created.isLooping = true
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            val startVolume = if (model.gradual) 0.05f else model.volume
            currentVolume = startVolume
            created.setVolume(startVolume, startVolume)
            try {
                created.start()
                player = created
                Log.d("AlarmService", "MediaPlayer started: isPlaying=${created.isPlaying}")
            } catch (e: Exception) {
                Log.e("AlarmService", "MediaPlayer.start failed for soundKey=${model.soundKey}", e)
                created.release()
            }
        }
        handler.removeCallbacks(ramp)
        if (model.gradual && player != null) handler.postDelayed(ramp, 1200)
        if (model.vibrate) startVibration()
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as? Vibrator
        }
        val pattern = longArrayOf(0, 700, 700)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(pattern, 0)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepRhythm:Alarm").apply {
            acquire(10 * 60 * 1000L)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(ramp)
        player?.stop()
        player?.release()
        player = null
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
        isRunning = false
        super.onDestroy()
    }
}
