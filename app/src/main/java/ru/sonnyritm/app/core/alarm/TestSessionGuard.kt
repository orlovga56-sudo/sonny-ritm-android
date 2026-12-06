package ru.sonnyritm.app.core.alarm

/**
 * Guards the «Проверить будильник» self-check against stale callbacks and
 * against ever taking over a real alarm session.
 *
 * Every test countdown captures the current [token]. When the countdown fires
 * it may only start playback if the token is unchanged AND no real alarm owns
 * the session. Any cancel, any real alarm start or any new test bumps the
 * token, so a late callback becomes a no-op.
 */
class TestSessionGuard {
    private var token = 0

    /** Opens a new test session and returns its token. */
    fun begin(): Int = ++token

    /** Invalidates every pending callback (cancel, real alarm, service stop). */
    fun invalidate() {
        token++
    }

    /**
     * True only when [candidate] is still the live test session and no real
     * alarm is ringing. A real alarm ([realAlarmActive]) always wins.
     */
    fun mayStartPlayback(candidate: Int, realAlarmActive: Boolean): Boolean =
        candidate == token && !realAlarmActive

    /** True when a test may be *started* at all: never on top of a real alarm. */
    fun mayBeginTest(realAlarmActive: Boolean): Boolean = !realAlarmActive

    val currentToken: Int get() = token
}
