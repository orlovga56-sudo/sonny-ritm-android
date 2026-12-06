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
    const val ERROR_FOREGROUND_REFUSED =
        "Система не разрешила показать уведомление проверки, звук не запускался."
    const val ERROR_SERVICE_STOPPED = "Проверка прервана: служба будильника была остановлена."
    const val ERROR_MELODY_UNAVAILABLE =
        "Не удалось открыть ни выбранную, ни резервную мелодию. Проверьте настройки звука."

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

    /**
     * Human-readable summary of a finished check. The UI shows this text
     * verbatim, so it must explain both success and the concrete failure
     * reason instead of exposing raw flags.
     */
    fun describe(result: AlarmTestResult): String {
        result.error?.let { return it }
        if (!result.started) return ERROR_NOT_STARTED
        val parts = mutableListOf("звук воспроизводится")
        parts += if (result.audioFocusAcquired) {
            "аудиофокус получен"
        } else {
            "аудиофокус не получен — другие приложения могут звучать одновременно"
        }
        parts += if (result.loudnessApplied) {
            "усиление «Громче» применено"
        } else {
            "усиление «Громче» не применено"
        }
        if (result.fallbackUsed) {
            parts += "выбранная мелодия недоступна, играла резервная"
        }
        return "Проверка прошла: " + parts.joinToString(", ") + "."
    }
}
