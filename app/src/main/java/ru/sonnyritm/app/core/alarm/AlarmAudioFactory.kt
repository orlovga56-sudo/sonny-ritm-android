package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import ru.sonnyritm.app.R
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

/** Raised when the requested melody cannot be opened for any reason. */
class AlarmSoundUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A prepared player plus the optional loudness enhancer attached to it. */
class OpenedAlarmAudio(
    val player: MediaPlayer,
    val enhancer: LoudnessEnhancer?,
    val requested: AlarmSoundRef,
    val played: AlarmSoundRef,
    val fallbackUsed: Boolean,
    val role: AlarmAudioRole,
    val audioAttributes: AudioAttributes,
) {
    fun release() {
        runCatching {
            if (enhancer != null) {
                enhancer.enabled = false
                enhancer.release()
            }
        }
        runCatching { player.release() }
    }
}

/**
 * Which system audio stream a player follows.
 *
 * A real alarm must use [AudioAttributes.USAGE_ALARM] so it plays on the alarm
 * stream even when the phone is in silent mode. A melody preview is ordinary
 * media playback: it must follow the media stream so the user hears it at the
 * phone's normal media volume, not at the (possibly muted) alarm volume.
 */
enum class AlarmAudioRole(
    val usage: Int,
    val contentType: Int,
    val appliesLoudnessEnhancer: Boolean,
) {
    ALARM(
        usage = AudioAttributes.USAGE_ALARM,
        contentType = AudioAttributes.CONTENT_TYPE_SONIFICATION,
        appliesLoudnessEnhancer = true,
    ),
    PREVIEW(
        usage = AudioAttributes.USAGE_MEDIA,
        contentType = AudioAttributes.CONTENT_TYPE_MUSIC,
        appliesLoudnessEnhancer = false,
    );

    fun toAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(usage)
        .setContentType(contentType)
        .build()
}

/**
 * Pure loudness policy so the safety limits are testable without a device.
 *
 * LoudnessEnhancer gain is measured in millibels. +600 mB is about +6 dB: it
 * makes the ringtone noticeably louder without the heavy clipping that a much
 * larger gain would cause on phone speakers. The value is hard-capped here so
 * a future UI mistake cannot ask for an unsafe boost.
 */
object LoudnessPolicy {
    const val LOUDER_GAIN_MB = 600
    const val MAX_GAIN_MB = 800

    fun gainMb(louder: Boolean): Int = if (louder) LOUDER_GAIN_MB.coerceIn(0, MAX_GAIN_MB) else 0

    /** MediaPlayer volume is a relative 0..1 value; the system stream is untouched. */
    fun playerVolume(userVolume: Float): Float = userVolume.coerceIn(0f, 1f)
}

/** Maps stable bundled keys to Android raw resources. */
object BuiltInSoundResources {
    fun rawResId(key: String): Int? = when (key) {
        "dawn_light" -> R.raw.dawn_light
        "soft_rain" -> R.raw.soft_rain
        "morning_bells" -> R.raw.morning_bells
        "gentle_chimes" -> R.raw.gentle_chimes
        "bright_bell" -> R.raw.bright_bell
        else -> null
    }
}

/**
 * Single place that turns a persisted [AlarmSoundRef] into a prepared
 * MediaPlayer.
 *
 * The two callers are deliberately split:
 *  - [openAlarm] is used by the ringing service (and the self-check). It uses
 *    [AlarmAudioRole.ALARM]: the alarm stream, sonification content type and
 *    the optional LoudnessEnhancer.
 *  - [openPreview] is used only by the settings preview. It uses
 *    [AlarmAudioRole.PREVIEW]: the media stream, music content type and no
 *    enhancer, so pressing Play hears exactly what the phone's media volume
 *    produces.
 *
 * Both share the same fallback resolution and availability checks.
 */
object AlarmAudioFactory {
    private const val TAG = "AlarmAudioFactory"

    /** Used by the ringing service: alarm stream, sonification, enhancer allowed. */
    fun openAlarm(
        context: Context,
        requested: AlarmSoundRef,
        louder: Boolean,
        fallback: AlarmSoundRef = AlarmSoundRef.app(BuiltInAlarmSounds.DEFAULT_KEY),
    ): OpenedAlarmAudio = open(context, requested, louder, fallback, AlarmAudioRole.ALARM)

    /**
     * Used only for the melody preview. Always follows the media stream and
     * never attaches a LoudnessEnhancer, regardless of the alarm setting.
     */
    fun openPreview(
        context: Context,
        requested: AlarmSoundRef,
        fallback: AlarmSoundRef = AlarmSoundRef.app(BuiltInAlarmSounds.DEFAULT_KEY),
    ): OpenedAlarmAudio = open(context, requested, louder = false, fallback = fallback, role = AlarmAudioRole.PREVIEW)

    private fun open(
        context: Context,
        requested: AlarmSoundRef,
        louder: Boolean,
        fallback: AlarmSoundRef,
        role: AlarmAudioRole,
    ): OpenedAlarmAudio {
        val fallbackRef = AlarmSoundRef.app(
            BuiltInAlarmSounds.find(fallback.identifier)?.key ?: BuiltInAlarmSounds.DEFAULT_KEY,
        )
        val direct = runCatching { createPlayer(context, requested, role) }
        if (direct.isSuccess) {
            val player = direct.getOrThrow()
            return OpenedAlarmAudio(
                player = player,
                enhancer = attachLoudness(player, louder, role),
                requested = requested,
                played = requested,
                fallbackUsed = false,
                role = role,
                audioAttributes = role.toAudioAttributes(),
            )
        }
        if (requested.source == AlarmSoundSource.APP && requested.identifier == BuiltInAlarmSounds.DEFAULT_KEY) {
            throw AlarmSoundUnavailableException("Встроенная мелодия недоступна.", direct.exceptionOrNull())
        }
        Log.w(
            TAG,
            "Melody ${requested.storageValue} is unavailable, falling back to ${fallbackRef.storageValue}",
            direct.exceptionOrNull(),
        )
        val player = runCatching { createPlayer(context, fallbackRef, role) }.getOrElse { error ->
            throw AlarmSoundUnavailableException("Не удалось открыть мелодию будильника.", error)
        }
        return OpenedAlarmAudio(
            player = player,
            enhancer = attachLoudness(player, louder, role),
            requested = requested,
            played = fallbackRef,
            fallbackUsed = true,
            role = role,
            audioAttributes = role.toAudioAttributes(),
        )
    }

    /**
     * The player is created from scratch and prepared with the attributes of
     * [role] before any playback. MediaPlayer.create() cannot be used because
     * it prepares with the media stream, which makes the alarm follow the
     * wrong volume.
     */
    fun createPlayer(
        context: Context,
        ref: AlarmSoundRef,
        role: AlarmAudioRole = AlarmAudioRole.ALARM,
    ): MediaPlayer {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(role.toAudioAttributes())
            player.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            when (ref.source) {
                AlarmSoundSource.APP -> {
                    val resId = BuiltInSoundResources.rawResId(ref.identifier)
                        ?: throw AlarmSoundUnavailableException("Неизвестная встроенная мелодия: ${ref.identifier}")
                    val afd = context.resources.openRawResourceFd(resId)
                        ?: throw AlarmSoundUnavailableException("Встроенный файл мелодии не найден.")
                    afd.use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                }
                AlarmSoundSource.SYSTEM, AlarmSoundSource.USER -> {
                    if (ref.identifier.isBlank()) throw AlarmSoundUnavailableException("Пустая ссылка на мелодию.")
                    val uri = Uri.parse(ref.identifier)
                    player.setDataSource(context, uri)
                }
            }
            player.prepare()
            return player
        } catch (e: Exception) {
            runCatching { player.release() }
            throw AlarmSoundUnavailableException(
                "Мелодия недоступна: ${ref.identifier}",
                e,
            )
        }
    }

    /**
     * LoudnessEnhancer is not available on every device/ROM. A failure is
     * logged and simply means the ringtone plays at its normal level; it never
     * blocks the alarm. Returns true when the enhancer could be attached for
     * the requested gain, which the UI uses for honest diagnostics.
     *
     * Preview playback ([AlarmAudioRole.PREVIEW]) never gets an enhancer, so
     * what the user hears matches the phone's normal media output.
     */
    fun attachLoudness(
        player: MediaPlayer,
        louder: Boolean,
        role: AlarmAudioRole = AlarmAudioRole.ALARM,
    ): LoudnessEnhancer? {
        if (!role.appliesLoudnessEnhancer) return null
        val gain = LoudnessPolicy.gainMb(louder)
        if (gain <= 0) return null
        return runCatching {
            LoudnessEnhancer(player.audioSessionId).apply {
                setTargetGain(gain)
                enabled = true
            }
        }.onFailure {
            Log.w(TAG, "LoudnessEnhancer is not available; keeping normal loudness", it)
        }.getOrNull()
    }

    /** True when the platform LoudnessEnhancer can be attached to this player. */
    fun loudnessEnhancerAvailable(player: MediaPlayer): Boolean = attachLoudness(player, true) != null

    /** Cheap pre-flight check used by the UI before offering a melody. */
    fun isAvailable(context: Context, ref: AlarmSoundRef): Boolean = runCatching {
        when (ref.source) {
            AlarmSoundSource.APP -> {
                val id = BuiltInSoundResources.rawResId(ref.identifier)
                id != null && context.resources.openRawResourceFd(id)?.use { true } == true
            }
            AlarmSoundSource.SYSTEM, AlarmSoundSource.USER ->
                context.contentResolver.openAssetFileDescriptor(Uri.parse(ref.identifier), "r")?.use { true } == true
        }
    }.getOrDefault(false)
}
