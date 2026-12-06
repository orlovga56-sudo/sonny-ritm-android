package ru.sonnyritm.app.core.alarm

import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Lifecycle of one «Проверить будильник» run as the UI sees it. */
enum class AlarmTestPhase {
    /** Nothing is running. [AlarmTestState.result] may hold the last outcome. */
    IDLE,
    /** The 10 s countdown before the check starts playing. */
    COUNTDOWN,
    /** The check is playing right now. */
    PLAYING,
}

/**
 * Observable state of the user-initiated alarm self-check. A single immutable
 * snapshot replaces the former static listener lambdas: the service publishes,
 * the UI collects, and an Activity recreation can never lose or duplicate the
 * state.
 */
data class AlarmTestState(
    val phase: AlarmTestPhase = AlarmTestPhase.IDLE,
    /** Milliseconds left before playback starts; only meaningful in [AlarmTestPhase.COUNTDOWN]. */
    val countdownRemainingMs: Long = 0L,
    /** Outcome of the last finished check; `null` while a check is running or was never started. */
    val result: AlarmTestResult? = null,
) {
    val isRunning: Boolean get() = phase != AlarmTestPhase.IDLE
}

/**
 * Outcome of a user-initiated «Проверить будильник» run. The check never
 * touches real alarms, schedule revisions or the sleep history.
 */
data class AlarmTestResult(
    val startedAtMs: Long,
    val endedAtMs: Long,
    val started: Boolean,
    val fallbackUsed: Boolean,
    val playedSoundKey: String?,
    val playedFallbackSoundKey: String?,
    val audioFocusAcquired: Boolean,
    val loudnessApplied: Boolean,
    val error: String?,
)

/**
 * Process-wide holder of the self-check state. It lives outside the service so
 * that the UI can read it before the service exists and after it is gone, and
 * so that a service destroyed mid-check leaves a readable error instead of a
 * dangling listener.
 */
object AlarmTestStateHolder {
    private val _state = MutableStateFlow(AlarmTestState())
    val state: StateFlow<AlarmTestState> = _state.asStateFlow()

    /** Called only by [AlarmService]; every transition goes through here. */
    fun publish(state: AlarmTestState) {
        _state.value = state
    }

    /**
     * Clears a finished result once the user has seen it. A running check is
     * never interrupted: only an IDLE state with a result is reset.
     *
     * @return true when a result was cleared.
     */
    fun acknowledgeResult(): Boolean {
        var cleared = false
        _state.update { current ->
            if (current.phase == AlarmTestPhase.IDLE && current.result != null) {
                cleared = true
                AlarmTestState()
            } else {
                current
            }
        }
        return cleared
    }

    @VisibleForTesting
    fun resetForTest() {
        _state.value = AlarmTestState()
    }
}
