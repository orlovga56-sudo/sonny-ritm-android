package ru.sonnyritm.app.presentation.alarm

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.core.alarm.AlarmPreviewController
import ru.sonnyritm.app.core.alarm.PreviewResult
import ru.sonnyritm.app.core.alarm.PreviewVolumePolicy
import ru.sonnyritm.app.domain.model.AlarmSoundRef
import ru.sonnyritm.app.domain.model.AlarmSoundSource
import ru.sonnyritm.app.domain.model.BuiltInAlarmSounds

/**
 * UI regression tests for the melody dialog: preview loudness is independent
 * of the alarm volume slider, Play/Stop reflects the real state, and every
 * melody list uses the same full relative media volume.
 */
@RunWith(AndroidJUnit4::class)
class AlarmSoundDialogUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakePreviewController : AlarmPreviewController {
        override var playingKey: String? = null
            private set
        var startCalls = 0
            private set
        var stopCalls = 0
            private set
        var lastRef: AlarmSoundRef? = null
            private set
        var lastStartFrom: Float = -1f
            private set
        var lastRampMs: Long = -1L
            private set
        var lastAutoStopMs: Long = -1L
            private set

        override fun toggle(
            ref: AlarmSoundRef,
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
            lastRef = ref
            lastStartFrom = startFrom
            lastRampMs = rampMs
            lastAutoStopMs = autoStopMs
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

    private fun setDialog(
        fake: FakePreviewController,
        initialVolume: Float = 0.5f,
        initialSoundKey: String = BuiltInAlarmSounds.DEFAULT_KEY,
        onDismiss: () -> Unit = {},
    ) {
        compose.setContent {
            AlarmSoundDialog(
                initialSoundKey = initialSoundKey,
                initialVolume = initialVolume,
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
    fun normalPreviewStartsAtFullRelativeVolumeAndIgnoresTheAlarmSlider() {
        val fake = FakePreviewController()
        // Deliberately quiet alarm setting: preview must not be attenuated by it.
        setDialog(fake, initialVolume = 0.1f)

        compose.onNodeWithContentDescription("Прослушать").performClick()
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        assertEquals(0L, fake.lastRampMs)

        // Moving the alarm volume slider must neither restart nor requalify the
        // preview: it only changes the setting used by the real alarm.
        compose.onNodeWithContentDescription("Громкость будильника")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.9f) }

        assertEquals("Slider change must not restart preview", 1, fake.startCalls)
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        compose.onNodeWithContentDescription("Остановить прослушивание").assertExists()
    }

    @Test
    fun theLouderSwitchDoesNotAffectThePreview() {
        val fake = FakePreviewController()
        setDialog(fake)

        compose.onNodeWithContentDescription("Прослушать").performClick()
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)

        // «Громче» is an alarm-only LoudnessEnhancer switch. Toggling it while a
        // preview plays must neither restart the preview nor change its gain.
        compose.onNodeWithContentDescription("Громче").performScrollTo().performClick()

        assertEquals("The louder switch must not restart preview", 1, fake.startCalls)
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        compose.onNodeWithContentDescription("Остановить прослушивание").assertExists()
    }

    @Test
    fun testModeRampsFromFivePercentToFullOverTwelveSeconds() {
        val fake = FakePreviewController()
        setDialog(fake)

        compose.onNodeWithContentDescription("Тестовый режим").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Прослушать").performScrollTo().performClick()

        assertEquals(PreviewVolumePolicy.TEST_START_LEVEL, fake.lastStartFrom, 0.0001f)
        assertEquals(PreviewVolumePolicy.TEST_RAMP_MS, fake.lastRampMs)
        assertTrue("Auto-stop must happen after the ramp completes", fake.lastAutoStopMs > PreviewVolumePolicy.TEST_RAMP_MS)
    }

    @Test
    fun everyMelodyListUsesTheSameFullRelativeVolume() {
        val fake = FakePreviewController()
        setDialog(fake)

        // 1. Header preview.
        compose.onNodeWithContentDescription("Прослушать").performClick()
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        compose.onNodeWithContentDescription("Остановить прослушивание").performClick()

        // 2. App melody row.
        val appRows = compose.onAllNodesWithContentDescription("Прослушать Рассвет")
        assertTrue(appRows.fetchSemanticsNodes().isNotEmpty())
        appRows[0].performScrollTo().performClick()
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        assertEquals(AlarmSoundSource.APP, fake.lastRef?.source)
        compose.onNodeWithContentDescription("Остановить прослушивание").performClick()

        // 3. Reserve (fallback) melody row: the last «Рассвет» row on the page.
        val reserveRows = compose.onAllNodesWithContentDescription("Прослушать Рассвет")
        val reserveIndex = reserveRows.fetchSemanticsNodes().size - 1
        reserveRows[reserveIndex].performScrollTo().performClick()
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
        compose.onNodeWithContentDescription("Остановить прослушивание").performClick()
    }

    @Test
    fun systemMelodyUsesFullRelativePreviewVolume() {
        // Some emulator images expose an empty system ringtone catalog, so the
        // system row may not exist; the same previewSound(ref) path is still
        // verified with a real SYSTEM reference.
        val systemRef = AlarmSoundRef.system("content://settings/system/alarm_alert")
        val fake = FakePreviewController()
        setDialog(fake, initialSoundKey = systemRef.storageValue)

        compose.onNodeWithContentDescription("Прослушать").performClick()

        assertEquals(AlarmSoundSource.SYSTEM, fake.lastRef?.source)
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
    }

    @Test
    fun userMelodyUsesFullRelativePreviewVolume() {
        val userRef = AlarmSoundRef.user("content://media/external/audio/media/42")
        val fake = FakePreviewController()
        setDialog(fake, initialSoundKey = userRef.storageValue)

        compose.onNodeWithContentDescription("Прослушать").performClick()

        assertEquals(AlarmSoundSource.USER, fake.lastRef?.source)
        assertEquals(PreviewVolumePolicy.NORMAL_LEVEL, fake.lastStartFrom, 0.0001f)
    }

    @Test
    fun theDialogExplainsThatPreviewUsesMediaVolume() {
        setDialog(FakePreviewController())

        compose.onNodeWithText(
            "Предпрослушивание использует обычную громкость мультимедиа телефона. Настройки громкости будильника применяются только при его срабатывании.",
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
