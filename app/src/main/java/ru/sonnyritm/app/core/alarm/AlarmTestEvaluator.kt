package ru.sonnyritm.app.core.alarm

/**
 * Pure decision logic of the «Проверить будильник» self-check. Kept free of
 * Android types so the outcome rules can be unit-tested on the JVM: a check is
 * only "started" when playback really began, no error was recorded and the
 * playback phase is an active one.
 */
object AlarmTestEvaluator {
    /** Phases in which a test session counts as audibly running. */
    private val ACTIVE_PHASES = setOf(
        AlarmPlaybackController.Phase.RAMPING,
        AlarmPlaybackController.Phase.SUSTAINING,
        AlarmPlaybackController.Phase.PAUSED_FOCUS,
    )

    const val ERROR_REAL_ALARM_RUNNING = "Будильник уже играет: проверка звука сейчас невозможна."
    const val ERROR_CANCELLED = "Проверка отменена."
    const val ERROR_REAL_ALARM_FIRED = "Проверка отменена: сработал настоящий будильник."
    const val ERROR_NOT_STARTED = "Не удалось запустить звук проверки."

    fun evaluate(
        playbackStarted: Boolean,
        finalPhase: AlarmPlaybackController.Phase?,
        error: String?,
    ): Boolean {
        if (error != null) return false
        if (!playbackStarted) return false
        // A missing controller means nothing was ever started: never a success.
        val phase = finalPhase ?: return false
        return phase in ACTIVE_PHASES
    }

    /** Resolves the user-facing error for a check that did not start. */
    fun resolveError(
        playbackStarted: Boolean,
        finalPhase: AlarmPlaybackController.Phase?,
        error: String?,
    ): String? {
        if (error != null) return error
        if (evaluate(playbackStarted, finalPhase, null)) return null
        return ERROR_NOT_STARTED
    }
}
