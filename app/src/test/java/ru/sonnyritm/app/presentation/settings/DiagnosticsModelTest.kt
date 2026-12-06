package ru.sonnyritm.app.presentation.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.sonnyritm.app.domain.model.Alarm
import java.time.Instant
import java.time.ZoneOffset

class DiagnosticsModelTest {
    private val now = Instant.parse("2026-12-06T20:00:00Z")

    @Test
    fun `disabled alarms never become an active schedule`() {
        val disabled = Alarm(
            hour = 7,
            minute = 30,
            enabled = false,
            gradual = true,
            windowMinutes = 30,
            scheduleRevision = 4,
        )

        val info = alarmDiagnostics(listOf(disabled), now, ZoneOffset.UTC)

        assertEquals(0, info.enabledCount)
        assertTrue(info.enabledAlarms.isEmpty())
        assertNull(info.nextTrigger)
        assertFalse("Smart Wake must not be advertised for a disabled alarm", info.smartWakeConfigured)
    }

    @Test
    fun `only enabled alarms contribute to next trigger and smart wake`() {
        val disabled = Alarm(hour = 6, minute = 0, enabled = false, scheduleRevision = 3)
        val enabled = Alarm(hour = 8, minute = 15, gradual = true, windowMinutes = 20)

        val info = alarmDiagnostics(listOf(disabled, enabled), now, ZoneOffset.UTC)

        assertEquals(1, info.enabledCount)
        assertEquals(listOf(enabled), info.enabledAlarms)
        assertEquals(Instant.parse("2026-12-07T08:15:00Z"), info.nextTrigger)
        assertTrue(info.smartWakeConfigured)
    }

    @Test
    fun `smart wake is not configured when the window is zero`() {
        val enabled = Alarm(hour = 8, minute = 15, gradual = true, windowMinutes = 0)

        val info = alarmDiagnostics(listOf(enabled), now, ZoneOffset.UTC)

        assertFalse(info.smartWakeConfigured)
        assertEquals(1, info.enabledCount)
    }
}
