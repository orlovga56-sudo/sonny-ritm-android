package ru.sonnyritm.app.core.alarm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds
import java.io.File
import java.util.Locale
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class AlarmAudioTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun bundledMelodyOpensThroughTheAlarmOutputFactory() {
        val opened = AlarmAudioFactory.openAlarm(
            context,
            AlarmSoundRef.app(BuiltInAlarmSounds.DEFAULT_KEY),
            louder = true,
        )
        assertNotNull(opened.player)
        assertFalse(opened.fallbackUsed)
        opened.release()
    }

    @Test
    fun aMissingUserFileFallsBackToTheBundledMelodyAndIsReportedUnavailable() {
        val missing = AlarmSoundRef.user("file://${context.cacheDir.path}/does-not-exist-${System.nanoTime()}.wav")
        assertFalse(AlarmAudioFactory.isAvailable(context, missing))

        val opened = AlarmAudioFactory.openAlarm(context, missing, louder = false)
        assertTrue("The alarm must still ring with a safe fallback", opened.fallbackUsed)
        assertTrue(opened.played.source == ru.sonnyritm.app.domain.model.AlarmSoundSource.APP)
        opened.release()
    }

    @Test
    fun aRealLocalFileIsAvailableAndOpens() {
        val file = File(context.cacheDir, "alarm-audio-${System.nanoTime()}.wav")
        context.resources.openRawResource(ru.sonnyritm.app.R.raw.dawn_light).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        val ref = AlarmSoundRef.user("file://${file.absolutePath}")
        try {
            assertTrue(AlarmAudioFactory.isAvailable(context, ref))
            val opened = AlarmAudioFactory.openAlarm(context, ref, louder = false)
            assertFalse(opened.fallbackUsed)
            opened.release()
        } finally {
            file.delete()
        }
        assertFalse("A deleted file must be detected before the next alarm", AlarmAudioFactory.isAvailable(context, ref))
    }

    @Test
    fun loudnessEnhancerFailureNeverBlocksTheAlarm() {
        val opened = AlarmAudioFactory.openAlarm(
            context,
            AlarmSoundRef.app("bright_bell"),
            louder = true,
        )
        // The enhancer may legitimately be absent (unsupported ROM/emulator);
        // the important contract is that the player still exists.
        assertNotNull(opened.player)
        opened.release()
    }

    @Test
    fun aCustomReserveMelodyIsPlayedWhenThePrimaryFileIsMissing() {
        val missing = AlarmSoundRef.user("file://${context.cacheDir.path}/does-not-exist-${System.nanoTime()}.wav")
        val opened = AlarmAudioFactory.openAlarm(
            context,
            missing,
            louder = true,
            fallback = AlarmSoundRef.app("morning_bells"),
        )
        assertTrue("The alarm must ring with the user-selected reserve melody", opened.fallbackUsed)
        assertEquals(AlarmSoundSource.APP, opened.played.source)
        assertEquals("morning_bells", opened.played.identifier)
        opened.release()
    }

    @Test
    fun anUnusableReserveMelodyFallsBackToTheDefaultBundledMelody() {
        val missing = AlarmSoundRef.user("file://${context.cacheDir.path}/does-not-exist-${System.nanoTime()}.wav")
        val opened = AlarmAudioFactory.openAlarm(
            context,
            missing,
            louder = false,
            fallback = AlarmSoundRef.app("missing_bundled_melody"),
        )
        assertTrue(opened.fallbackUsed)
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, opened.played.identifier)
        opened.release()
    }

    @Test
    fun realAlarmUsesTheAlarmStreamAndSonificationContent() {
        val opened = AlarmAudioFactory.openAlarm(
            context,
            AlarmSoundRef.app(BuiltInAlarmSounds.DEFAULT_KEY),
            louder = false,
        )
        try {
            assertEquals(AlarmAudioRole.ALARM, opened.role)
            assertEquals(android.media.AudioAttributes.USAGE_ALARM, opened.audioAttributes.usage)
            assertEquals(
                android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION,
                opened.audioAttributes.contentType,
            )
        } finally {
            opened.release()
        }
    }

    @Test
    fun previewUsesTheMediaStreamAndMusicContentWithoutEnhancer() {
        val opened = AlarmAudioFactory.openPreview(
            context,
            AlarmSoundRef.app(BuiltInAlarmSounds.DEFAULT_KEY),
        )
        try {
            assertEquals(AlarmAudioRole.PREVIEW, opened.role)
            assertEquals(android.media.AudioAttributes.USAGE_MEDIA, opened.audioAttributes.usage)
            assertEquals(
                android.media.AudioAttributes.CONTENT_TYPE_MUSIC,
                opened.audioAttributes.contentType,
            )
            // Even when the alarm setting asks for a louder ringtone, preview
            // must stay at normal media loudness.
            assertNull("Preview must never attach a LoudnessEnhancer", opened.enhancer)
        } finally {
            opened.release()
        }
    }

    @Test
    fun bundledMelodiesStayEvenAcrossTheLoop() {
        // The alarm loops a bundled melody until the user stops it. A melody
        // that itself fades in and out (as the old 12-second assets did) then
        // sounds "quieter, then louder" every loop, which is a real complaint.
        // Each asset must therefore have a flat slow envelope: compare RMS over
        // sliding 2-second windows (long enough to average one note, short
        // enough to expose a 12-second swell).
        for (sound in BuiltInAlarmSounds.all) {
            val resId = BuiltInSoundResources.rawResId(sound.key)
                ?: error("Melody ${sound.key} has no raw resource")
            val bytes = context.resources.openRawResource(resId).use { it.readBytes() }
            val wav = parseMonoPcm16(bytes)
            assertTrue(
                "Melody ${sound.key} is too short for an alarm loop",
                wav.samples.size >= wav.sampleRate * 10,
            )

            val window = wav.sampleRate * 2
            val hop = wav.sampleRate / 4
            var quietest = Double.MAX_VALUE
            var loudest = 0.0
            var start = 0
            while (start + window <= wav.samples.size) {
                var sum = 0.0
                for (i in start until start + window) {
                    val v = wav.samples[i] / 32768.0
                    sum += v * v
                }
                val rms = sqrt(sum / window)
                if (rms < quietest) quietest = rms
                if (rms > loudest) loudest = rms
                start += hop
            }
            val ratio = loudest / quietest.coerceAtLeast(1e-9)
            assertTrue(
                String.format(
                    Locale.US,
                    "Melody %s swells by %.2fx across the loop (max %.2fx allowed); " +
                        "the alarm would sound quieter and then louder on every repeat",
                    sound.key,
                    ratio,
                    1.8,
                ),
                ratio <= 1.8,
            )
        }
    }

    private data class Pcm16(val sampleRate: Int, val samples: ShortArray)

    private fun parseMonoPcm16(bytes: ByteArray): Pcm16 {
        fun ascii(offset: Int): String =
            String(bytes, offset, 4, Charsets.US_ASCII)
        fun leInt(offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        fun leShort(offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

        assertTrue("Not a RIFF file", ascii(0) == "RIFF" && ascii(8) == "WAVE")
        var position = 12
        var sampleRate = 0
        var channels = 0
        var bits = 0
        var dataStart = -1
        var dataLength = 0
        while (position + 8 <= bytes.size) {
            val id = ascii(position)
            val size = leInt(position + 4)
            val body = position + 8
            when (id) {
                "fmt " -> {
                    channels = leShort(body + 2)
                    sampleRate = leInt(body + 4)
                    bits = leShort(body + 14)
                }
                "data" -> {
                    dataStart = body
                    dataLength = size.coerceAtMost(bytes.size - body)
                }
            }
            if (size < 0) break
            position = body + size + (size and 1)
        }
        assertEquals("Bundled melodies must stay mono", 1, channels)
        assertEquals("Bundled melodies must stay 16-bit PCM", 16, bits)
        assertTrue("No audio data", dataStart >= 0 && dataLength >= 2)
        val count = dataLength / 2
        val samples = ShortArray(count) { index ->
            val offset = dataStart + index * 2
            (leShort(offset).toShort())
        }
        return Pcm16(sampleRate, samples)
    }

    @Test
    fun previewKeepsTheMediaRoleWhileFallingBackToABundledMelody() {
        val missing = AlarmSoundRef.user("file://${context.cacheDir.path}/does-not-exist-${System.nanoTime()}.wav")
        val opened = AlarmAudioFactory.openPreview(context, missing)
        try {
            assertTrue(opened.fallbackUsed)
            assertEquals(AlarmAudioRole.PREVIEW, opened.role)
            assertEquals(android.media.AudioAttributes.USAGE_MEDIA, opened.audioAttributes.usage)
            assertNull(opened.enhancer)
        } finally {
            opened.release()
        }
    }
}
