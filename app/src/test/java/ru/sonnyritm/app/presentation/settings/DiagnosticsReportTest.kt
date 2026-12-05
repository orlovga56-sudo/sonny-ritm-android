package ru.sonnyritm.app.presentation.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsReportTest {
    @Test
    fun `report includes technical data and never personal content`() {
        val report = formatReport(
            listOf(
                DiagnosticItem("Версия приложения", "1.4.0 (7)", true),
                DiagnosticItem("Часовой пояс", "Europe/Moscow", null),
            ),
        )

        assertTrue(report.contains("Сонный Ритм — диагностический отчёт"))
        assertTrue(report.contains("1.4.0 (7)"))
        assertTrue(report.contains("Europe/Moscow"))
        // The report must stay safe to share: no display names, sleep history,
        // backup content or device identifiers.
        assertFalse(report.contains("displayName"))
        assertFalse(report.contains("morningPlan"))
        assertFalse(report.contains("note"))
        assertFalse(report.contains("user"))
    }
}
