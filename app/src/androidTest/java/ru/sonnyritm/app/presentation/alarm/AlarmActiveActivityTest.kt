package ru.sonnyritm.app.presentation.alarm

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.core.alarm.AlarmService
import ru.sonnyritm.app.core.alarm.AlarmTestStateHolder

@RunWith(AndroidJUnit4::class)
class AlarmActiveActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before
    fun setUp() {
        stopService()
        AlarmTestStateHolder.resetForTest()
    }

    @After
    fun tearDown() {
        stopService()
        AlarmTestStateHolder.resetForTest()
    }

    private fun stopService() {
        context.stopService(Intent(context, AlarmService::class.java))
        waitFor("service stopped") { !AlarmService.isRunning }
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000L, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > deadline) {
                fail("Timed out waiting for: $what")
            }
            SystemClock.sleep(50)
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000L) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun wakeTriggerAt(id: Long): Long = 1_800_000_000_000L + id * 120_000L

    private fun startWakePhaseAlarm(id: Long) {
        val intent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", id)
            putExtra("label", "Тихое пробуждение")
            putExtra("soundKey", "dawn_light")
            putExtra("volume", 0.5f)
            putExtra("louder", false)
            putExtra("gradual", true)
            putExtra("hour", 7)
            putExtra("minute", 0)
            putExtra("wakeMinutes", 10)
            putExtra("snoozeMinutes", 10)
            putExtra("scheduleRevision", 1L)
            putExtra("startFull", false)
            putExtra("rampMs", 60_000L)
            putExtra("triggerAt", wakeTriggerAt(id))
            putExtra("fallbackSoundKey", "dawn_light")
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun startMainAlarm(id: Long, label: String, hour: Int, minute: Int) {
        val intent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", id)
            putExtra("label", label)
            putExtra("soundKey", "dawn_light")
            putExtra("volume", 0.9f)
            putExtra("louder", false)
            putExtra("gradual", true)
            putExtra("hour", hour)
            putExtra("minute", minute)
            putExtra("wakeMinutes", 0)
            putExtra("snoozeMinutes", 10)
            putExtra("scheduleRevision", 1L)
            putExtra("startFull", true)
            putExtra("triggerAt", wakeTriggerAt(id) + 30_000L)
            putExtra("fallbackSoundKey", "dawn_light")
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun alarmIntent(
        alarmId: Long,
        quietWake: Boolean,
        label: String = "Тихое пробуждение",
        hour: Int = 7,
        minute: Int = 0,
    ): Intent =
        Intent(context, AlarmActiveActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("alarmId", alarmId)
            .putExtra("label", label)
            .putExtra("hour", hour)
            .putExtra("minute", minute)
            .putExtra("snoozeMinutes", 10)
            .putExtra("scheduleRevision", 1L)
            .putExtra("startFull", !quietWake)
            .putExtra("quietWake", quietWake)

    private fun assertSameScreenStaysResumed(screen: Activity, what: String) {
        assertFalse("$what: screen must not be finishing", screen.isFinishing)
        assertFalse("$what: screen must not be destroyed", screen.isDestroyed)
        var stage: Stage? = null
        var resumedAlarmScreens = -1
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            stage = monitor.getLifecycleStageOf(screen)
            resumedAlarmScreens = monitor.getActivitiesInStage(Stage.RESUMED)
                .count { it is AlarmActiveActivity }
        }
        assertEquals("$what: the original alarm screen must stay resumed", Stage.RESUMED, stage)
        assertEquals("$what: no second alarm screen must be opened", 1, resumedAlarmScreens)
    }

    private fun openQuietWakeScreen(alarmId: Long): Pair<Instrumentation.ActivityMonitor, Activity> {
        startWakePhaseAlarm(id = alarmId)
        waitFor("wake ringing") {
            AlarmService.currentAlarmId == alarmId && AlarmService.lastScreenWakeAcquired
        }

        val monitor = instrumentation.addMonitor(AlarmActiveActivity::class.java.name, null, false)
        context.startActivity(alarmIntent(alarmId = alarmId, quietWake = true))
        val screen = monitor.waitForActivityWithTimeout(5_000L)
        assertNotNull("The quiet wake screen must open over the keyguard", screen)
        compose.waitForIdle()
        compose.onNodeWithText("Остановить звук").assertIsDisplayed()
        compose.onNodeWithText("Отложить на 10 мин").assertDoesNotExist()
        return monitor to screen!!
    }

    @Test
    fun quietWakeScreenSwitchesToMainUiWithoutNewActivity() {
        val (monitor, screen) = openQuietWakeScreen(alarmId = 783L)
        try {
            startMainAlarm(id = 783L, label = "Подъём", hour = 7, minute = 0)

            // The main alarm preempts the quiet ramp; the already-open screen
            // must follow the service session without waiting for another
            // full-screen intent delivery.
            waitForText("Выключить")
            compose.waitForIdle()
            assertSameScreenStaysResumed(screen, "Quiet wake to main transition")
            assertTrue(AlarmService.isRunning)
            assertEquals(783L, AlarmService.currentAlarmId)
            compose.onNodeWithText("Выключить").assertIsDisplayed()
            compose.onNodeWithText("Отложить на 10 мин").assertIsDisplayed()
            compose.onNodeWithText("Остановить звук").assertDoesNotExist()
        } finally {
            instrumentation.runOnMainSync { screen.finish() }
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun secondAlarmPreemptingQuietWakeUpdatesWholeScreenAndStopTargetsNewAlarm() {
        val (monitor, screen) = openQuietWakeScreen(alarmId = 784L)
        try {
            startMainAlarm(id = 785L, label = "Поздний будильник", hour = 8, minute = 30)
            waitFor("second alarm ringing") { AlarmService.currentAlarmId == 785L }

            // Even if the full-screen intent is delivered to the existing
            // singleTop activity, every displayed field and every action must
            // switch to the new ringing alarm.
            instrumentation.runOnMainSync {
                instrumentation.callActivityOnNewIntent(
                    screen,
                    alarmIntent(
                        alarmId = 785L,
                        quietWake = false,
                        label = "Поздний будильник",
                        hour = 8,
                        minute = 30,
                    ),
                )
            }

            waitForText("Поздний будильник")
            compose.waitForIdle()
            assertSameScreenStaysResumed(screen, "Second alarm preempting quiet wake")
            compose.onNodeWithText("Поздний будильник").assertIsDisplayed()
            compose.onNodeWithText("08:30").assertIsDisplayed()
            compose.onNodeWithText("Выключить").assertIsDisplayed()
            compose.onNodeWithText("Отложить на 10 мин").assertIsDisplayed()
            compose.onNodeWithText("Остановить звук").assertDoesNotExist()

            // Stop must target alarm 785, not the old quiet-wake alarm 784.
            compose.onNodeWithText("Выключить").performClick()
            waitFor("second alarm stopped by its own screen") { !AlarmService.isRunning }
            assertEquals(-1L, AlarmService.currentAlarmId)
            assertFalse("Screen wake lock must be released on stop", AlarmService.lastScreenWakeAcquired)
        } finally {
            instrumentation.runOnMainSync {
                if (!screen.isFinishing) screen.finish()
            }
            instrumentation.removeMonitor(monitor)
        }
    }
}
