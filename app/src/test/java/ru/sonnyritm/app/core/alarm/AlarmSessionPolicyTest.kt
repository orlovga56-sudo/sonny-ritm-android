package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ownership rules behind the self-check: a real alarm always wins, a
 * cancel may only release what the check itself owns, and the service may
 * only stop itself after a check when nothing real is ringing.
 */
class AlarmSessionPolicyTest {

    @Test
    fun `a check may begin only on an idle service with no pending check`() {
        assertTrue(AlarmSessionPolicy.mayBeginTest(AlarmSessionOwner.NONE, testRunning = false))
    }

    @Test
    fun `a check never begins while a real alarm owns the session`() {
        assertFalse(AlarmSessionPolicy.mayBeginTest(AlarmSessionOwner.REAL, testRunning = false))
        assertFalse(AlarmSessionPolicy.mayBeginTest(AlarmSessionOwner.REAL, testRunning = true))
    }

    @Test
    fun `a second check never stacks on a running one`() {
        // Countdown phase: the check is pending but owns no player yet.
        assertFalse(AlarmSessionPolicy.mayBeginTest(AlarmSessionOwner.NONE, testRunning = true))
        // Playback phase: the check owns the player.
        assertFalse(AlarmSessionPolicy.mayBeginTest(AlarmSessionOwner.TEST, testRunning = true))
    }

    @Test
    fun `after a check the service stops only when no real alarm is ringing`() {
        assertTrue(AlarmSessionPolicy.mayStopServiceAfterTest(AlarmSessionOwner.NONE))
        assertTrue(AlarmSessionPolicy.mayStopServiceAfterTest(AlarmSessionOwner.TEST))
        assertFalse(AlarmSessionPolicy.mayStopServiceAfterTest(AlarmSessionOwner.REAL))
    }

    @Test
    fun `a cancel releases only the session the check itself owns`() {
        assertTrue(AlarmSessionPolicy.cancelReleasesSession(AlarmSessionOwner.TEST))
        // Countdown: nothing has been acquired yet, so there is nothing to release.
        assertFalse(AlarmSessionPolicy.cancelReleasesSession(AlarmSessionOwner.NONE))
        // A real alarm's player, focus and notification are never touched.
        assertFalse(AlarmSessionPolicy.cancelReleasesSession(AlarmSessionOwner.REAL))
    }

    @Test
    fun `a real alarm start preempts exactly when a check is running`() {
        assertTrue(AlarmSessionPolicy.realAlarmPreemptsTest(testRunning = true))
        assertFalse(AlarmSessionPolicy.realAlarmPreemptsTest(testRunning = false))
    }

    @Test
    fun `cancelling a check during a real alarm can neither release nor stop it`() {
        // The real alarm owns the session; the check is at most pending.
        val owner = AlarmSessionOwner.REAL
        assertFalse(AlarmSessionPolicy.cancelReleasesSession(owner))
        assertFalse(AlarmSessionPolicy.mayStopServiceAfterTest(owner))
    }

    @Test
    fun `a check that finished on its own during the countdown stops an idle service`() {
        // Countdown cancelled: no player was ever created, owner stays NONE.
        val owner = AlarmSessionOwner.NONE
        assertFalse(AlarmSessionPolicy.cancelReleasesSession(owner))
        assertTrue(AlarmSessionPolicy.mayStopServiceAfterTest(owner))
    }
}
