package ru.sonnyritm.app.core.alarm

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

/**
 * Regression tests for preview playback: it follows the media stream at the
 * phone's media volume, never the alarm volume setting, and Stop only stops.
 */
@RunWith(AndroidJUnit4::class)
class AlarmPreviewPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun appSound(key: String) = AlarmSoundRef.app(key)

    private fun waitFor(what: String, timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) fail("Timed out waiting for: $what")
            SystemClock.sleep(25)
        }
    }

    @Test
    fun secondToggleOnTheSameMelodyStopsInsteadOfReplaying() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            val started = player.toggle(ref, {}, autoStopMs = 10_000L)
            assertEquals(PreviewResult.Started, started)
            assertEquals(ref.storageValue, player.playingKey)

            val stopped = player.toggle(ref, {}, autoStopMs = 10_000L)
            assertEquals("Stop must only stop, never replay", PreviewResult.Stopped, stopped)
            assertNull("A stopped preview must not claim to be playing", player.playingKey)
            assertEquals("Stop must drop the relative gain", 0f, player.lastRelativeVolume, 0.0001f)
        } finally {
            player.release()
        }
    }

    @Test
    fun aThirdPressStartsTheMelodyAgainAfterStop() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            player.toggle(ref, {}, autoStopMs = 10_000L)
            assertEquals(PreviewResult.Stopped, player.toggle(ref, {}, autoStopMs = 10_000L))

            val again = player.toggle(ref, {}, autoStopMs = 10_000L)
            assertEquals(PreviewResult.Started, again)
            assertEquals(ref.storageValue, player.playingKey)
        } finally {
            player.release()
        }
    }

    @Test
    fun switchingToAnotherMelodyStopsThePreviousOneFirst() {
        val player = AlarmPreviewPlayer(context)
        val first = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        val second = appSound("bright_bell")
        try {
            assertEquals(PreviewResult.Started, player.toggle(first, {}, autoStopMs = 10_000L))
            assertEquals(first.storageValue, player.playingKey)

            assertEquals(PreviewResult.Started, player.toggle(second, {}, autoStopMs = 10_000L))
            assertEquals("Only the newly selected melody may be playing", second.storageValue, player.playingKey)

            player.stop()
            assertNull(player.playingKey)
        } finally {
            player.release()
        }
    }

    @Test
    fun previewResumesAfterAnExplicitStop() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            player.toggle(ref, {}, autoStopMs = 10_000L)
            player.stop()

            // Stop must release audio focus, otherwise this second session could
            // not request it again on devices that serialize focus.
            val restarted = player.toggle(ref, {}, autoStopMs = 10_000L)
            assertTrue("A preview must be startable after its focus was released", restarted is PreviewResult.Started)
        } finally {
            player.release()
        }
    }

    @Test
    fun normalPreviewUsesFullRelativeVolumeRegardlessOfAnyAlarmSetting() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            assertEquals(PreviewResult.Started, player.toggle(ref, {}, autoStopMs = 10_000L))
            // 1.0f is "no extra attenuation": the real loudness is the phone's
            // media-stream volume. No alarm volume value is accepted at all.
            assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, player.lastRelativeVolume, 0.0001f)
            assertEquals(1f, player.lastRelativeVolume, 0.0001f)
        } finally {
            player.release()
        }
    }

    @Test
    fun testModeRampsRelativeVolumeFrom005ToFullAndStops() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            val result = player.toggle(
                ref = ref,
                onStopped = {},
                startFrom = PreviewVolumePolicy.TEST_START_LEVEL,
                rampMs = 800L,
                autoStopMs = 1_200L,
            )
            assertEquals(PreviewResult.Started, result)
            assertEquals(PreviewVolumePolicy.TEST_START_LEVEL, player.lastRelativeVolume, 0.02f)

            waitFor("ramp to reach full relative volume") {
                player.lastRelativeVolume >= 0.999f
            }
            // The final ramp step must land on 1.0 before the auto-stop.
            assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, player.lastRelativeVolume, 0.0001f)

            waitFor("preview to stop after the test ramp") { player.playingKey == null }
            assertEquals(0f, player.lastRelativeVolume, 0.0001f)
        } finally {
            player.release()
        }
    }

    @Test
    fun stopDuringTestRampCancelsFurtherVolumeChanges() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            player.toggle(
                ref = ref,
                onStopped = {},
                startFrom = PreviewVolumePolicy.TEST_START_LEVEL,
                rampMs = 2_000L,
                autoStopMs = 3_000L,
            )
            SystemClock.sleep(300L)
            player.stop()
            assertEquals(0f, player.lastRelativeVolume, 0.0001f)

            SystemClock.sleep(700L)
            assertEquals("A stopped ramp must not touch the player again", 0f, player.lastRelativeVolume, 0.0001f)
        } finally {
            player.release()
        }
    }

    @Test
    fun releaseDuringTestRampCancelsTheRunnableAndClearsState() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            player.toggle(
                ref = ref,
                onStopped = {},
                startFrom = PreviewVolumePolicy.TEST_START_LEVEL,
                rampMs = 4_000L,
                autoStopMs = 5_000L,
            )
            assertEquals(ref.storageValue, player.playingKey)
            SystemClock.sleep(250L)

            // Closing the dialog disposes the player while the ramp is running;
            // the pending step must not fire after release and resurrect a gain.
            player.release()
            assertNull("Release must forget the playing melody", player.playingKey)
            assertEquals(0f, player.lastRelativeVolume, 0.0001f)

            SystemClock.sleep(600L)
            assertNull(player.playingKey)
            assertEquals("No callbacks may survive release()", 0f, player.lastRelativeVolume, 0.0001f)
        } finally {
            player.release()
        }
    }
}
