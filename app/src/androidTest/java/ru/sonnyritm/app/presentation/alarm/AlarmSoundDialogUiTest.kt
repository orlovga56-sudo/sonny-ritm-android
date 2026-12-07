package ru.sonnyritm.app.presentation.alarm

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.core.alarm.AlarmPreviewController
import ru.sonnyritm.app.core.alarm.PreviewResult
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

/**
 * UI regression test for the melody dialog: the Play/Stop icon must follow the
 * real preview state and pressing Stop must not restart the melody.
 */
@RunWith(AndroidJUnit4::class)
class AlarmSoundDialogUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakePreviewController : AlarmPreviewController {
        override var playingKey: String? = null
            private set
        override val loudnessApplied: Boolean = false
        var startCalls = 0
            private set
        var stopCalls = 0
            private set

        override fun toggle(
            ref: AlarmSoundRef,
            volume: Float,
            onStopped: () -> Unit,
            startFrom: Float,
            rampMs: Long,
            autoStopMs: Long,
        ): PreviewResult {
            if (playingKey == ref.storageValue) {
                playingKey = null
                stopCalls++
                onStopped()
                return PreviewResult.Stopped
            }
            playingKey = ref.storageValue
            startCalls++
            return PreviewResult.Started
        }

        override fun stop() {
            playingKey = null
            stopCalls++
        }

        override fun release() {
            playingKey = null
        }
    }

    private fun setDialog(fake: FakePreviewController, onDismiss: () -> Unit = {}) {
        compose.setContent {
            AlarmSoundDialog(
                initialSoundKey = BuiltInAlarmSounds.DEFAULT_KEY,
                initialVolume = 0.5f,
                initialLouder = false,
                previewFactory = { fake },
                onDismiss = onDismiss,
                onConfirm = { _, _, _, _ -> },
            )
        }
    }

    @Test
    fun stopButtonStopsThePreviewInsteadOfRestartingIt() {
        val fake = FakePreviewController()
        setDialog(fake)

        compose.onNodeWithContentDescription("Прослушать").performClick()
        compose.onNodeWithContentDescription("Остановить прослушивание").assertExists()
        assertEquals(1, fake.startCalls)
        assertEquals(BuiltInAlarmSounds.DEFAULT_KEY, fake.playingKey?.let { AlarmSoundRef.decode(it).identifier })

        compose.onNodeWithContentDescription("Остановить прослушивание").performClick()

        compose.onNodeWithContentDescription("Прослушать").assertExists()
        assertNull(fake.playingKey)
        assertEquals("Stop must not start playback again", 1, fake.startCalls)
    }

    @Test
    fun theIconFollowsEachPlayAndStopTransition() {
        val fake = FakePreviewController()
        setDialog(fake)

        compose.onNodeWithContentDescription("Прослушать").performClick()
        compose.onNodeWithContentDescription("Остановить прослушивание").assertExists()

        compose.onNodeWithContentDescription("Остановить прослушивание").performClick()
        compose.onNodeWithContentDescription("Прослушать").assertExists()

        compose.onNodeWithContentDescription("Прослушать").performClick()
        compose.onNodeWithContentDescription("Остановить прослушивание").assertExists()
        assertEquals(2, fake.startCalls)
    }

    @Test
    fun theDialogExplainsThatPreviewUsesMediaVolume() {
        setDialog(FakePreviewController())

        compose.onNodeWithText(
            "Предпрослушивание использует обычную громкость мультимедиа телефона. Громкость будильника настраивается отдельно.",
        ).assertExists()
    }

    @Test
    fun dismissingTheDialogStopsThePreview() {
        val fake = FakePreviewController()
        setDialog(fake)

        compose.onNodeWithContentDescription("Прослушать").performClick()
        compose.onNodeWithText("Отмена").performClick()

        assertNull("Closing the dialog must not leave audio playing", fake.playingKey)
    }
}
