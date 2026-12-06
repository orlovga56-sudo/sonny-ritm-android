package ru.sonnyritm.app.core.alarm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds
import java.io.File

@RunWith(AndroidJUnit4::class)
class AlarmAudioTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun bundledMelodyOpensThroughTheAlarmOutputFactory() {
        val opened = AlarmAudioFactory.open(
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

        val opened = AlarmAudioFactory.open(context, missing, louder = false)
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
            val opened = AlarmAudioFactory.open(context, ref, louder = false)
            assertFalse(opened.fallbackUsed)
            opened.release()
        } finally {
            file.delete()
        }
        assertFalse("A deleted file must be detected before the next alarm", AlarmAudioFactory.isAvailable(context, ref))
    }

    @Test
    fun loudnessEnhancerFailureNeverBlocksTheAlarm() {
        val opened = AlarmAudioFactory.open(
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
        val opened = AlarmAudioFactory.open(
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
        val opened = AlarmAudioFactory.open(
            context,
            missing,
            louder = false,
            fallback = AlarmSoundRef.app("missing_bundled_melody"),
        )
        assertTrue(opened.fallbackUsed)
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, opened.played.identifier)
        opened.release()
    }
}
