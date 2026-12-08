package ru.sonnyritm.app.core.alarm

/** What the service must do with an incoming real-alarm start request. */
enum class IncomingAlarmDecision {
    /** Nothing is ringing: start this alarm immediately. */
    START_NOW,

    /** A quiet Smart Wake ramp is playing and the main alarm is due: replace it. */
    PREEMPT_CURRENT,

    /** Another real alarm is already audible: keep this one pending, never mix. */
    ENQUEUE,

    /** The same event is already ringing or queued: acknowledge, do not restart. */
    IGNORE_DUPLICATE,

    /** A quiet Smart Wake request arrived while a louder full alarm already rings. */
    IGNORE_QUIET,
}

/**
 * Pure rules for simultaneous alarms. One MediaPlayer stays the single source
 * of audio: alarms are serialized instead of overlaid, and a dismissed alarm
 * advances to the next queued one.
 */
object AlarmQueuePolicy {
    fun decide(
        incomingFull: Boolean,
        incomingEventKey: String?,
        currentEventKey: String?,
        currentFull: Boolean,
        realSessionActive: Boolean,
        alreadyQueued: Boolean,
        currentIsTest: Boolean = false,
    ): IncomingAlarmDecision = when {
        alreadyQueued -> IncomingAlarmDecision.IGNORE_DUPLICATE
        incomingEventKey != null && incomingEventKey == currentEventKey ->
            IncomingAlarmDecision.IGNORE_DUPLICATE
        !realSessionActive -> IncomingAlarmDecision.START_NOW
        // A real alarm always ends a pending or playing self-check session.
        currentIsTest && incomingFull -> IncomingAlarmDecision.PREEMPT_CURRENT
        incomingFull && !currentFull -> IncomingAlarmDecision.PREEMPT_CURRENT
        incomingFull -> IncomingAlarmDecision.ENQUEUE
        // Smart Wake must never interrupt a real alarm that is already ringing.
        else -> IncomingAlarmDecision.IGNORE_QUIET
    }
}
