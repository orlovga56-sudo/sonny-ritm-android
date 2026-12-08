package ru.sonnyritm.app.core.alarm

/**
 * Lifecycle of one alarm occurrence. Only an explicit confirmation from the
 * service after `MediaPlayer.start()` moves an event to [PLAYBACK_STARTED];
 * a successful `startForegroundService()` call alone never does.
 */
enum class AlarmFireState {
    /** The occurrence was handed to AlarmManager (a token, not a proof of delivery). */
    SCHEDULED,

    /** AlarmReceiver got the broadcast and persisted it. */
    RECEIVED,

    /** The occurrence was atomically claimed in Room. */
    ACCEPTED,

    /** A start request for AlarmService is in flight; a retry watchdog is armed. */
    SERVICE_START_REQUESTED,

    /** The service accepted the request but another real alarm is ringing first. */
    QUEUED,

    /** MediaPlayer actually started for this event. Retries stop here. */
    PLAYBACK_STARTED,

    /** The last start attempt failed; a bounded retry is pending. */
    RETRY_PENDING,

    /** The user stopped or snoozed the event. */
    COMPLETED,

    /** Retries were exhausted or the alarm no longer exists. */
    FAILED,

    /** The event became stale (edited/deleted alarm) before it could ring. */
    CANCELED,
}

data class AlarmFireEvent(
    val eventKey: String,
    val alarmId: Long,
    val scheduleRevision: Long,
    val triggerAt: Long,
    val startFull: Boolean,
    val state: AlarmFireState,
    val attempts: Int = 0,
    val claimed: Boolean = false,
    val lastError: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
) {
    companion object {
        fun main(
            alarmId: Long,
            triggerAt: Long,
            revision: Long,
            startFull: Boolean = true,
            state: AlarmFireState = AlarmFireState.SCHEDULED,
            now: Long = System.currentTimeMillis(),
        ): AlarmFireEvent = AlarmFireEvent(
            eventKey = AlarmFireKeys.main(alarmId, triggerAt, revision),
            alarmId = alarmId,
            scheduleRevision = revision,
            triggerAt = triggerAt,
            startFull = startFull,
            state = state,
            createdAt = now,
            updatedAt = now,
        )

        fun snooze(
            alarmId: Long,
            triggerAt: Long,
            revision: Long,
            now: Long = System.currentTimeMillis(),
        ): AlarmFireEvent = AlarmFireEvent(
            eventKey = AlarmFireKeys.snooze(alarmId, triggerAt, revision),
            alarmId = alarmId,
            scheduleRevision = revision,
            triggerAt = triggerAt,
            startFull = true,
            state = AlarmFireState.SCHEDULED,
            createdAt = now,
            updatedAt = now,
        )
    }
}

object AlarmFireKeys {
    fun main(alarmId: Long, triggerAt: Long, revision: Long): String =
        "main:$alarmId:$triggerAt:$revision"

    fun snooze(alarmId: Long, triggerAt: Long, revision: Long): String =
        "snooze:$alarmId:$triggerAt:$revision"
}

/**
 * Pure transition rules of the fire journal. They are unit-tested on the JVM:
 * Android code only persists their decisions.
 */
object AlarmFirePolicy {
    /** Initial attempt plus three bounded retries. */
    const val MAX_ATTEMPTS = 4

    /** Attempts that have not finished yet and may be resumed after a restart. */
    val unfinishedStates = setOf(
        AlarmFireState.RECEIVED,
        AlarmFireState.ACCEPTED,
        AlarmFireState.SERVICE_START_REQUESTED,
        AlarmFireState.QUEUED,
        AlarmFireState.RETRY_PENDING,
    )

    fun isFinished(state: AlarmFireState): Boolean =
        state == AlarmFireState.COMPLETED || state == AlarmFireState.FAILED || state == AlarmFireState.CANCELED

    /**
     * A duplicate broadcast may resume an unfinished event, but must never
     * restart one that is already ringing or finished. A queued occurrence is
     * unfinished by definition: it waits for its turn and may be retried.
     */
    fun acceptsDelivery(event: AlarmFireEvent): Boolean = when (event.state) {
        AlarmFireState.SCHEDULED,
        AlarmFireState.RECEIVED,
        AlarmFireState.ACCEPTED,
        AlarmFireState.SERVICE_START_REQUESTED,
        AlarmFireState.QUEUED,
        AlarmFireState.RETRY_PENDING,
        -> true
        AlarmFireState.PLAYBACK_STARTED,
        AlarmFireState.COMPLETED,
        AlarmFireState.FAILED,
        AlarmFireState.CANCELED,
        -> false
    }

    /** The service may (re)start playback only for an unfinished event. */
    fun shouldStartPlayback(event: AlarmFireEvent): Boolean =
        event.state in unfinishedStates || event.state == AlarmFireState.SCHEDULED

    /**
     * A retry is allowed only while the event is unfinished and the attempt
     * budget is not exhausted. [event.attempts] counts started attempts.
     */
    fun canRetry(event: AlarmFireEvent): Boolean =
        event.state in unfinishedStates && event.attempts < MAX_ATTEMPTS

    /**
     * Delay before the next attempt, based on how many attempts already
     * started. Short first step keeps the alarm close to its scheduled time;
     * later steps avoid a busy loop while still trying within the ring window.
     */
    fun retryDelayMs(attempts: Int): Long = when (attempts.coerceAtLeast(1)) {
        1 -> 15_000L
        2 -> 45_000L
        3 -> 120_000L
        else -> 300_000L
    }

    /** True when no further retry can be made and the event must be failed. */
    fun exhausted(event: AlarmFireEvent): Boolean =
        event.state in unfinishedStates && event.attempts >= MAX_ATTEMPTS

    /**
     * The attempt number this delivery will start with: the initial delivery
     * is attempt one, every retry increments it.
     */
    fun nextAttempt(event: AlarmFireEvent): Int = (event.attempts + 1).coerceAtLeast(1)

    /**
     * After an alarm is edited or deleted its revision changes. An in-flight
     * event for the old revision must not ring.
     */
    fun staleAgainst(event: AlarmFireEvent, storedRevision: Long?): Boolean =
        storedRevision == null || event.scheduleRevision != storedRevision
}
