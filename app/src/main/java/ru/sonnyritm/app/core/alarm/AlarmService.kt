package ru.sonnyritm.app.core.alarm

import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmSoundRef

class AlarmService : Service() {
    companion object {
        const val ACTION_START = "ru.sonnyritm.app.ALARM_SERVICE_START"
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_SERVICE_STOP"
        /** A ringing alarm stops on its own instead of draining the battery all day. */
        const val MAX_RING_MS = 15 * 60 * 1000L
        /** Relative attenuation used while the user is on a call / another app owns focus. */
        const val DUCK_FACTOR = 0.2f
        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var currentAlarmId: Long = -1L
            private set
    }

    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var alarm: Alarm? = null
    private val handler = Handler(Looper.getMainLooper())
    private val defaultRampMs = AlarmVolume.DEFAULT_RAMP_MS
    private var rampTotalMsOverride: Long? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var playback: AlarmPlaybackController? = null
    private var rampTicks = 0

    private val autoStop = Runnable {
        Log.w("AlarmService", "Alarm reached the ${MAX_RING_MS / 60_000} min limit and was stopped")
        stopSelf()
    }

    private val ramp = object : Runnable {
        override fun run() {
            val controller = playback ?: return
            if (!controller.isRamping) {
                handler.removeCallbacks(this)
                return
            }
            val v = controller.tick()
            rampTicks++
            if (rampTicks % 10 == 0) {
                Log.d("AlarmService", "ramp volume=${"%.2f".format(v)} phase=${controller.phase}")
            }
            if (controller.isRamping) {
                handler.postDelayed(this, 1000)
            } else {
                handler.removeCallbacks(this)
                Log.d("AlarmService", "ramp finished at volume=${"%.2f".format(v)}")
            }
        }
    }

    /** Freezes the ramp at its real monotonic elapsed time and pauses audio. */
    private fun pauseRamp() {
        handler.removeCallbacks(ramp)
        playback?.pauseForFocus()
    }

    /** Resumes the player and the ramp from the frozen progress after a gain. */
    private fun resumeRamp() {
        val controller = playback ?: return
        controller.focusGained()
        if (controller.isRamping) handler.postDelayed(ramp, 0)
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
        val volume = intent.getFloatExtra("volume", 0.9f)
        val louder = intent.getBooleanExtra("louder", false)
        val gradual = intent.getBooleanExtra("gradual", true)
        val hour = intent.getIntExtra("hour", 7)
        val minute = intent.getIntExtra("minute", 0)
        val snooze = intent.getIntExtra("snoozeMinutes", 10)
        val wakeMinutes = intent.getIntExtra("wakeMinutes", 0)
        val revision = intent.getLongExtra("scheduleRevision", 0L)
        val startFull = intent.getBooleanExtra("startFull", false)
        rampTotalMsOverride = intent.getLongExtra("rampMs", 0L).takeIf { it > 0 }
        val model = Alarm(
            id = id,
            hour = hour,
            minute = minute,
            label = label,
            soundKey = soundKey,
            volume = volume,
            louder = louder,
            gradual = gradual,
            windowMinutes = wakeMinutes,
            snoozeMinutes = snooze,
            scheduleRevision = revision,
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
        val fallback = startPlayback(model, startFull)
        if (fallback) {
            // The selected file disappeared. The alarm still rings with the
            // bundled fallback; updating the same foreground notification
            // explains what happened (and needs no extra notification grant).
            runCatching {
                startForeground(
                    NotificationHelper.ALARM_NOTIFICATION_ID,
                    NotificationHelper.alarmNotification(
                        this,
                        model,
                        alarmVolumeMuted,
                        fullScreen = startFull,
                        soundFallback = true,
                    ),
                )
            }
        }
        acquireWakeLock()
        return START_NOT_STICKY
    }

    /** Returns true when the requested melody was unavailable and a fallback played. */
    private fun startPlayback(model: Alarm, startFull: Boolean): Boolean {
        handler.removeCallbacks(ramp)
        playback?.stop()
        playback = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        releaseEnhancer()
        rampTicks = 0
        val ref = AlarmSoundRef.decode(model.soundKey)
        val opened = runCatching { AlarmAudioFactory.open(this, ref, model.louder) }
            .onFailure { Log.e("AlarmService", "Cannot open melody ${ref.storageValue}", it) }
            .getOrNull()
        if (opened == null) {
            Log.e("AlarmService", "No playable melody at all; alarm is silent")
            return false
        }
        val created = opened.player
        enhancer = opened.enhancer
        created.isLooping = true
        player = created
        Log.d(
            "AlarmService",
            "startPlayback requested=${ref.storageValue} played=${opened.played.storageValue} " +
                "fallback=${opened.fallbackUsed} louder=${model.louder} enhancer=${enhancer != null} " +
                "startFull=$startFull wakeMinutes=${model.windowMinutes}",
        )
        val totalMs = rampTotalMsOverride
            ?: if (model.windowMinutes > 0) model.windowMinutes * 60_000L else defaultRampMs
        val controller = AlarmPlaybackController(
            clock = PlaybackClock { SystemClock.elapsedRealtime() },
            output = mediaPlayerOutput(created),
        )
        playback = controller
        try {
            controller.start(
                AlarmPlaybackController.Config(
                    targetVolume = LoudnessPolicy.playerVolume(model.volume),
                    rampMs = totalMs,
                    gradual = model.gradual,
                    startFull = startFull,
                ),
            )
            Log.d(
                "AlarmService",
                "MediaPlayer started: isPlaying=${created.isPlaying} startFull=$startFull " +
                    "phase=${controller.phase} rampMs=$totalMs target=${model.volume}",
            )
            if (controller.isRamping) handler.postDelayed(ramp, 0)
        } catch (e: Exception) {
            Log.e("AlarmService", "MediaPlayer.start failed for soundKey=${model.soundKey}", e)
            controller.stop()
            playback = null
            player = null
            runCatching { created.release() }
        }
        return opened.fallbackUsed
    }

    private fun releaseEnhancer() {
        enhancer?.let { effect ->
            runCatching {
                effect.enabled = false
                effect.release()
            }
        }
        enhancer = null
    }

    private fun mediaPlayerOutput(mediaPlayer: MediaPlayer): PlaybackOutput = object : PlaybackOutput {
        override val isPlaying: Boolean
            get() = runCatching { mediaPlayer.isPlaying }.getOrDefault(false)

        override fun start() {
            mediaPlayer.start()
        }

        override fun pause() {
            mediaPlayer.pause()
        }

        override fun setVolume(volume: Float) {
            mediaPlayer.setVolume(volume, volume)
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
     * Audio focus handling with a single source of truth for the ramp:
     * - a transient loss pauses the player and freezes ramp progress;
     * - ducking multiplies the in-progress ramp value by [duckFactor];
     * - a gain restores ducking and resumes (or simply re-applies the volume),
     *   so the ramp continues from the preserved progress without a jump.
     */
    private fun handleAudioFocusChange(change: Int) {
        val alarmNow = alarm
        val controller = playback
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                // Final loss: never restart after the user/another app has taken
                // the audio session for good. stopSelf() releases everything.
                handler.removeCallbacks(ramp)
                controller?.stop()
                stopSelf()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pauseRamp()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                controller?.duckVolume(DUCK_FACTOR)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                resumeRamp()
            }
        }
        if (alarmNow == null) {
            Log.w("AlarmService", "Audio focus change while no alarm is running: $change")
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
        playback?.stop()
        playback = null
        runCatching { if (player?.isPlaying == true) player?.stop() }
        runCatching { player?.release() }
        player = null
        releaseEnhancer()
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
