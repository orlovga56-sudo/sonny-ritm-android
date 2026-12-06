package ru.sonnyritm.app.core.alarm

/**
 * Monotonic time source. Wall-clock time must never drive the ramp: the user
 * may change the system clock or the time zone while the alarm is ringing.
 */
fun interface PlaybackClock {
    fun elapsedRealtimeMs(): Long
}

/** The small part of MediaPlayer that the playback state machine needs. */
interface PlaybackOutput {
    val isPlaying: Boolean
    fun start()
    fun pause()
    fun setVolume(volume: Float)
}

/**
 * State machine for one alarm playback session.
 *
 * The controller owns all time accounting. A ramp progresses only while the
 * session is [Phase.RAMPING]: pausing for an audio-focus loss freezes the
 * elapsed active time, and a gain resumes from exactly that point. Volume is
 * always derived from monotonic elapsed time, so a delayed handler tick can
 * never leave the volume stuck at its initial value.
 */
class AlarmPlaybackController(
    private val clock: PlaybackClock,
    private val output: PlaybackOutput,
) {
    enum class Phase { IDLE, RAMPING, SUSTAINING, PAUSED_FOCUS, STOPPED }

    data class Config(
        val targetVolume: Float,
        val rampMs: Long,
        val gradual: Boolean,
        val startFull: Boolean,
    )

    var phase: Phase = Phase.IDLE
        private set

    private var config = Config(targetVolume = 0f, rampMs = 0L, gradual = false, startFull = true)
    private var duck = 1f
    private var accumulatedActiveMs = 0L
    private var resumedAtMs = 0L
    private var lastVolume = 0f

    val isRamping: Boolean get() = phase == Phase.RAMPING
    val isActive: Boolean get() = phase != Phase.IDLE && phase != Phase.STOPPED

    /** Starts a new session and returns the initial volume. */
    fun start(config: Config): Float {
        this.config = config.copy(
            targetVolume = config.targetVolume.coerceIn(0f, 1f),
            rampMs = config.rampMs.coerceAtLeast(0L),
        )
        duck = 1f
        accumulatedActiveMs = 0L
        resumedAtMs = clock.elapsedRealtimeMs()
        phase = if (!config.startFull && config.gradual && config.rampMs > 0L) {
            Phase.RAMPING
        } else {
            Phase.SUSTAINING
        }
        lastVolume = currentVolumeLocked()
        output.setVolume(lastVolume)
        output.start()
        return lastVolume
    }

    /**
     * Advances a running ramp. Returns the volume that was applied. A finished
     * ramp moves to [Phase.SUSTAINING] and never exceeds the target volume.
     */
    fun tick(): Float {
        if (phase == Phase.STOPPED || phase == Phase.IDLE) return 0f
        if (phase == Phase.RAMPING && elapsedNowLocked() >= config.rampMs) {
            accumulatedActiveMs = config.rampMs
            phase = Phase.SUSTAINING
        }
        lastVolume = currentVolumeLocked()
        output.setVolume(lastVolume)
        return lastVolume
    }

    /** Re-applies the current value, e.g. when ducking changes. */
    fun applyCurrentVolume(): Float {
        if (phase == Phase.STOPPED || phase == Phase.IDLE) return 0f
        lastVolume = currentVolumeLocked()
        output.setVolume(lastVolume)
        return lastVolume
    }

    /**
     * Handles AUDIOFOCUS_LOSS_TRANSIENT. The active ramp time is frozen and
     * the player is paused; no time spent paused is ever accounted for.
     */
    fun pauseForFocus() {
        if (phase == Phase.STOPPED || phase == Phase.IDLE || phase == Phase.PAUSED_FOCUS) return
        if (phase == Phase.RAMPING) {
            accumulatedActiveMs = elapsedNowLocked().coerceIn(0L, config.rampMs)
        }
        phase = Phase.PAUSED_FOCUS
        if (output.isPlaying) runCatching { output.pause() }
    }

    /** AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: keep ramping, lower the volume. */
    fun duckVolume(factor: Float) {
        if (phase == Phase.STOPPED || phase == Phase.IDLE) return
        duck = factor.coerceIn(0f, 1f)
        applyCurrentVolume()
    }

    /**
     * Handles AUDIOFOCUS_GAIN. A player paused by a transient loss is started
     * again; a ramp continues from its frozen position. Repeated gains are
     * idempotent and never restart the ramp.
     */
    fun focusGained() {
        if (phase == Phase.STOPPED || phase == Phase.IDLE) return
        duck = 1f
        if (phase == Phase.PAUSED_FOCUS) {
            // Starting can fail if the player was released or the system
            // revoked audio playback; keep the paused state so a later gain can
            // still retry instead of starting a second ramp from zero.
            val started = runCatching { output.start() }.isSuccess
            if (started) {
                phase = if (config.gradual && !config.startFull && accumulatedActiveMs < config.rampMs) {
                    // accumulatedActiveMs is the frozen base; time starts
                    // counting from now, not retroactively from before the pause.
                    resumedAtMs = clock.elapsedRealtimeMs()
                    Phase.RAMPING
                } else {
                    accumulatedActiveMs = config.rampMs
                    Phase.SUSTAINING
                }
            }
        }
        applyCurrentVolume()
    }

    /**
     * Final stop. No later focus gain, tick or handler may restart playback.
     */
    fun stop() {
        if (phase == Phase.STOPPED) return
        phase = Phase.STOPPED
        duck = 1f
        accumulatedActiveMs = 0L
        if (output.isPlaying) runCatching { output.pause() }
    }

    private fun elapsedNowLocked(): Long {
        val extra = (clock.elapsedRealtimeMs() - resumedAtMs).coerceAtLeast(0L)
        return (accumulatedActiveMs + extra).coerceIn(0L, config.rampMs.coerceAtLeast(0L))
    }

    private fun currentVolumeLocked(): Float = when (phase) {
        Phase.RAMPING -> AlarmVolume.volumeAt(
            startVolume = START_VOLUME.coerceAtMost(config.targetVolume),
            targetVolume = config.targetVolume,
            rampMs = config.rampMs,
            elapsedMs = elapsedNowLocked(),
            duckFactor = duck,
        )
        Phase.SUSTAINING, Phase.PAUSED_FOCUS -> AlarmVolume.fullVolume(duck, config.targetVolume)
        Phase.IDLE, Phase.STOPPED -> 0f
    }

    companion object {
        const val START_VOLUME = 0.05f
    }
}
