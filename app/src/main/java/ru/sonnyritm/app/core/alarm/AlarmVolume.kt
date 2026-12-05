package ru.sonnyritm.app.core.alarm

/**
 * Pure calculation of the alarm ramp volume.
 *
 * Extracted from [ru.sonnyritm.app.core.alarm.AlarmService] so the smooth ramp
 * and the Audio Focus duck behaviour can be unit tested without a MediaPlayer.
 *
 * Rules:
 * - the ramp starts at a low volume and grows linearly to the user-selected
 *   target over [rampMs];
 * - an Audio Focus loss may multiply the in-progress value by [duckFactor]
 *   (typically 0.2) without consuming ramp progress;
 * - restoring the focus simply restores [duckFactor] to 1 and continues from
 *   the already elapsed ramp time, so no jump to the target volume happens;
 * - the result is never above the target volume.
 */
object AlarmVolume {
    const val DEFAULT_RAMP_MS = 30_000L

    fun volumeAt(
        startVolume: Float,
        targetVolume: Float,
        rampMs: Long,
        elapsedMs: Long,
        duckFactor: Float = 1f,
    ): Float {
        if (rampMs <= 0L) return (startVolume * duckFactor).coerceAtLeast(0f)
        val progress = (elapsedMs.toFloat() / rampMs).coerceIn(0f, 1f)
        val started = startVolume + (targetVolume - startVolume) * progress
        val ducked = started * duckFactor
        // The ramp must never exceed the user-selected target volume.
        return ducked.coerceIn(0f, targetVolume)
    }

    fun isFinished(rampMs: Long, elapsedMs: Long): Boolean = elapsedMs >= rampMs

    fun fullVolume(duckFactor: Float = 1f, targetVolume: Float = 1f): Float = (targetVolume * duckFactor).coerceIn(0f, targetVolume)
}
