package ru.sonnyritm.app.core.alarm

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import ru.sonnyritm.app.R
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm

class AlarmService : Service() {
    companion object {
        const val ACTION_START = "ru.sonnyritm.app.ALARM_SERVICE_START"
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_SERVICE_STOP"
        /** A ringing alarm stops on its own instead of draining the battery all day. */
        const val MAX_RING_MS = 15 * 60 * 1000L
        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var currentAlarmId: Long = -1L
            private set
    }

    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var alarm: Alarm? = null
    private val handler = Handler(Looper.getMainLooper())
    private var rampStart = 0L
    private var rampStartVolume = 0.05f
    private var rampTicks = 0
    private val defaultRampMs = 30_000L
    private var rampTotalMsOverride: Long? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var pausedForFocus = false

    private val autoStop = Runnable {
        Log.w("AlarmService", "Alarm reached the ${MAX_RING_MS / 60_000} min limit and was stopped")
        stopSelf()
    }

    private val ramp = object : Runnable {
        override fun run() {
            val a = alarm ?: return
            if (!a.gradual) return
            val totalMs = rampTotalMsOverride
                ?: if (a.windowMinutes > 0) a.windowMinutes * 60_000L else defaultRampMs
            val elapsed = SystemClock.elapsedRealtime() - rampStart
            val progress = (elapsed / totalMs.toFloat()).coerceIn(0f, 1f)
            val v = (rampStartVolume + (a.volume - rampStartVolume) * progress).coerceAtLeast(rampStartVolume)
            player?.setVolume(v, v)
            rampTicks++
            if (rampTicks % 10 == 0) {
                Log.d("AlarmService", "ramp volume=${"%.2f".format(v)} elapsed=${elapsed}ms total=${totalMs}ms")
            }
            if (v >= a.volume) {
                player?.setVolume(a.volume, a.volume)
                handler.removeCallbacks(this)
            } else {
                handler.postDelayed(this, 1000)
            }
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
        if (intent == null || intent.action != ACTION_START) {
            // Do not invent playback after a system restart with no data.
            stopSelf()
            return START_NOT_STICKY
        }
        val id = intent.getLongExtra("alarmId", -1)
        val label = intent.getStringExtra("label") ?: "Подъём"
        val soundKey = intent.getStringExtra("soundKey") ?: "dawn_light"
        val volume = intent.getFloatExtra("volume", 0.8f)
        val gradual = intent.getBooleanExtra("gradual", true)
        val hour = intent.getIntExtra("hour", 7)
        val minute = intent.getIntExtra("minute", 0)
        val snooze = intent.getIntExtra("snoozeMinutes", 10)
        val wakeMinutes = intent.getIntExtra("wakeMinutes", 0)
        val startFull = intent.getBooleanExtra("startFull", false)
        rampTotalMsOverride = intent.getLongExtra("rampMs", 0L).takeIf { it > 0 }
        val model = Alarm(
            id = id,
            hour = hour,
            minute = minute,
            label = label,
            soundKey = soundKey,
            volume = volume,
            gradual = gradual,
            windowMinutes = wakeMinutes,
            snoozeMinutes = snooze,
        )
        alarm = model
        currentAlarmId = id
        val alarmVolumeMuted = isAlarmStreamMuted()
        if (alarmVolumeMuted) {
            Log.w("AlarmService", "Alarm stream volume is 0: playback will be silent until the user raises it")
        }
        val notification = NotificationHelper.alarmNotification(
            this,
            model,
            alarmVolumeMuted,
            // A Smart Wake ramp is a quiet helper: it must not turn the screen
            // on or open the alarm screen before the main alarm.
            fullScreen = startFull,
        )
        try {
            startForeground(NotificationHelper.ALARM_NOTIFICATION_ID, notification)
        } catch (e: Exception) {
            // Without a foreground notification the process may be killed and
            // the alarm would silently fail; stop cleanly and log the reason.
            Log.e("AlarmService", "startForeground failed, alarm cannot run", e)
            stopSelf()
            return START_NOT_STICKY
        }
        handler.removeCallbacks(autoStop)
        // A Smart Wake ramp must stay alive until the main alarm replaces it,
        // otherwise a 30-minute window would go silent after 15 minutes.
        val ringLimit = MAX_RING_MS + if (startFull) 0L else (rampTotalMsOverride ?: 0L)
        handler.postDelayed(autoStop, ringLimit)
        requestAudioFocus()
        startPlayback(model, startFull)
        acquireWakeLock()
        return START_NOT_STICKY
    }

    private fun startPlayback(model: Alarm, startFull: Boolean) {
        handler.removeCallbacks(ramp)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        pausedForFocus = false
        val resId = when (model.soundKey) {
            "soft_rain" -> R.raw.soft_rain
            "morning_bells" -> R.raw.morning_bells
            else -> R.raw.dawn_light
        }
        val created = createPlayer(resId, model.soundKey)
        Log.d("AlarmService", "startPlayback soundKey=${model.soundKey} resId=$resId created=${created != null} startFull=$startFull wakeMinutes=${model.windowMinutes}")
        if (created != null) {
            created.isLooping = true
            val wake = !startFull && model.gradual && model.windowMinutes > 0
            val startVolume = when {
                startFull -> model.volume
                wake -> 0.05f
                else -> if (model.gradual) 0.05f else model.volume
            }
            created.setVolume(startVolume, startVolume)
            try {
                created.start()
                player = created
                Log.d("AlarmService", "MediaPlayer started: isPlaying=${created.isPlaying} startFull=$startFull wake=$wake startVolume=$startVolume")
                rampTicks = 0
                if (startFull) {
                    created.setVolume(model.volume, model.volume)
                } else if (model.gradual) {
                    rampStart = SystemClock.elapsedRealtime()
                    rampStartVolume = startVolume
                    handler.post(ramp)
                }
            } catch (e: Exception) {
                Log.e("AlarmService", "MediaPlayer.start failed for soundKey=${model.soundKey}", e)
                runCatching { created.release() }
            }
        }
    }

    /**
     * Audio attributes are applied to a fresh player before the data source is
     * prepared. MediaPlayer.create() prepares with default (media) attributes,
     * which is why the alarm used to follow the media stream instead of the
     * alarm stream and could be muted by silent mode.
     */
    private fun createPlayer(resId: Int, soundKey: String): MediaPlayer? {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val candidate = MediaPlayer()
        return try {
            candidate.setAudioAttributes(attributes)
            candidate.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            val afd = resources.openRawResourceFd(resId)
                ?: throw IllegalStateException("No file descriptor for raw resource $resId")
            afd.use { candidate.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            candidate.setOnErrorListener { _, what, extra ->
                Log.e("AlarmService", "MediaPlayer error what=$what extra=$extra soundKey=$soundKey")
                true
            }
            candidate.prepare()
            candidate
        } catch (e: Exception) {
            Log.e("AlarmService", "MediaPlayer preparation failed for soundKey=$soundKey", e)
            runCatching { candidate.release() }
            null
        }
    }

    /**
     * The app never raises the user's alarm stream volume. If it is set to
     * zero we keep the player alive so raising the volume during the alarm
     * works, but the notification and logs explain why nothing is audible.
     */
    private fun isAlarmStreamMuted(): Boolean {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching {
            am.getStreamMaxVolume(AudioManager.STREAM_ALARM) <= 0 ||
                am.getStreamVolume(AudioManager.STREAM_ALARM) <= 0
        }.getOrDefault(false)
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val lock = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepRhythm:Alarm").apply {
            setReferenceCounted(false)
        }
        wakeLock = lock
        runCatching {
            if (lock.isHeld) lock.release()
            lock.acquire(30 * 60 * 1000L)
        }.onFailure { Log.e("AlarmService", "WakeLock acquire failed", it) }
    }

    private fun requestAudioFocus() {
        if (audioFocusRequest != null) return
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                Log.d("AlarmService", "Audio focus changed: $change")
                handler.post { handleAudioFocusChange(change) }
            }
            .build()
        audioFocusRequest = request
        val result = runCatching { am.requestAudioFocus(request) }
            .onFailure { Log.e("AlarmService", "Audio focus request failed", it) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        Log.d("AlarmService", "Audio focus result=$result")
    }

    /**
     * Calls and navigation prompts can transiently take audio focus. Pause
     * instead of fighting them, then resume the alarm when focus returns. A
     * permanent loss stops the alarm so the user is not left with two competing
     * audio sources.
     */
    private fun handleAudioFocusChange(change: Int) {
        val p = player ?: return
        val target = alarm?.volume ?: 0.8f
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                runCatching { p.pause() }
                pausedForFocus = true
                stopSelf()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                runCatching { if (p.isPlaying) p.pause() }
                pausedForFocus = true
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { p.setVolume(target * 0.2f, target * 0.2f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedForFocus) {
                    runCatching { p.start() }
                    pausedForFocus = false
                }
                runCatching { p.setVolume(target, target) }
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        audioFocusRequest?.let { request ->
            runCatching { am.abandonAudioFocusRequest(request) }
        }
        audioFocusRequest = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { if (player?.isPlaying == true) player?.stop() }
        runCatching { player?.release() }
        player = null
        abandonAudioFocus()
        wakeLock?.let {
            runCatching { if (it.isHeld) it.release() }
        }
        wakeLock = null
        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
        isRunning = false
        currentAlarmId = -1L
        super.onDestroy()
    }
}
