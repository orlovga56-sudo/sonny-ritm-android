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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ru.sonnyritm.app.SleepRhythmApp
import ru.sonnyritm.app.core.notifications.NotificationHelper
import ru.sonnyritm.app.domain.model.Alarm
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds
import ru.sonnyritm.app.domain.repository.AlarmFireJournalRepository

/** Whether a session shows the alarm screen and whether it is the quiet Smart Wake phase. */
internal data class AlarmSessionPresentation(val fullScreen: Boolean, val quietWake: Boolean)

/**
 * Real sessions (including the Smart Wake ramp) wake the screen and post a
 * full-screen alarm notification; only the quiet Smart Wake ramp asks for the
 * stop-only UI. The self-check stays in the background.
 */
internal fun alarmSessionPresentation(owner: AlarmSessionOwner, startFull: Boolean): AlarmSessionPresentation {
    val real = owner == AlarmSessionOwner.REAL
    return AlarmSessionPresentation(fullScreen = real, quietWake = real && !startFull)
}

/** The real alarm session that currently owns the alarm screen. */
data class ActiveAlarmSession(
    val alarmId: Long,
    val label: String,
    val hour: Int,
    val minute: Int,
    val snoozeMinutes: Int,
    val scheduleRevision: Long,
    val quietWake: Boolean,
    /** Auto-stop limit of this session; the screen keeps its wake lock at least this long. */
    val ringLimitMs: Long,
)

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
        @Volatile var lastScreenWakeAcquired: Boolean = false
            private set

        /**
         * The single observable channel of the self-check. The UI collects it;
         * no static listener lambdas exist any more, so an Activity recreation
         * can neither leak a listener nor miss a result.
         */
        val testState: kotlinx.coroutines.flow.StateFlow<AlarmTestState>
            get() = AlarmTestStateHolder.state

        private val _activeAlarm = MutableStateFlow<ActiveAlarmSession?>(null)

        /**
         * The ringing real session, so an already-open alarm screen can follow
         * a quiet-wake → main-alarm transition without relying on a new
         * full-screen intent being delivered.
         */
        val activeAlarm: StateFlow<ActiveAlarmSession?> = _activeAlarm.asStateFlow()

        /** Alarm ids that are queued behind the alarm that is playing right now. */
        val queuedAlarmIds: MutableSet<Long> = mutableSetOf()

        fun isQueuedAlarm(id: Long): Boolean = queuedAlarmIds.contains(id)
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

    /** A real-alarm start request that is waiting for its turn. */
    private data class RealAlarmRequest(
        val model: Alarm,
        val eventKey: String,
        val triggerAt: Long,
        val repeatWeekly: Boolean,
        val rampMs: Long,
        val startFull: Boolean,
        val attempts: Int = 0,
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

    /** Event key of the real alarm that owns the current player session. */
    private var currentEventKey: String? = null
    /** Scheduled trigger of the owning real alarm. */
    private var currentTriggerAt: Long = -1L
    /** True for a main alarm (as opposed to a quiet Smart Wake ramp). */
    private var currentRepeatWeekly: Boolean = true
    /** True for a full-volume main alarm (not a quiet Smart Wake ramp). */
    private var currentStartFull: Boolean = false

    /** Real alarms waiting for their turn behind the alarm that is playing now. */
    private val queuedSessions = ArrayDeque<RealAlarmRequest>()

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
        stopRealSession(clearActiveAlarm = queuedSessions.isEmpty())
        stopSelfWhenIdle()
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

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun fireJournal(): AlarmFireJournalRepository =
        (applicationContext as SleepRhythmApp).container.alarmFireJournal

    private fun alarmFireLaunch(block: suspend AlarmFireJournalRepository.() -> Unit) {
        serviceScope.launch { runCatching { fireJournal().block() } }
    }

    private fun alarmFireEventOf(request: RealAlarmRequest, state: AlarmFireState, attempts: Int): AlarmFireEvent =
        AlarmFireEvent(
            eventKey = request.eventKey,
            alarmId = request.model.id,
            scheduleRevision = request.model.scheduleRevision,
            triggerAt = request.triggerAt,
            startFull = request.startFull,
            state = state,
            attempts = attempts,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )

    private fun _dischargeOneShot(request: RealAlarmRequest) {
        val revision = request.model.scheduleRevision
        val triggerAt = request.triggerAt
        serviceScope.launch {
            runCatching {
                (applicationContext as SleepRhythmApp).container.alarmRepository.disableAfterOneShotTrigger(
                    request.model.id,
                    revision,
                    java.time.Instant.ofEpochMilli(triggerAt),
                )
            }
        }
    }

    private fun stopSelfWhenIdle() {
        if (queuedSessions.isNotEmpty()) {
            // The alarm that just finished was dismissed/stopped: the next
            // queued real alarm takes over the same service session.
            val next = queuedSessions.removeFirst()
            beginRealSession(next)
        } else {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        lastScreenWakeAcquired = false
        _activeAlarm.value = null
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
                val id = intent.getLongExtra("alarmId", -1L)
                if (id > 0L) stopAlarmFor(id) else {
                    stopAllSessions()
                    return START_NOT_STICKY
                }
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
        if (intent?.action == ACTION_START) {
            startRealAlarm(intent)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (testRunning) {
            // The service is going away: the check cannot continue. Report it
            // so the UI never waits for a result that will never come.
            finishTest(error = AlarmTestEvaluator.ERROR_SERVICE_STOPPED)
        }
        if (sessionOwner == AlarmSessionOwner.REAL) {
            stopRealSession()
        } else if (sessionOwner == AlarmSessionOwner.TEST) {
            finishTest(error = AlarmTestEvaluator.ERROR_SERVICE_STOPPED)
        }
        alarm = null
        testAlarm = null
        NotificationManagerCompat.from(this).cancel(NotificationHelper.ALARM_NOTIFICATION_ID)
        isRunning = false
        currentAlarmId = -1L
        currentEventKey = null
        queuedSessions.clear()
        AlarmService.queuedAlarmIds.clear()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Real alarm starts, queueing and session completion
    // ------------------------------------------------------------------

    private fun startRealAlarm(intent: Intent) {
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
        val startFull = intent.getBooleanExtra("startFull", false)
        val eventKey = intent.getStringExtra("fireEventKey")
        val triggerAt = intent.getLongExtra("triggerAt", System.currentTimeMillis()).toLong()
        val revision = intent.getLongExtra("scheduleRevision", 0L)
        val repeatWeekly = intent.getBooleanExtra("repeatWeekly", true)
        val attempts = intent.getIntExtra("attempt", 1)
        rampTotalMsOverride = intent.getLongExtra("rampMs", 0L).takeIf { it > 0 }

        val request = RealAlarmRequest(
            model = Alarm(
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
                enabled = true,
                repeatWeekly = repeatWeekly,
                snoozeMinutes = snooze,
                scheduleRevision = revision,
            ),
            eventKey = eventKey ?: AlarmFireKeys.main(id, triggerAt, revision),
            triggerAt = triggerAt,
            repeatWeekly = repeatWeekly,
            rampMs = rampTotalMsOverride ?: 0L,
            startFull = startFull,
            attempts = attempts,
        )

        val decision = AlarmQueuePolicy.decide(
            incomingFull = startFull,
            incomingEventKey = request.eventKey,
            currentEventKey = currentEventKey,
            currentFull = currentStartFull,
            // A running self-check is a session of its own: a real alarm must
            // preempt the countdown instead of starting behind it.
            realSessionActive = sessionOwner != AlarmSessionOwner.NONE || testRunning,
            alreadyQueued = queuedSessions.any { it.eventKey == request.eventKey },
            currentIsTest = sessionOwner == AlarmSessionOwner.TEST,
        )
        when (decision) {
            IncomingAlarmDecision.START_NOW -> beginRealSession(request)
            IncomingAlarmDecision.PREEMPT_CURRENT -> {
                Log.d(TAG, "Real alarm ${request.model.id} preempts the quiet wake ramp or the running check")
                // A real alarm that beats the self-check ends the check first: its
                // countdown must never start playback on top of the real alarm.
                if (testRunning) finishTest(error = AlarmTestEvaluator.ERROR_REAL_ALARM_FIRED)
                stopRealSession(clearActiveAlarm = false)
                beginRealSession(request)
            }
            IncomingAlarmDecision.ENQUEUE -> {
                queuedSessions.addLast(request)
                Log.d(TAG, "Alarm ${request.model.id} queued while alarm ${currentAlarmId} is ringing")
                AlarmService.queuedAlarmIds.add(request.model.id)
                alarmFireLaunch { transition(request.eventKey, AlarmFireState.QUEUED, null) }
                AlarmRetryScheduler(this).cancel(request.eventKey)
            }
            IncomingAlarmDecision.IGNORE_DUPLICATE -> {
                Log.d(TAG, "Duplicate start for ${request.eventKey} ignored, acknowledge the ringing session")
                // Only confirm playback started when there is actual playback
                val currentPlayback = playback
                if (currentPlayback != null && currentPlayback.isActive) {
                    alarmFireLaunch { transition(request.eventKey, AlarmFireState.PLAYBACK_STARTED, null) }
                }
            }
            IncomingAlarmDecision.IGNORE_QUIET -> {
                Log.d(TAG, "Quiet wake ignored while alarm ${currentAlarmId} is ringing")
            }
        }
    }

    private fun beginRealSession(request: RealAlarmRequest) {
        alarm = request.model
        sessionOwner = AlarmSessionOwner.REAL
        currentEventKey = request.eventKey
        currentTriggerAt = request.triggerAt
        currentRepeatWeekly = request.repeatWeekly
        currentStartFull = request.startFull
        // A new session (for example Smart Wake following a dismissed main
        // alarm) must never inherit the previous screen wake lock.
        releaseScreenWakeLock()
        val ringLimitMs = MAX_RING_MS + if (request.startFull) 0L else request.rampMs
        val start = startAlarmSession(
            request.model,
            owner = AlarmSessionOwner.REAL,
            startFull = request.startFull,
            ringLimitMs = ringLimitMs,
            event = request,
        )
        when (start) {
            is SessionStart.Started -> {
                acquireWakeLock()
                // Every real alarm session wakes the display, including the
                // quiet Smart Wake ramp; only the self-check stays in the back.
                // The screen lock lives as long as the session itself, whose
                // ramp can extend the auto-stop beyond the plain ring limit.
                acquireScreenWakeLock(ringLimitMs)
                alarmFireLaunch { transition(request.eventKey, AlarmFireState.PLAYBACK_STARTED, null) }
                AlarmRetryScheduler(this).cancel(request.eventKey)
                _dischargeOneShot(request)
            }
            is SessionStart.PlaybackFailed -> {
                // Nothing is audible: release all resources and retry.
                acquireWakeLock()
                val failedAttempt = request.attempts
                releaseSession()
                alarmFireLaunch {
                    transition(
                        request.eventKey,
                        AlarmFireState.RETRY_PENDING,
                        start.reason,
                        attempts = failedAttempt,
                    )
                }
                AlarmRetryScheduler(this).armForEvent(
                    eventKey = request.eventKey,
                    alarmId = request.model.id,
                    revision = request.model.scheduleRevision,
                    triggerAt = request.triggerAt,
                    startFull = request.startFull,
                    attempts = failedAttempt,
                )
                val failurePresentation = alarmSessionPresentation(AlarmSessionOwner.REAL, request.startFull)
                showSoundFailure(
                    request.model,
                    fullScreen = failurePresentation.fullScreen,
                    quietWake = failurePresentation.quietWake,
                    reason = start.reason,
                )
            }
            SessionStart.ForegroundRefused -> {
                // Without a foreground notification the process may be killed
                // and the alarm would silently fail; release all resources and retry.
                val failedAttempt = request.attempts
                releaseSession()
                alarmFireLaunch {
                    transition(
                        request.eventKey,
                        AlarmFireState.RETRY_PENDING,
                        "startForeground отклонён",
                        attempts = failedAttempt,
                    )
                }
                AlarmRetryScheduler(this).armForEvent(
                    eventKey = request.eventKey,
                    alarmId = request.model.id,
                    revision = request.model.scheduleRevision,
                    triggerAt = request.triggerAt,
                    startFull = request.startFull,
                    attempts = failedAttempt,
                )
                stopSelf()
            }
        }
    }

    private fun stopAlarmFor(id: Long) {
        val isCurrent = currentEventKey != null && alarm?.id == id
        if (isCurrent) {
            // A queued alarm takes over immediately: keep the published session
            // until the replacement is ready so the open alarm screen follows it.
            stopRealSession(clearActiveAlarm = queuedSessions.isEmpty())
            stopSelfWhenIdle()
            return
        }
        val index = queuedSessions.indexOfFirst { it.model.id == id }
        if (index < 0) {
            Log.d(TAG, "Stop ignored: no session for alarm $id (current=${currentAlarmId}, queue=${queuedSessions.size})")
            return
        }
        val queued = queuedSessions.removeAt(index)
        Log.d(TAG, "Queued alarm ${id} removed by user stop")
        AlarmService.queuedAlarmIds.remove(id)
        alarmFireLaunch { transition(queued.eventKey, AlarmFireState.COMPLETED, "Отменено пользователем") }
    }

    private fun stopAllSessions() {
        queuedSessions.forEach { queued ->
            alarmFireLaunch { transition(queued.eventKey, AlarmFireState.COMPLETED, "Отменено пользователем") }
        }
        queuedSessions.clear()
        AlarmService.queuedAlarmIds.clear()
        val currentKey = currentEventKey
        if (currentKey != null) {
            alarmFireLaunch { transition(currentKey, AlarmFireState.COMPLETED, "Остановка пользователем") }
        }
        releaseSession()
        stopSelf()
    }

    /** Ends the real session that currently owns the player. */
    private fun stopRealSession(clearActiveAlarm: Boolean = true) {
        val key = currentEventKey
        if (key != null) {
            alarmFireLaunch { transition(key, AlarmFireState.COMPLETED, "Остановлено пользователем или сервисом") }
        }
        currentEventKey = null
        currentTriggerAt = -1L
        sessionOwner = AlarmSessionOwner.NONE
        currentAlarmId = -1L
        currentStartFull = false
        releaseSession(clearActiveAlarm)
    }

    // ------------------------------------------------------------------
    // Self-check
    // ------------------------------------------------------------------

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

    // ------------------------------------------------------------------
    // Shared session lifecycle
    // ------------------------------------------------------------------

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
        event: RealAlarmRequest? = null,
    ): SessionStart {
        alarm = model
        sessionOwner = owner
        releaseScreenWakeLock()
        currentEventKey = event?.eventKey
        currentTriggerAt = event?.triggerAt ?: 0L
        currentRepeatWeekly = event?.repeatWeekly ?: true
        currentStartFull = startFull
        if (owner == AlarmSessionOwner.REAL) {
            currentAlarmId = model.id
        } else {
            currentAlarmId = -1L
        }
        val alarmVolumeMuted = isAlarmStreamMuted()
        val presentation = alarmSessionPresentation(owner, startFull)
        val isRealAlarm = presentation.fullScreen
        val quietWake = presentation.quietWake
        if (isRealAlarm) {
            // Publish before the notification: its full-screen intent may open
            // the alarm screen immediately.
            _activeAlarm.value = ActiveAlarmSession(
                alarmId = model.id,
                label = model.label,
                hour = model.hour,
                minute = model.minute,
                snoozeMinutes = model.snoozeMinutes,
                scheduleRevision = model.scheduleRevision,
                quietWake = quietWake,
                ringLimitMs = ringLimitMs,
            )
        }
        try {
            startForeground(
                NotificationHelper.ALARM_NOTIFICATION_ID,
                NotificationHelper.alarmNotification(
                    this,
                    model,
                    alarmVolumeMuted,
                    // Real alarms, including the quiet Smart Wake ramp, open the
                    // alarm screen over the keyguard; the self-check never does.
                    fullScreen = isRealAlarm,
                    quietWake = quietWake,
                    selfCheck = owner == AlarmSessionOwner.TEST,
                    soundFallback = false,
                ),
            )
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed for $owner session, alarm cannot run", e)
            sessionOwner = AlarmSessionOwner.NONE
            currentAlarmId = -1L
            alarm = null
            return SessionStart.ForegroundRefused
        }
        val timer = if (owner == AlarmSessionOwner.TEST) testAutoStop else autoStop
        handler.removeCallbacks(timer)
        handler.postDelayed(timer, ringLimitMs)
        requestAudioFocus()
        val outcome = startPlayback(model, startFull)
        lastFallbackUsed = outcome.fallbackUsed
        if (outcome.started && outcome.fallbackUsed) {
            // The selected melody disappeared: keep the user informed through
            // the same foreground notification instead of going silent.
            updateNotification(
                model,
                alarmVolumeMuted,
                fullScreen = isRealAlarm,
                quietWake = quietWake,
                soundFallback = true,
            )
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
        fullScreen: Boolean,
        quietWake: Boolean,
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
                    fullScreen = fullScreen,
                    quietWake = quietWake,
                    soundFallback = soundFallback,
                    soundFailed = soundFailed,
                ),
            )
        }.onFailure { Log.w(TAG, "Could not update the alarm notification", it) }
    }

    private fun showSoundFailure(model: Alarm, fullScreen: Boolean, quietWake: Boolean, reason: String) {
        Log.e(TAG, "Alarm ${model.id} is ringing silently: $reason")
        updateNotification(
            model,
            isAlarmStreamMuted(),
            fullScreen = fullScreen,
            quietWake = quietWake,
            soundFailed = true,
        )
    }

    // ------------------------------------------------------------------
    // Wake locks, audio focus and playback
    // ------------------------------------------------------------------

    /**
     * Releases playback, focus and wake locks. On a direct preemption the
     * caller keeps the published session until the replacement is ready, so
     * observers never see a transient "no alarm" while the screen is switching.
     */
    private fun releaseSession(clearActiveAlarm: Boolean = true) {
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
            .onFailure { Log.w(TAG, "MediaPlayer.release failed during release", it) }
        player = null
        releaseEnhancer()
        abandonAudioFocus()
        wakeLock?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
        wakeLock = null
        // A retry belongs to the occurrence that just ended; a new session
        // arms its own retry only after a start is refused.
        currentEventKey?.let { AlarmRetryScheduler(this).cancel(it) }
        releaseScreenWakeLock()
        sessionOwner = AlarmSessionOwner.NONE
        currentAlarmId = -1L
        if (clearActiveAlarm) _activeAlarm.value = null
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
     * Turns the screen on at the start of the main alarm or the Smart Wake
     * phase and keeps it on until the session ends, matching the system clock.
     * The full-screen intent is still the primary path; this wake lock covers
     * devices that open the notification without waking the display.
     */
    @Suppress("DEPRECATION")
    private fun acquireScreenWakeLock(timeoutMs: Long) {
        lastScreenWakeAcquired = false
        val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        val lock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "SleepRhythm:AlarmScreen",
        ).apply { setReferenceCounted(false) }
        screenWakeLock?.let { old -> runCatching { if (old.isHeld) old.release() } }
        screenWakeLock = lock
        runCatching { lock.acquire(timeoutMs + 60_000L) }
            .onSuccess { lastScreenWakeAcquired = true }
            .onFailure {
                lastScreenWakeAcquired = false
                Log.e(TAG, "Screen wake lock acquire failed", it)
            }
    }

    private fun releaseScreenWakeLock() {
        screenWakeLock?.let { lock ->
            runCatching { if (lock.isHeld) lock.release() }
                .onFailure { Log.w(TAG, "Screen wake lock release failed", it) }
        }
        screenWakeLock = null
        lastScreenWakeAcquired = false
    }

    private fun requestAudioFocus(): Boolean {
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
            runCatching { am.abandonAudioFocusRequest(request) }
            audioFocusRequest = null
        }
        Log.d(TAG, "Audio focus result=$result")
        return lastFocusAcquired
    }

    private fun handleAudioFocusChange(change: Int) {
        val controller = playback
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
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

    // ------------------------------------------------------------------
    // Playback internals
    // ------------------------------------------------------------------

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
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        return runCatching {
            am.getStreamMaxVolume(AudioManager.STREAM_ALARM) <= 0 ||
                am.getStreamVolume(AudioManager.STREAM_ALARM) <= 0
        }.getOrDefault(false)
    }
}
