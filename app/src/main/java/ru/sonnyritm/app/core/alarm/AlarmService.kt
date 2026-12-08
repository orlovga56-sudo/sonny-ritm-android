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
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

class AlarmService : Service() {
    companion object {
        private const val TAG = "AlarmService"
        const val ACTION_START = "ru.sonnyritm.app.ALARM_SERVICE_START"
        /** Stops every session: a ringing real alarm and a running self-check. */
        const val ACTION_STOP = "ru.sonnyritm.app.ALARM_SERVICE_STOP"
        /** Starts a synthetic, user-initiated playback check instead of a real alarm. */
        const val ACTION_TEST_ALARM = "ru.sonnyritm.app.ALARM_SERVICE_TEST_ALARM"
        /**
         * Cancels only the self-check. A ringing real alarm is never touched by
         * this action, so a late tap on «Отменить проверку» cannot silence it.
         */
        const val ACTION_CANCEL_TEST = "ru.sonnyritm.app.ALARM_SERVICE_CANCEL_TEST"
        /** A ringing alarm stops on its own instead of draining the battery all day. */
        const val MAX_RING_MS = 15 * 60 * 1000L
        /** Relative attenuation used while the user is on a call / another app owns focus. */
        const val DUCK_FACTOR = 0.2f
        /** Default countdown before the self-check starts playing. */
        const val TEST_COUNTDOWN_MS = 10_000L
        /** How long the self-check plays before it stops on its own. */
        const val TEST_PLAYBACK_MS = 10_000L
        /** Instrumented tests shorten the countdown; production never sends these. */
        const val EXTRA_TEST_COUNTDOWN_MS = "testCountdownMs"
        const val EXTRA_TEST_PLAYBACK_MS = "testPlaybackMs"

        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var currentAlarmId: Long = -1L
            private set
        @Volatile var lastFallbackUsed: Boolean = false
        @Volatile var lastPlaybackStarted: Boolean = false
        @Volatile var lastFocusAcquired: Boolean = false
        @Volatile var lastLoudnessApplied: Boolean = false

        /**
         * The single observable channel of the self-check. The UI collects it;
         * no static listener lambdas exist any more, so an Activity recreation
         * can neither leak a listener nor miss a result.
         */
        val testState: kotlinx.coroutines.flow.StateFlow<AlarmTestState>
            get() = AlarmTestStateHolder.state
    }

    /** Result of one attempt to bring a session up. */
    private sealed interface SessionStart {
        data class Started(val fallbackUsed: Boolean) : SessionStart
        /** The foreground notification was refused; nothing was played. */
        data object ForegroundRefused : SessionStart
        /** The service is foreground but no melody could be played. */
        data class PlaybackFailed(val reason: String) : SessionStart
    }

    private data class PlaybackOutcome(
        val started: Boolean,
        val fallbackUsed: Boolean,
        val error: String?,
    )

    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    private var alarm: Alarm? = null
    private val handler = Handler(Looper.getMainLooper())
    private val defaultRampMs = AlarmVolume.DEFAULT_RAMP_MS
    private var rampTotalMsOverride: Long? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var playback: AlarmPlaybackController? = null
    private var rampTicks = 0

    /** Who owns the current player/focus/wake lock; decides what a cancel may release. */
    private var sessionOwner: AlarmSessionOwner = AlarmSessionOwner.NONE

    // Self-check session bookkeeping.
    private var testAlarm: Alarm? = null
    private var testCountdown: Runnable? = null
    private var testRunning = false
    private var testStartedAtMs: Long = 0L
    private var testPlaybackStarted: Boolean = false
    private var testError: String? = null
    private var testCountdownMs: Long = TEST_COUNTDOWN_MS
    private var testPlaybackMs: Long = TEST_PLAYBACK_MS
    /** Session guard: stale countdown callbacks and real alarms can never start a test. */
    private val testGuard = TestSessionGuard()

    /** Hard limit for a real alarm session. */
    private val autoStop = Runnable {
        Log.w(TAG, "Alarm reached the ${MAX_RING_MS / 60_000} min limit and was stopped")
        stopSelf()
    }

    /** Short limit for the self-check playback; independent of [autoStop]. */
    private val testAutoStop = Runnable {
        Log.d(TAG, "Self-check playback finished")
        finishTest()
        stopServiceIfIdle()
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
                Log.d(TAG, "ramp volume=${"%.2f".format(v)} phase=${controller.phase}")
            }
            if (controller.isRamping) {
                handler.postDelayed(this, 1000)
            } else {
                handler.removeCallbacks(this)
                Log.d(TAG, "ramp finished at volume=${"%.2f".format(v)}")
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
        when (intent?.action) {
            ACTION_CANCEL_TEST -> {
                cancelTest()
                // A service started only to deliver a cancel must not linger.
                stopServiceIfIdle()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                if (testRunning) finishTest(error = AlarmTestEvaluator.ERROR_CANCELLED)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TEST_ALARM -> {
                handleAlarmTest(intent)
                return START_NOT_STICKY
            }
            ACTION_START -> Unit
            else -> {
                // Do not invent playback after a system restart with no data.
                stopSelf()
                return START_NOT_STICKY
            }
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
        // A real alarm always wins over a running self-check: end the check so
        // its countdown can never start playback on top of the real alarm.
        if (AlarmSessionPolicy.realAlarmPreemptsTest(testRunning)) {
            finishTest(error = AlarmTestEvaluator.ERROR_REAL_ALARM_FIRED)
        }
        val model = Alarm(
            id = id,
            hour = hour,
            minute = minute,
            label = label,
            soundKey = soundKey,
            volume = volume,
            louder = louder,
            fallbackSoundKey = intent.getStringExtra("fallbackSoundKey") ?: BuiltInAlarmSounds.DEFAULT_KEY,
            gradual = gradual,
            windowMinutes = wakeMinutes,
            snoozeMinutes = snooze,
            scheduleRevision = revision,
        )
        val start = startAlarmSession(
            model,
            owner = AlarmSessionOwner.REAL,
            startFull = startFull,
            ringLimitMs = MAX_RING_MS + if (startFull) 0L else (rampTotalMsOverride ?: 0L),
        )
        when (start) {
            is SessionStart.Started -> acquireWakeLock()
            is SessionStart.PlaybackFailed -> {
                // Nothing is audible: say so on the notification instead of
                // leaving a silent foreground service until the auto-stop.
                acquireWakeLock()
                showSoundFailure(model, startFull, start.reason)
            }
            SessionStart.ForegroundRefused -> {
                // Without a foreground notification the process may be killed
                // and the alarm would silently fail; stop cleanly, never throw
                // from onStartCommand.
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Starts one playback session: foreground notification, focus request,
     * player creation with fallback and the auto-stop timer. Used by both the
     * real alarm and the self-check so they share exactly the same code path.
     */
    private fun startAlarmSession(
        model: Alarm,
        owner: AlarmSessionOwner,
        startFull: Boolean,
        ringLimitMs: Long,
    ): SessionStart {
        alarm = model
        sessionOwner = owner
        // A new session (for example Smart Wake following a dismissed main
        // alarm) must never inherit the previous screen wake lock.
        releaseScreenWakeLock()
        currentAlarmId = if (owner == AlarmSessionOwner.REAL) model.id else -1L
        val alarmVolumeMuted = isAlarmStreamMuted()
        try {
            startForeground(
                NotificationHelper.ALARM_NOTIFICATION_ID,
                NotificationHelper.alarmNotification(
                    this,
                    model,
                    alarmVolumeMuted,
                    // A Smart Wake ramp is a quiet helper: it must not turn the
                    // screen on or open the alarm screen before the main alarm.
                    fullScreen = startFull,
                    soundFallback = false,
                    selfCheck = owner == AlarmSessionOwner.TEST,
                ),
            )
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed for $owner session, alarm cannot run", e)
            sessionOwner = AlarmSessionOwner.NONE
            currentAlarmId = -1L
            alarm = null
            return SessionStart.ForegroundRefused
        }
        // A main alarm lights the display even before its full-screen intent
        // reaches the activity. Smart Wake stays a quiet helper and never does.
        if (owner == AlarmSessionOwner.REAL && startFull) acquireScreenWakeLock()
        val timer = if (owner == AlarmSessionOwner.TEST) testAutoStop else autoStop
        handler.removeCallbacks(timer)
        handler.postDelayed(timer, ringLimitMs)
        requestAudioFocus()
        val outcome = startPlayback(model, startFull)
        lastFallbackUsed = outcome.fallbackUsed
        if (outcome.started && outcome.fallbackUsed) {
            // The selected melody disappeared: keep the user informed through
            // the same foreground notification instead of going silent.
            updateNotification(model, alarmVolumeMuted, startFull, soundFallback = true)
        }
        return if (outcome.started) {
            SessionStart.Started(outcome.fallbackUsed)
        } else {
            SessionStart.PlaybackFailed(outcome.error ?: AlarmTestEvaluator.ERROR_NOT_STARTED)
        }
    }

    private fun updateNotification(
        model: Alarm,
        alarmVolumeMuted: Boolean,
        startFull: Boolean,
        soundFallback: Boolean = false,
        soundFailed: Boolean = false,
    ) {
        runCatching {
            startForeground(
                NotificationHelper.ALARM_NOTIFICATION_ID,
                NotificationHelper.alarmNotification(
                    this,
                    model,
                    alarmVolumeMuted,
                    fullScreen = startFull,
                    soundFallback = soundFallback,
                    soundFailed = soundFailed,
                ),
            )
        }.onFailure { Log.w(TAG, "Could not update the alarm notification", it) }
    }

    private fun showSoundFailure(model: Alarm, startFull: Boolean, reason: String) {
        Log.e(TAG, "Alarm ${model.id} is ringing silently: $reason")
        updateNotification(model, isAlarmStreamMuted(), startFull, soundFailed = true)
    }

    /**
     * Starts the user-initiated «Проверить будильник» check: a synthetic alarm
     * with a short ramp and an automatic stop, using the very same playback
     * logic as a real alarm. It never writes to the database and never touches
     * schedule revisions or the sleep history.
     */
    private fun handleAlarmTest(intent: Intent) {
        if (!AlarmSessionPolicy.mayBeginTest(sessionOwner, testRunning)) {
            if (sessionOwner == AlarmSessionOwner.REAL) {
                // A real alarm owns the playback session; the self-check must
                // not replace it. It reports the conflict instead of stealing audio.
                publishFinished(error = AlarmTestEvaluator.ERROR_REAL_ALARM_RUNNING)
            } else {
                // A check is already counting down or playing; never stack a second one.
                Log.d(TAG, "Self-check request ignored: one is already running")
            }
            return
        }
        testRunning = true
        testStartedAtMs = SystemClock.elapsedRealtime()
        testPlaybackStarted = false
        testError = null
        lastFallbackUsed = false
        lastPlaybackStarted = false
        lastFocusAcquired = false
        lastLoudnessApplied = false
        testCountdownMs = intent.getLongExtra(EXTRA_TEST_COUNTDOWN_MS, TEST_COUNTDOWN_MS)
            .coerceIn(1_000L, TEST_COUNTDOWN_MS)
        testPlaybackMs = intent.getLongExtra(EXTRA_TEST_PLAYBACK_MS, TEST_PLAYBACK_MS)
            .coerceIn(1_000L, TEST_PLAYBACK_MS)
        // Assigned to the field: the countdown callback reads it 10 s later.
        testAlarm = Alarm(
            id = -1L,
            hour = intent.getIntExtra("testHour", 7),
            minute = intent.getIntExtra("testMinute", 0),
            label = intent.getStringExtra("testLabel") ?: "Проверка будильника",
            soundKey = intent.getStringExtra("testSoundKey") ?: "dawn_light",
            volume = intent.getFloatExtra("testVolume", 0.9f),
            louder = intent.getBooleanExtra("testLouder", false),
            fallbackSoundKey = intent.getStringExtra("testFallbackSoundKey") ?: BuiltInAlarmSounds.DEFAULT_KEY,
            gradual = intent.getBooleanExtra("testGradual", true),
            windowMinutes = intent.getIntExtra("testWindowMinutes", 10),
            enabled = true,
            repeatWeekly = false,
            snoozeMinutes = 10,
            scheduleRevision = 0L,
        )
        alarm = testAlarm
        currentAlarmId = -1L
        startTestCountdown()
    }

    private fun startTestCountdown() {
        stopTestCountdownTimer()
        val token = testGuard.begin()
        var remaining = testCountdownMs
        publishTestState(AlarmTestState(phase = AlarmTestPhase.COUNTDOWN, countdownRemainingMs = remaining))
        val countdown = object : Runnable {
            override fun run() {
                // A real alarm (or a cancel) bumped the token: this callback is
                // stale and must never start the test playback.
                if (!testGuard.mayStartPlayback(token, realAlarmActive = sessionOwner == AlarmSessionOwner.REAL)) return
                if (!testRunning) return
                remaining -= 1_000L
                if (remaining > 0) {
                    publishTestState(
                        AlarmTestState(phase = AlarmTestPhase.COUNTDOWN, countdownRemainingMs = remaining),
                    )
                    handler.postDelayed(this, 1_000L)
                } else {
                    testCountdown = null
                    startTestPlayback()
                }
            }
        }
        testCountdown = countdown
        handler.postDelayed(countdown, 1_000L)
    }

    private fun startTestPlayback() {
        val model = testAlarm
        if (model == null) {
            finishTest(error = AlarmTestEvaluator.ERROR_NOT_STARTED)
            stopServiceIfIdle()
            return
        }
        rampTotalMsOverride = testPlaybackMs
        val start = startAlarmSession(
            model,
            owner = AlarmSessionOwner.TEST,
            startFull = false,
            ringLimitMs = testPlaybackMs,
        )
        when (start) {
            is SessionStart.Started -> {
                testPlaybackStarted = true
                publishTestState(AlarmTestState(phase = AlarmTestPhase.PLAYING))
            }
            is SessionStart.PlaybackFailed -> {
                finishTest(error = start.reason)
                stopServiceIfIdle()
            }
            SessionStart.ForegroundRefused -> {
                finishTest(error = AlarmTestEvaluator.ERROR_FOREGROUND_REFUSED)
                stopServiceIfIdle()
            }
        }
    }

    /** Cancels only the self-check. A ringing real alarm is never touched. */
    private fun cancelTest() {
        if (!testRunning) {
            Log.d(TAG, "Cancel ignored: no self-check is running")
            return
        }
        finishTest(error = AlarmTestEvaluator.ERROR_CANCELLED)
    }

    /** Stops the service only when no real alarm owns the session. */
    private fun stopServiceIfIdle() {
        if (AlarmSessionPolicy.mayStopServiceAfterTest(sessionOwner)) stopSelf()
    }

    private fun stopTestCountdownTimer() {
        testGuard.invalidate()
        testCountdown?.let { handler.removeCallbacks(it) }
        testCountdown = null
    }

    /**
     * Ends the self-check exactly once: evaluates the outcome, releases only
     * the resources the check itself owns and publishes the result. Safe to
     * call from every exit path (cancel, auto-stop, real alarm, destroy).
     */
    private fun finishTest(error: String? = null) {
        if (!testRunning) return
        stopTestCountdownTimer()
        val finalPhase = playback?.phase
        val effectiveError = error ?: testError
        val startedOk = AlarmTestEvaluator.evaluate(testPlaybackStarted, finalPhase, effectiveError)
        val result = AlarmTestResult(
            startedAtMs = testStartedAtMs,
            endedAtMs = SystemClock.elapsedRealtime(),
            started = startedOk,
            fallbackUsed = lastFallbackUsed,
            playedSoundKey = alarm?.soundKey,
            playedFallbackSoundKey = if (lastFallbackUsed) alarm?.fallbackSoundKey else null,
            audioFocusAcquired = lastFocusAcquired,
            loudnessApplied = lastLoudnessApplied,
            error = AlarmTestEvaluator.resolveError(testPlaybackStarted, finalPhase, effectiveError),
        )
        if (AlarmSessionPolicy.cancelReleasesSession(sessionOwner)) {
            releaseSession()
        }
        testRunning = false
        testAlarm = null
        testPlaybackStarted = false
        testError = null
        publishTestState(AlarmTestState(phase = AlarmTestPhase.IDLE, result = result))
    }

    private fun publishFinished(error: String) {
        val now = SystemClock.elapsedRealtime()
        publishTestState(
            AlarmTestState(
                phase = AlarmTestPhase.IDLE,
                result = AlarmTestResult(
                    startedAtMs = now,
                    endedAtMs = now,
                    started = false,
                    fallbackUsed = false,
                    playedSoundKey = null,
                    playedFallbackSoundKey = null,
                    audioFocusAcquired = false,
                    loudnessApplied = false,
                    error = error,
                ),
            ),
        )
    }

    private fun publishTestState(state: AlarmTestState) {
        AlarmTestStateHolder.publish(state)
    }

    /**
     * Stops playback and releases every resource of the current session. The
     * owner is reset so a later cancel or stop can never touch a new session
     * by mistake.
     */
    private fun releaseSession() {
        handler.removeCallbacks(ramp)
        handler.removeCallbacks(autoStop)
        handler.removeCallbacks(testAutoStop)
        playback?.stop()
        playback = null
        // The player may already be in an error state; a failed stop must not
        // prevent the release below, but it is logged instead of hidden.
        runCatching { if (player?.isPlaying == true) player?.stop() }
            .onFailure { Log.w(TAG, "MediaPlayer.stop failed during release", it) }
        runCatching { player?.release() }
            .onFailure { Log.w(TAG, "MediaPlayer.release failed", it) }
        player = null
        releaseEnhancer()
        abandonAudioFocus()
        wakeLock?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
        wakeLock = null
        releaseScreenWakeLock()
        sessionOwner = AlarmSessionOwner.NONE
        currentAlarmId = -1L
    }

    private fun startPlayback(model: Alarm, startFull: Boolean): PlaybackOutcome {
        handler.removeCallbacks(ramp)
        playback?.stop()
        playback = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        releaseEnhancer()
        rampTicks = 0
        val ref = AlarmSoundRef.decode(model.soundKey)
        val opened = runCatching { AlarmAudioFactory.openAlarm(this, ref, model.louder, AlarmSoundRef.app(model.fallbackSoundKey)) }
            .onFailure { Log.e(TAG, "Cannot open melody ${ref.storageValue}", it) }
            .getOrNull()
        if (opened == null) {
            Log.e(TAG, "No playable melody at all (primary ${ref.storageValue}, fallback ${model.fallbackSoundKey}); alarm is silent")
            return PlaybackOutcome(started = false, fallbackUsed = false, error = AlarmTestEvaluator.ERROR_MELODY_UNAVAILABLE)
        }
        val created = opened.player
        enhancer = opened.enhancer
        created.isLooping = true
        player = created
        Log.d(
            TAG,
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
        return try {
            controller.start(
                AlarmPlaybackController.Config(
                    targetVolume = LoudnessPolicy.playerVolume(model.volume),
                    rampMs = totalMs,
                    gradual = model.gradual,
                    startFull = startFull,
                ),
            )
            lastPlaybackStarted = true
            lastLoudnessApplied = opened.enhancer != null
            Log.d(
                TAG,
                "MediaPlayer started: isPlaying=${created.isPlaying} startFull=$startFull " +
                    "phase=${controller.phase} rampMs=$totalMs target=${model.volume}",
            )
            if (controller.isRamping) handler.postDelayed(ramp, 0)
            PlaybackOutcome(started = true, fallbackUsed = opened.fallbackUsed, error = null)
        } catch (e: Exception) {
            Log.e(TAG, "MediaPlayer.start failed for soundKey=${model.soundKey}", e)
            controller.stop()
            playback = null
            player = null
            runCatching { created.release() }
            releaseEnhancer()
            lastPlaybackStarted = false
            PlaybackOutcome(
                started = false,
                fallbackUsed = opened.fallbackUsed,
                error = "Не удалось запустить звук: ${e.message ?: "ошибка воспроизведения"}",
            )
        }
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
        }.onFailure { Log.e(TAG, "WakeLock acquire failed", it) }
    }

    /**
     * Turns the screen on for the main alarm and keeps it on until the session
     * ends, matching the system clock. The full-screen intent is still the
     * primary path; this wake lock covers devices that open the notification
     * without waking the display.
     */
    @Suppress("DEPRECATION")
    private fun acquireScreenWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "SleepRhythm:AlarmScreen",
        ).apply { setReferenceCounted(false) }
        screenWakeLock?.let { old -> runCatching { if (old.isHeld) old.release() } }
        screenWakeLock = lock
        runCatching { lock.acquire(MAX_RING_MS + 60_000L) }
            .onFailure { Log.e(TAG, "Screen wake lock acquire failed", it) }
    }

    private fun releaseScreenWakeLock() {
        screenWakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
                .onFailure { Log.w(TAG, "Screen wake lock release failed", it) }
        }
        screenWakeLock = null
    }

    /** @return true when the service holds audio focus (now or already). */
    private fun requestAudioFocus(): Boolean {
        // Focus already held by this service counts as acquired; reporting a
        // failure here would mislabel a perfectly fine re-entry.
        if (audioFocusRequest != null) {
            lastFocusAcquired = true
            return true
        }
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return false
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                Log.d(TAG, "Audio focus changed: $change")
                handler.post { handleAudioFocusChange(change) }
            }
            .build()
        audioFocusRequest = request
        val result = runCatching { am.requestAudioFocus(request) }
            .onFailure { Log.e(TAG, "Audio focus request failed", it) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        lastFocusAcquired = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!lastFocusAcquired) {
            // A denied request must not be remembered as held: a later session
            // would otherwise report focus as acquired without asking again and
            // Diagnostics would lie about the audio state.
            runCatching { am.abandonAudioFocusRequest(request) }
            audioFocusRequest = null
        }
        Log.d(TAG, "Audio focus result=$result")
        return lastFocusAcquired
    }

    /**
     * Audio focus handling with a single source of truth for the ramp:
     * - a transient loss pauses the player and freezes ramp progress;
     * - ducking multiplies the in-progress ramp value by [DUCK_FACTOR];
     * - a gain restores ducking and resumes (or simply re-applies the volume),
     *   so the ramp continues from the preserved progress without a jump.
     */
    private fun handleAudioFocusChange(change: Int) {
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
        if (testRunning) {
            // The service is going away: the check cannot continue. Report it
            // so the UI never waits for a result that will never come.
            finishTest(error = AlarmTestEvaluator.ERROR_SERVICE_STOPPED)
        }
        releaseSession()
        alarm = null
        testAlarm = null
        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
        isRunning = false
        currentAlarmId = -1L
        super.onDestroy()
    }
}
