package ru.sonnyritm.app.core.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmSessionPresentationTest {
    @Test
    fun realSmartWakeIsQuietWakeAndFullScreen() {
        assertEquals(
            AlarmSessionPresentation(fullScreen = true, quietWake = true),
            alarmSessionPresentation(AlarmSessionOwner.REAL, startFull = false),
        )
    }

    @Test
    fun mainAlarmIsFullScreenWithoutQuietWake() {
        assertEquals(
            AlarmSessionPresentation(fullScreen = true, quietWake = false),
            alarmSessionPresentation(AlarmSessionOwner.REAL, startFull = true),
        )
    }

    @Test
    fun selfCheckIsNeverFullScreenOrQuietWake() {
        assertEquals(
            AlarmSessionPresentation(fullScreen = false, quietWake = false),
            alarmSessionPresentation(AlarmSessionOwner.TEST, startFull = false),
        )
        assertEquals(
            AlarmSessionPresentation(fullScreen = false, quietWake = false),
            alarmSessionPresentation(AlarmSessionOwner.TEST, startFull = true),
        )
    }
}
