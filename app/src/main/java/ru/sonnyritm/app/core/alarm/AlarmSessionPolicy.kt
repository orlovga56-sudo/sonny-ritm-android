package ru.sonnyritm.app.core.alarm

/** Which kind of playback session the alarm service currently owns. */
enum class AlarmSessionOwner {
    /** Nothing is playing. */
    NONE,
    /** The user-initiated «Проверить будильник» check owns the player. */
    TEST,
    /** A real alarm (main fire, snooze or Smart Wake ramp) owns the player. */
    REAL,
}

/**
 * Pure rules that decide what a self-check may do to the service session.
 * They contain no Android types so every rule is unit-tested on the JVM; the
 * service applies them verbatim.
 *
 * The single invariant behind all of them: a real alarm always wins. A check
 * may never start on top of one, and ending or cancelling a check may never
 * release a real alarm's player, audio focus or foreground notification.
 */
object AlarmSessionPolicy {
    /** A check may begin only when nothing else is playing and no check is pending. */
    fun mayBeginTest(owner: AlarmSessionOwner, testRunning: Boolean): Boolean =
        owner != AlarmSessionOwner.REAL && !testRunning

    /**
     * After a check ends the service may stop itself only when no real alarm
     * owns the session. Otherwise stopping would silence the ringing alarm.
     */
    fun mayStopServiceAfterTest(owner: AlarmSessionOwner): Boolean =
        owner != AlarmSessionOwner.REAL

    /**
     * A cancel request releases resources only when the check itself owns the
     * session. During the countdown nothing is owned yet, so there is nothing
     * to release; during a real alarm the request is ignored entirely.
     */
    fun cancelReleasesSession(owner: AlarmSessionOwner): Boolean =
        owner == AlarmSessionOwner.TEST

    /** A real alarm start must first end a pending or playing check. */
    fun realAlarmPreemptsTest(testRunning: Boolean): Boolean = testRunning
}
