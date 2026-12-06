package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the self-check safety rules: a stale countdown can never start
 * playback, a real alarm always wins, and cancelling a test never touches a
 * real alarm session.
 */
class TestSessionGuardTest {

    @Test
    fun `a fresh countdown may start playback`() {
        val guard = TestSessionGuard()
        val token = guard.begin()
        assertTrue(guard.mayStartPlayback(token, realAlarmActive = false))
    }

    @Test
    fun `a stale countdown after cancel is rejected`() {
        val guard = TestSessionGuard()
        val token = guard.begin()
        guard.invalidate() // user pressed «Отменить проверку»
        assertFalse(guard.mayStartPlayback(token, realAlarmActive = false))
    }

    @Test
    fun `a stale countdown after a new test began is rejected`() {
        val guard = TestSessionGuard()
        val first = guard.begin()
        val second = guard.begin()
        assertNotEquals(first, second)
        assertFalse(guard.mayStartPlayback(first, realAlarmActive = false))
        assertTrue(guard.mayStartPlayback(second, realAlarmActive = false))
    }

    @Test
    fun `a real alarm always wins over a pending test countdown`() {
        val guard = TestSessionGuard()
        val token = guard.begin()
        // The real alarm fires during the 10 s countdown.
        assertFalse(guard.mayStartPlayback(token, realAlarmActive = true))
    }

    @Test
    fun `a test may not begin while a real alarm is ringing`() {
        val guard = TestSessionGuard()
        assertFalse(guard.mayBeginTest(realAlarmActive = true))
        assertTrue(guard.mayBeginTest(realAlarmActive = false))
    }

    @Test
    fun `invalidating for a real alarm does not require the test to be running`() {
        // Cancelling a test must be safe even when no test exists: it only
        // bumps the token and never signals anything about a real session.
        val guard = TestSessionGuard()
        val before = guard.currentToken
        guard.invalidate()
        assertEquals(before + 1, guard.currentToken)
    }

    @Test
    fun `repeated invalidations keep rejecting every earlier token`() {
        val guard = TestSessionGuard()
        val tokens = (1..5).map { guard.begin() }
        guard.invalidate()
        tokens.forEach { assertFalse(guard.mayStartPlayback(it, realAlarmActive = false)) }
    }

    @Test
    fun `after invalidation a new session is independent`() {
        val guard = TestSessionGuard()
        val stale = guard.begin()
        guard.invalidate()
        val fresh = guard.begin()
        assertFalse(guard.mayStartPlayback(stale, realAlarmActive = false))
        assertTrue(guard.mayStartPlayback(fresh, realAlarmActive = false))
    }
}
