package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import ru.sonnyritm.app.domain.model.AlarmSoundRef

sealed interface PreviewResult {
    data object Started : PreviewResult
    data class StartedWithFallback(val message: String) : PreviewResult
    data class Failed(val message: String) : PreviewResult
    data object Stopped : PreviewResult
}

/**
 * One preview session at a time. Selecting another melody always stops the
 * previous player, so two sounds can never overlap. It deliberately uses the
 * same [AlarmAudioFactory] as the real alarm: USAGE_ALARM output, the same
 * user volume and the same optional LoudnessEnhancer.
 *
 * @param startFrom optional starting level for a test ramp (e.g. 0.05 for a
 *   quiet start). Defaults to 0.05f so a test always starts from the quietest
 *   level and grows to the requested volume.
 * @param rampMs optional test ramp length; when > 0 the preview grows from
 *   [startFrom] up to [volume] over this duration and stops afterwards.
 */
class AlarmPreviewPlayer(
    private val context: Context,
    private val maxPreviewMs: Long = 20_000L,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var audio: OpenedAlarmAudio? = null
    private var onStopped: (() -> Unit)? = null
    private var rampStep: Runnable? = null

    var playingKey: String? = null
        private set

    private val autoStop = Runnable { stopAndNotify() }

    fun toggle(
        ref: AlarmSoundRef,
        volume: Float,
        louder: Boolean,
        onStopped: () -> Unit,
    ): PreviewResult {
        if (playingKey == ref.storageValue) {
            stopAndNotify()
            return PreviewResult.Stopped
        }
        return play(ref, volume, louder, onStopped)
    }

    fun play(
        ref: AlarmSoundRef,
        volume: Float,
        louder: Boolean,
        onStopped: () -> Unit,
        startFrom: Float = 0.05f,
        rampMs: Long = 0L,
        autoStopMs: Long = maxPreviewMs,
    ): PreviewResult {
        stopInternal(notify = false)
        val opened = runCatching { AlarmAudioFactory.open(context, ref, louder) }
            .getOrElse { error ->
                Log.w("AlarmPreviewPlayer", "Preview failed for ${ref.storageValue}", error)
                return PreviewResult.Failed(
                    "Не удалось воспроизвести мелодию. Файл удалён, перемещён или доступ к нему потерян — выберите другую мелодию.",
                )
            }
        return try {
            opened.player.isLooping = false
            val startLevel = startFrom.coerceIn(0.05f, LoudnessPolicy.playerVolume(volume))
            opened.player.setVolume(startLevel, startLevel)
            if (rampMs > 0) {
                val startAt = SystemClock.elapsedRealtime()
                val target = LoudnessPolicy.playerVolume(volume)
                val step = object : Runnable {
                    override fun run() {
                        if (audio !== opened) return
                        val progress = ((SystemClock.elapsedRealtime() - startAt) / rampMs.toFloat()).coerceIn(0f, 1f)
                        val v = (startLevel + (target - startLevel) * progress).coerceIn(startLevel, target)
                        runCatching { opened.player.setVolume(v, v) }
                        if (progress < 1f) {
                            handler.postDelayed(this, 200)
                        } else {
                            runCatching { opened.player.setVolume(target, target) }
                            handler.removeCallbacks(this)
                            rampStep = null
                        }
                    }
                }
                rampStep = step
                handler.post(step)
            }
            opened.player.start()
            audio = opened
            this.onStopped = onStopped
            playingKey = ref.storageValue
            handler.postDelayed(autoStop, if (rampMs > 0) rampMs else autoStopMs)
            if (opened.fallbackUsed) {
                PreviewResult.StartedWithFallback(
                    "Выбранная мелодия недоступна, играет встроенная «Рассвет». Выберите другой звук.",
                )
            } else {
                PreviewResult.Started
            }
        } catch (error: Exception) {
            Log.w("AlarmPreviewPlayer", "Preview start failed for ${ref.storageValue}", error)
            opened.release()
            PreviewResult.Failed("Не удалось запустить воспроизведение. Попробуйте другую мелодию.")
        }
    }

    fun stop() = stopAndNotify()

    fun release() {
        handler.removeCallbacks(autoStop)
        rampStep?.let { handler.removeCallbacks(it) }
        rampStep = null
        stopInternal(notify = false)
        onStopped = null
    }

    fun stopAndNotify() {
        val callback = onStopped
        stopInternal(notify = false)
        callback?.invoke()
    }

    private fun stopInternal(notify: Boolean) {
        handler.removeCallbacks(autoStop)
        rampStep?.let { handler.removeCallbacks(it) }
        rampStep = null
        val previous = audio
        audio = null
        playingKey = null
        if (notify) onStopped?.invoke()
        previous?.let {
            runCatching { if (it.player.isPlaying) it.player.pause() }
            it.release()
        }
    }
}
