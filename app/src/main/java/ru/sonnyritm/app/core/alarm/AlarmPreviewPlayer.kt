package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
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
 * Relative MediaPlayer gain for the preview.
 *
 * `1.0f` does not raise the phone volume: it means "no extra attenuation", so
 * the actual loudness is exactly the system media-stream volume. The alarm
 * volume setting never participates in preview playback.
 */
object PreviewVolumePolicy {
    const val NORMAL_LEVEL = 1f
    const val TEST_START_LEVEL = 0.05f
    const val TEST_RAMP_MS = 12_000L

    fun startLevel(testMode: Boolean): Float = if (testMode) TEST_START_LEVEL else NORMAL_LEVEL

    fun targetLevel(): Float = NORMAL_LEVEL

    /** Linear ramp from [startLevel] to [targetLevel], clamped to a safe range. */
    fun levelAt(startLevel: Float, progress: Float): Float {
        val clampedStart = startLevel.coerceIn(0f, NORMAL_LEVEL)
        val clampedProgress = progress.coerceIn(0f, 1f)
        return (clampedStart + (NORMAL_LEVEL - clampedStart) * clampedProgress).coerceIn(0f, NORMAL_LEVEL)
    }
}

/**
 * Small surface the melody dialog depends on. It exists so the Play/Stop
 * wiring can be tested with a fake controller without touching real audio.
 *
 * There is deliberately no alarm-volume parameter: preview loudness is the
 * phone's media volume, never the alarm volume slider.
 */
interface AlarmPreviewController {
    val playingKey: String?

    fun toggle(
        ref: AlarmSoundRef,
        onStopped: () -> Unit,
        startFrom: Float = PreviewVolumePolicy.NORMAL_LEVEL,
        rampMs: Long = 0L,
        autoStopMs: Long = 20_000L,
    ): PreviewResult

    fun stop()

    fun release()
}

/**
 * One preview session at a time. Selecting another melody always stops the
 * previous player, so two sounds can never overlap. It deliberately uses a
 * media-stream role, unlike the real alarm: preview output follows the phone's
 * media volume and never gets the alarm LoudnessEnhancer or the alarm volume
 * setting.
 *
 * Audio focus is requested *before* the player starts: without a granted focus
 * nothing is played and the caller gets [PreviewResult.Failed]. A transient
 * loss pauses the player, a gain resumes it, a permanent loss stops the
 * session. Every stop path releases the focus, the player and the enhancer.
 *
 * @param startFrom relative MediaPlayer gain at the start. Normal preview uses
 *   [PreviewVolumePolicy.NORMAL_LEVEL] (1.0f, i.e. no extra attenuation); the
 *   test mode starts at [PreviewVolumePolicy.TEST_START_LEVEL].
 * @param rampMs optional test ramp length; when > 0 the preview grows from
 *   [startFrom] to [PreviewVolumePolicy.NORMAL_LEVEL] over this duration.
 */
class AlarmPreviewPlayer(
    private val context: Context,
    private val maxPreviewMs: Long = 20_000L,
) : AlarmPreviewController {
    private val handler = Handler(Looper.getMainLooper())
    private var audio: OpenedAlarmAudio? = null
    private var onStopped: (() -> Unit)? = null
    private var rampStep: Runnable? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    /** Bumped on every stop so late focus callbacks of an old session are ignored. */
    private var sessionToken = 0
    private var pausedByFocusLoss = false

    /**
     * Last relative gain actually applied to the preview player. Exposed for
     * instrumented tests; it is not the phone's media volume.
     */
    @Volatile var lastRelativeVolume: Float = 0f
        private set

    override var playingKey: String? = null
        private set

    private val autoStop = Runnable { stopAndNotify() }

    override fun toggle(
        ref: AlarmSoundRef,
        onStopped: () -> Unit,
        startFrom: Float,
        rampMs: Long,
        autoStopMs: Long,
    ): PreviewResult {
        if (playingKey == ref.storageValue) {
            stopAndNotify()
            return PreviewResult.Stopped
        }
        return play(ref, onStopped, startFrom, rampMs, autoStopMs)
    }

    fun play(
        ref: AlarmSoundRef,
        onStopped: () -> Unit,
        startFrom: Float = PreviewVolumePolicy.NORMAL_LEVEL,
        rampMs: Long = 0L,
        autoStopMs: Long = maxPreviewMs,
    ): PreviewResult {
        // Switching melodies: release the previous focus *before* asking for a new one.
        stopInternal(notify = false)
        // Focus first: nothing may play without a granted focus.
        if (!requestFocus()) {
            Log.w("AlarmPreviewPlayer", "Audio focus was not granted for preview of ${ref.storageValue}")
            return PreviewResult.Failed(
                "Не удалось получить аудиофокус: сейчас играет другое приложение. Остановите его и повторите.",
            )
        }
        val opened = runCatching { AlarmAudioFactory.openPreview(context, ref) }
            .getOrElse { error ->
                Log.w("AlarmPreviewPlayer", "Preview failed for ${ref.storageValue}", error)
                abandonFocus()
                return PreviewResult.Failed(
                    "Не удалось воспроизвести мелодию. Файл удалён, перемещён или доступ к нему потерян — выберите другую мелодию.",
                )
            }
        return try {
            opened.player.isLooping = false
            val startLevel = startFrom.coerceIn(0f, PreviewVolumePolicy.NORMAL_LEVEL)
            fun applyLevel(value: Float) {
                runCatching { opened.player.setVolume(value, value) }
                lastRelativeVolume = value
            }
            applyLevel(startLevel)
            opened.player.start()
            audio = opened
            this.onStopped = onStopped
            playingKey = ref.storageValue
            pausedByFocusLoss = false
            if (rampMs > 0) {
                val startAt = SystemClock.elapsedRealtime()
                val step = object : Runnable {
                    override fun run() {
                        if (audio !== opened) return
                        val progress = ((SystemClock.elapsedRealtime() - startAt) / rampMs.toFloat()).coerceIn(0f, 1f)
                        val v = PreviewVolumePolicy.levelAt(startLevel, progress)
                        applyLevel(v)
                        if (progress < 1f) {
                            handler.postDelayed(this, 200)
                        } else {
                            applyLevel(PreviewVolumePolicy.targetLevel())
                            handler.removeCallbacks(this)
                            rampStep = null
                        }
                    }
                }
                rampStep = step
                handler.post(step)
            }
            handler.postDelayed(autoStop, autoStopMs)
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
            abandonFocus()
            PreviewResult.Failed("Не удалось запустить воспроизведение. Попробуйте другую мелодию.")
        }
    }

    override fun stop() = stopAndNotify()

    override fun release() {
        stopInternal(notify = false)
        onStopped = null
    }

    fun stopAndNotify() {
        val callback = onStopped
        stopInternal(notify = false)
        callback?.invoke()
    }

    private fun stopInternal(notify: Boolean) {
        sessionToken++
        handler.removeCallbacks(autoStop)
        rampStep?.let { handler.removeCallbacks(it) }
        rampStep = null
        val previous = audio
        audio = null
        playingKey = null
        lastRelativeVolume = 0f
        pausedByFocusLoss = false
        abandonFocus()
        if (notify) onStopped?.invoke()
        previous?.let {
            runCatching { if (it.player.isPlaying) it.player.pause() }
            it.release()
        }
    }

    private fun abandonFocus() {
        val request = audioFocusRequest
        if (request != null) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            runCatching { am?.abandonAudioFocusRequest(request) }
            audioFocusRequest = null
        }
    }

    private fun requestFocus(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val token = sessionToken
        val attrs = AlarmAudioRole.PREVIEW.toAudioAttributes()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                // Late callbacks of an already stopped session must be ignored.
                if (token != sessionToken) return@setOnAudioFocusChangeListener
                handler.post { handleFocusChange(change) }
            }
            .build()
        val result = runCatching { am.requestAudioFocus(request) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        audioFocusRequest = if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) request else null
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun handleFocusChange(change: Int) {
        val current = audio ?: return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                Log.w("AlarmPreviewPlayer", "Audio focus lost during preview; stopping preview")
                stopAndNotify()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Pause but keep the session: a later GAIN resumes it.
                runCatching { if (current.player.isPlaying) current.player.pause() }
                pausedByFocusLoss = true
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByFocusLoss) {
                    pausedByFocusLoss = false
                    runCatching { current.player.start() }
                }
            }
        }
    }
}
