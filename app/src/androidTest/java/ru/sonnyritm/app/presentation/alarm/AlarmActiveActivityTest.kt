package ru.sonnyritm.app.presentation.alarm

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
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
            putExtra("fallbackSoundKey", "dawn_light")
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun alarmIntent(alarmId: Long, quietWake: Boolean): Intent =
        Intent(context, AlarmActiveActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("alarmId", alarmId)
            .putExtra("label", "Тихое пробуждение")
            .putExtra("hour", 7)
            .putExtra("minute", 0)
            .putExtra("snoozeMinutes", 10)
            .putExtra("scheduleRevision", 1L)
            .putExtra("startFull", !quietWake)
            .putExtra("quietWake", quietWake)

    @Test
    fun quietWakeScreenSwitchesToMainUiOnNewIntent() {
        startWakePhaseAlarm(id = 783L)
        waitFor("wake ringing") {
            AlarmService.currentAlarmId == 783L && AlarmService.lastScreenWakeAcquired
        }

        val monitor = instrumentation.addMonitor(AlarmActiveActivity::class.java.name, null, false)
        var screen: Activity? = null
        try {
            context.startActivity(alarmIntent(alarmId = 783L, quietWake = true))
            screen = monitor.waitForActivityWithTimeout(5_000L)
            assertNotNull("The quiet wake screen must open over the keyguard", screen)

            compose.waitForIdle()
            compose.onNodeWithText("Остановить звук").assertIsDisplayed()
            compose.onNodeWithText("Отложить на 10 мин").assertDoesNotExist()

            // The main alarm for the same occurrence arrives while the quiet
            // screen is still on top, so the activity gets a new intent.
            instrumentation.runOnMainSync {
                instrumentation.callActivityOnNewIntent(
                    screen!!,
                    alarmIntent(alarmId = 783L, quietWake = false),
                )
            }

            compose.waitForIdle()
            assertSame("The same alarm screen must stay in place", screen, monitor.lastActivity)
            assertFalse("Switching to the main UI must not close the screen", screen!!.isFinishing)
            assertTrue(AlarmService.isRunning)
            assertEquals(783L, AlarmService.currentAlarmId)
            assertEquals("Тихое пробуждение", screen.intent.getStringExtra("label"))

            compose.onNodeWithText("Выключить").assertIsDisplayed()
            compose.onNodeWithText("Отложить на 10 мин").assertIsDisplayed()
            compose.onNodeWithText("Остановить звук").assertDoesNotExist()
        } finally {
            instrumentation.runOnMainSync { screen?.finish() }
            instrumentation.removeMonitor(monitor)
        }
    }
}
