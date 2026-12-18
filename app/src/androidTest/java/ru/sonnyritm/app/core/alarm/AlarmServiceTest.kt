package ru.sonnyritm.app.core.alarm

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.sonnyritm.app.MainActivity
import ru.sonnyritm.app.presentation.alarm.AlarmActiveActivity

/**
 * Drives the real [AlarmService] on a device: the «Проверить будильник»
 * self-check, its cancellation rules, the priority of a real alarm and the
 * clean-up after the service is destroyed. The countdown and playback lengths
 * are shortened through the test extras; production always uses the defaults.
 */
@RunWith(AndroidJUnit4::class)
class AlarmServiceTest {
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
                fail("Timed out waiting for: $what; state=${AlarmService.testState.value}")
            }
            SystemClock.sleep(50)
        }
    }

    private fun startTest(countdownMs: Long = 1_000L, playbackMs: Long = 2_000L) {
        val intent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_TEST_ALARM
            putExtra(AlarmService.EXTRA_TEST_COUNTDOWN_MS, countdownMs)
            putExtra(AlarmService.EXTRA_TEST_PLAYBACK_MS, playbackMs)
            putExtra("testSoundKey", "dawn_light")
            putExtra("testFallbackSoundKey", "dawn_light")
            putExtra("testVolume", 0.5f)
            putExtra("testLouder", false)
            putExtra("testGradual", true)
        }
        // Production (AlarmScreen) starts the check with a plain startService:
        // the user may cancel during the countdown, and a foreground start that
        // never reaches startForeground() makes the system kill the process.
        context.startService(intent)
    }

    private fun cancelTest() {
        context.startService(Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_CANCEL_TEST))
    }

    private fun startRealAlarm(id: Long) {
        val intent = Intent(context, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtra("alarmId", id)
            putExtra("label", "Тестовый будильник")
            putExtra("soundKey", "dawn_light")
            putExtra("volume", 0.5f)
            putExtra("louder", false)
            putExtra("gradual", true)
            putExtra("hour", 7)
            putExtra("minute", 0)
            putExtra("wakeMinutes", 0)
            putExtra("snoozeMinutes", 10)
            putExtra("scheduleRevision", 1L)
            putExtra("startFull", true)
            putExtra("fallbackSoundKey", "dawn_light")
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun sendStopAction(alarmId: Long) {
        context.sendBroadcast(
            Intent(context, AlarmActionReceiver::class.java)
                .setAction(AlarmActionReceiver.ACTION_STOP)
                .putExtra("alarmId", alarmId),
        )
    }

    private fun startWakePhaseAlarm(id: Long, rampMs: Long = 60_000L) {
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
            putExtra("rampMs", rampMs)
            putExtra("fallbackSoundKey", "dawn_light")
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun launchAlarmScreen(alarmId: Long): Instrumentation.ActivityMonitor {
        val monitor = instrumentation.addMonitor(AlarmActiveActivity::class.java.name, null, false)
        context.startActivity(
            Intent(context, AlarmActiveActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("alarmId", alarmId)
                .putExtra("label", "Тестовый будильник")
                .putExtra("hour", 7)
                .putExtra("minute", 0)
                .putExtra("snoozeMinutes", 10)
                .putExtra("scheduleRevision", 1L)
                .putExtra("startFull", true),
        )
        return monitor
    }

    @Test
    fun selfCheckCountsDownPlaysAndStopsOnItsOwn() {
        startTest(countdownMs = 1_000L, playbackMs = 2_000L)

        waitFor("countdown phase") { AlarmService.testState.value.phase == AlarmTestPhase.COUNTDOWN }
        assertTrue(AlarmService.testState.value.countdownRemainingMs in 1L..1_000L)

        waitFor("playing phase") { AlarmService.testState.value.phase == AlarmTestPhase.PLAYING }
        assertTrue(AlarmService.isRunning)
        assertEquals("A self-check never claims a real alarm id", -1L, AlarmService.currentAlarmId)

        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        val result = AlarmService.testState.value.result
        assertNotNull(result)
        assertTrue("Playback must really have started: $result", result!!.started)
        assertNull(result.error)
        assertFalse(result.fallbackUsed)
        assertEquals("dawn_light", result.playedSoundKey)
        assertTrue(result.endedAtMs >= result.startedAtMs)

        waitFor("service stopped after the check") { !AlarmService.isRunning }
    }

    @Test
    fun cancelDuringCountdownNeverStartsPlayback() {
        startTest(countdownMs = 5_000L, playbackMs = 2_000L)
        waitFor("countdown phase") { AlarmService.testState.value.phase == AlarmTestPhase.COUNTDOWN }

        cancelTest()

        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        val result = AlarmService.testState.value.result
        assertNotNull(result)
        assertFalse(result!!.started)
        assertEquals(AlarmTestEvaluator.ERROR_CANCELLED, result.error)
        assertFalse("Nothing may have played", AlarmService.lastPlaybackStarted)
        waitFor("service stopped after cancel") { !AlarmService.isRunning }
    }

    @Test
    fun cancelDuringPlaybackStopsImmediately() {
        startTest(countdownMs = 1_000L, playbackMs = 20_000L)
        waitFor("playing phase") { AlarmService.testState.value.phase == AlarmTestPhase.PLAYING }

        cancelTest()

        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        assertEquals(AlarmTestEvaluator.ERROR_CANCELLED, AlarmService.testState.value.result?.error)
        waitFor("service stopped after cancel") { !AlarmService.isRunning }
    }

    @Test
    fun realAlarmPreemptsTheCheckAndCancelNeverStopsIt() {
        startTest(countdownMs = 5_000L, playbackMs = 2_000L)
        waitFor("countdown phase") { AlarmService.testState.value.phase == AlarmTestPhase.COUNTDOWN }

        startRealAlarm(id = 777L)
        waitFor("real alarm ringing") { AlarmService.currentAlarmId == 777L }

        waitFor("check ended by the real alarm") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        assertEquals(AlarmTestEvaluator.ERROR_REAL_ALARM_FIRED, AlarmService.testState.value.result?.error)

        // The countdown of the check must never start playback on top of the alarm.
        SystemClock.sleep(5_500L)
        assertEquals(777L, AlarmService.currentAlarmId)
        assertTrue(AlarmService.isRunning)

        cancelTest()
        SystemClock.sleep(500L)
        assertTrue("Cancelling a check must not stop a real alarm", AlarmService.isRunning)
        assertEquals(777L, AlarmService.currentAlarmId)

        context.startService(Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_STOP))
        waitFor("service stopped after STOP") { !AlarmService.isRunning }
        assertEquals(-1L, AlarmService.currentAlarmId)
    }

    @Test
    fun checkIsRefusedWhileARealAlarmIsRinging() {
        startRealAlarm(id = 778L)
        waitFor("real alarm ringing") { AlarmService.currentAlarmId == 778L }

        startTest(countdownMs = 1_000L, playbackMs = 1_000L)

        waitFor("check refused") { AlarmService.testState.value.result != null }
        assertEquals(AlarmTestEvaluator.ERROR_REAL_ALARM_RUNNING, AlarmService.testState.value.result?.error)
        assertEquals(AlarmTestPhase.IDLE, AlarmService.testState.value.phase)
        assertEquals(778L, AlarmService.currentAlarmId)
        assertTrue(AlarmService.isRunning)
    }

    @Test
    fun serviceDestroyDuringTheCheckReportsServiceStopped() {
        startTest(countdownMs = 5_000L, playbackMs = 2_000L)
        waitFor("countdown phase") { AlarmService.testState.value.phase == AlarmTestPhase.COUNTDOWN }

        context.stopService(Intent(context, AlarmService::class.java))

        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        assertEquals(AlarmTestEvaluator.ERROR_SERVICE_STOPPED, AlarmService.testState.value.result?.error)
        waitFor("service stopped") { !AlarmService.isRunning }
    }

    @Test
    fun aSecondCheckRequestWhileCountingDownIsIgnored() {
        startTest(countdownMs = 5_000L, playbackMs = 2_000L)
        waitFor("countdown phase") { AlarmService.testState.value.phase == AlarmTestPhase.COUNTDOWN }

        // A second request with a 1 s countdown must not restart the countdown.
        startTest(countdownMs = 1_000L, playbackMs = 1_000L)
        SystemClock.sleep(2_000L)

        assertEquals(AlarmTestPhase.COUNTDOWN, AlarmService.testState.value.phase)
        assertTrue(AlarmService.testState.value.countdownRemainingMs > 1_000L)
        assertNull(AlarmService.testState.value.result)

        cancelTest()
        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        assertEquals(AlarmTestEvaluator.ERROR_CANCELLED, AlarmService.testState.value.result?.error)
    }

    @Test
    fun cancelWithoutARunningCheckIsHarmless() {
        cancelTest()
        SystemClock.sleep(500L)

        assertEquals(AlarmTestState(), AlarmService.testState.value)
        assertFalse(AlarmService.isRunning)
    }

    @Test
    fun aStopActionForAnotherAlarmDoesNotStopTheRingingOne() {
        startRealAlarm(id = 779L)
        waitFor("real alarm ringing") { AlarmService.currentAlarmId == 779L }

        // A notification created for an older alarm must not silence this one.
        sendStopAction(alarmId = 555L)
        SystemClock.sleep(1_000L)
        assertTrue(AlarmService.isRunning)
        assertEquals(779L, AlarmService.currentAlarmId)

        sendStopAction(alarmId = 779L)
        waitFor("service stopped by its own stop action") { !AlarmService.isRunning }
        assertEquals(-1L, AlarmService.currentAlarmId)
    }

    @Test
    fun alarmScreenWithoutARingingSessionOpensTheAppInsteadOfRinging() {
        val mainMonitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        val screenMonitor = launchAlarmScreen(alarmId = 12_345L)
        try {
            val screen = screenMonitor.waitForActivityWithTimeout(5_000L)
            assertNotNull("The alarm screen must be created", screen)
            waitFor("alarm screen finished") { screen!!.isFinishing || screen.isDestroyed }

            val main = mainMonitor.waitForActivityWithTimeout(5_000L)
            assertNotNull("The app must be opened instead of starting the alarm", main)
            assertFalse("Opening the screen must never start playback", AlarmService.isRunning)
            assertEquals(-1L, AlarmService.currentAlarmId)
        } finally {
            mainMonitor.lastActivity?.let { activity -> instrumentation.runOnMainSync { activity.finish() } }
            instrumentation.removeMonitor(screenMonitor)
            instrumentation.removeMonitor(mainMonitor)
        }
    }

    @Test
    fun quietWakePhaseTurnsTheScreenOnAndReleasesItOnStop() {
        startWakePhaseAlarm(id = 781L)

        waitFor("wake phase screen on") {
            AlarmService.currentAlarmId == 781L && AlarmService.lastScreenWakeAcquired
        }
        assertTrue(AlarmService.isRunning)
        assertTrue(AlarmService.lastPlaybackStarted)

        // A stale notification for another alarm must not stop the wake ramp.
        sendStopAction(alarmId = 555L)
        SystemClock.sleep(500L)
        assertEquals(781L, AlarmService.currentAlarmId)
        assertTrue("Smart Wake must keep the screen on after a foreign stop", AlarmService.lastScreenWakeAcquired)

        // The alarm screen sends ACTION_STOP with its own alarm id.
        context.startService(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_STOP)
                .putExtra("alarmId", 781L),
        )
        waitFor("wake stopped") { !AlarmService.isRunning }
        assertFalse("Screen wake lock must be released on stop", AlarmService.lastScreenWakeAcquired)
    }

    @Test
    fun selfCheckNeverTurnsTheScreenOn() {
        startTest(countdownMs = 1_000L, playbackMs = 2_000L)
        waitFor("playing phase") { AlarmService.testState.value.phase == AlarmTestPhase.PLAYING }
        assertFalse("Self-check must stay in the background", AlarmService.lastScreenWakeAcquired)
        // The notification built for the self-check is asserted not to be
        // full-screen in NotificationHelperTest.
        cancelTest()
        waitFor("idle phase") { AlarmService.testState.value.phase == AlarmTestPhase.IDLE }
        waitFor("service stopped after cancel") { !AlarmService.isRunning }
        assertFalse("Self-check must never leave the screen wake lock", AlarmService.lastScreenWakeAcquired)
    }

    @Test
    fun quietWakeAlarmScreenStaysOverTheKeyguard() {
        startWakePhaseAlarm(id = 782L)
        waitFor("wake ringing") {
            AlarmService.currentAlarmId == 782L && AlarmService.lastScreenWakeAcquired
        }

        val monitor = instrumentation.addMonitor(AlarmActiveActivity::class.java.name, null, false)
        try {
            context.startActivity(
                Intent(context, AlarmActiveActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("alarmId", 782L)
                    .putExtra("label", "Тихое пробуждение")
                    .putExtra("hour", 7)
                    .putExtra("minute", 0)
                    .putExtra("snoozeMinutes", 10)
                    .putExtra("scheduleRevision", 1L)
                    .putExtra("startFull", false)
                    .putExtra("quietWake", true),
            )
            val screen: Activity? = monitor.waitForActivityWithTimeout(5_000L)
            assertNotNull(screen)
            val flags = screen!!.window.attributes.flags
            assertTrue(flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
            assertTrue(flags and WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON != 0)
            assertTrue(flags and WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED != 0)
            instrumentation.runOnMainSync { screen.finish() }
        } finally {
            instrumentation.removeMonitor(monitor)
            context.startService(Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_STOP))
            waitFor("wake stopped") { !AlarmService.isRunning }
        }
    }

    @Test
    fun alarmScreenStaysWhileItsOwnAlarmIsRinging() {
        startRealAlarm(id = 780L)
        waitFor("real alarm ringing") { AlarmService.currentAlarmId == 780L }

        val screenMonitor = launchAlarmScreen(alarmId = 780L)
        try {
            val screen: Activity? = screenMonitor.waitForActivityWithTimeout(5_000L)
            assertNotNull(screen)
            SystemClock.sleep(1_000L)
            assertFalse("The screen must stay while its alarm rings", screen!!.isFinishing)
            assertTrue(AlarmService.isRunning)
            val flags = screen.window.attributes.flags
            assertTrue(
                "The alarm screen must keep the display on",
                flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0,
            )
            assertTrue(
                "The alarm screen must turn the display on",
                flags and WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON != 0,
            )
            assertTrue(
                "The alarm screen must stay visible over the keyguard",
                flags and WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED != 0,
            )
            instrumentation.runOnMainSync { screen.finish() }
        } finally {
            instrumentation.removeMonitor(screenMonitor)
        }
    }
}
