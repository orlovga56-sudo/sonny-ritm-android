package ru.sonnyritm.app.core.alarm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

/**
 * Regression tests for the Preview Stop button: toggling an already playing
 * melody must stop it and release the player/focus. It must never restart the
 * sound or re-request focus on the same press.
 */
@RunWith(AndroidJUnit4::class)
class AlarmPreviewPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun appSound(key: String) = AlarmSoundRef.app(key)

    @Test
    fun secondToggleOnTheSameMelodyStopsInsteadOfReplaying() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            val started = player.toggle(ref, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L)
            assertEquals(PreviewResult.Started, started)
            assertEquals(ref.storageValue, player.playingKey)

            val stopped = player.toggle(ref, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L)
            assertEquals("Stop must only stop, never replay", PreviewResult.Stopped, stopped)
            assertNull("A stopped preview must not claim to be playing", player.playingKey)
        } finally {
            player.release()
        }
    }

    @Test
    fun aThirdPressStartsTheMelodyAgainAfterStop() {
        val player = AlarmPreviewPlayer(context)
        val ref = appSound(BuiltInAlarmSounds.DEFAULT_KEY)
        try {
            player.toggle(ref, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L)
            assertEquals(PreviewResult.Stopped, player.toggle(ref, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L))

            val again = player.toggle(ref, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L)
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
            assertEquals(PreviewResult.Started, player.toggle(first, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L))
            assertEquals(first.storageValue, player.playingKey)

            assertEquals(PreviewResult.Started, player.toggle(second, 0.4f, {}, startFrom = 0.4f, autoStopMs = 10_000L))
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
            player.toggle(ref, 0.3f, {}, startFrom = 0.3f, autoStopMs = 10_000L)
            player.stop()

            // Stop must release audio focus, otherwise this second session could
            // not request it again on devices that serialize focus.
            val restarted = player.toggle(ref, 0.3f, {}, startFrom = 0.3f, autoStopMs = 10_000L)
            assertTrue("A preview must be startable after its focus was released", restarted is PreviewResult.Started)
        } finally {
            player.release()
        }
    }
}
