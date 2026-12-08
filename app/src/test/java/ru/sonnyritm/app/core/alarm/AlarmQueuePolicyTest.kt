package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmQueuePolicyTest {

    private fun decision(
        incomingFull: Boolean,
        incomingEventKey: String? = null,
        currentEventKey: String? = null,
        currentFull: Boolean = false,
        realSessionActive: Boolean = false,
        alreadyQueued: Boolean = false,
        currentIsTest: Boolean = false,
    ) = AlarmQueuePolicy.decide(
        incomingFull = incomingFull,
        incomingEventKey = incomingEventKey,
        currentEventKey = currentEventKey,
        currentFull = currentFull,
        realSessionActive = realSessionActive,
        alreadyQueued = alreadyQueued,
        currentIsTest = currentIsTest,
    )

    @Test
    fun noRealSessionMeansTheIncomingAlarmMayStartNow() {
        assertEquals(IncomingAlarmDecision.START_NOW, decision(incomingFull = true, realSessionActive = false))
        assertEquals(IncomingAlarmDecision.START_NOW, decision(incomingFull = false, realSessionActive = false))
    }

    @Test
    fun quietWakeRampsDoNotQueueWhileIdle() {
        assertEquals(IncomingAlarmDecision.START_NOW, decision(incomingFull = false, realSessionActive = false))
    }

    @Test
    fun mainAlarmPreemptsQuietWakeRamp() {
        assertEquals(
            IncomingAlarmDecision.PREEMPT_CURRENT,
            decision(
                incomingFull = true,
                incomingEventKey = "main:5:1700000000000:2",
                currentEventKey = "wake:5:1699997000000:2",
                currentFull = false,
                realSessionActive = true,
            ),
        )
    }

    @Test
    fun simultaneousMainAlarmsAreQueuedInsteadOfOverlapped() {
        assertEquals(
            IncomingAlarmDecision.ENQUEUE,
            decision(
                incomingFull = true,
                incomingEventKey = "main:6:1700000000000:2",
                currentEventKey = "main:5:1700000000000:2",
                currentFull = true,
                realSessionActive = true,
            ),
        )
    }

    @Test
    fun sameEventRedeliveryIsAcknowledgedNotRestarted() {
        assertEquals(
            IncomingAlarmDecision.IGNORE_DUPLICATE,
            decision(
                incomingFull = true,
                incomingEventKey = "main:5:1700000000000:2",
                currentEventKey = "main:5:1700000000000:2",
                currentFull = true,
                realSessionActive = true,
            ),
        )
        assertEquals(
            IncomingAlarmDecision.IGNORE_DUPLICATE,
            decision(
                incomingFull = true,
                incomingEventKey = "main:5:1700000000000:2",
                currentFull = false,
                realSessionActive = true,
                alreadyQueued = true,
            ),
        )
    }

    @Test
    fun quietWakeMustNotInterruptARingingMainAlarm() {
        assertEquals(
            IncomingAlarmDecision.IGNORE_QUIET,
            decision(
                incomingFull = false,
                currentEventKey = "main:5:1700000000000:2",
                currentFull = true,
                realSessionActive = true,
            ),
        )
    }
}
