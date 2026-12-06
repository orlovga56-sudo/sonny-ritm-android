package ru.sonnyritm.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.sonnyritm.app.domain.model.DaySleepPlan
import ru.sonnyritm.app.domain.model.WeeklySleepPlan
import java.time.Instant

class BackupCodecTest {
    private fun night(date: String = "2026-12-02", estimated: Int? = 450) = BackupNight(
        date = date,
        bedTime = Instant.parse("2026-12-01T22:00:00Z").toEpochMilli(),
        wakeTime = Instant.parse("2026-12-02T06:00:00Z").toEpochMilli(),
        lastActivity = null,
        inactivityMinutes = 480,
        estimatedSleepMinutes = estimated,
        awakenings = 1,
        confidence = "MEDIUM",
        source = "AUTO",
        note = "test",
        intervals = listOf(
            BackupInterval(
                Instant.parse("2026-12-01T22:00:00Z").toEpochMilli(),
                Instant.parse("2026-12-02T06:00:00Z").toEpochMilli(),
            )
        ),
    )

    private fun validFile() = BackupFile(
        exportedAt = 1_800_000_000_000,
        appVersion = "1.3.0",
        nights = listOf(night()),
        alarms = listOf(BackupAlarm(hour = 7, minute = 30, label = "Подъём", daysMask = 1)),
        wellbeing = listOf(BackupWellbeing("2026-12-02", 4, "ok")),
        settings = BackupSettings(displayName = "Тест", sleepLatencyMinutes = 15),
    )

    private fun decodeError(file: BackupFile): String {
        val result = BackupCodec.decode(BackupCodec.encode(file))
        assertTrue(result is BackupDecodeResult.Error)
        return (result as BackupDecodeResult.Error).message
    }

    @Test
    fun `valid backup round trips`() {
        val file = validFile()
        val result = BackupCodec.decode(BackupCodec.encode(file))
        assertTrue(result is BackupDecodeResult.Success)
        assertEquals(file, (result as BackupDecodeResult.Success).file)
    }

    @Test
    fun `blank and corrupted files are rejected`() {
        assertTrue(BackupCodec.decode("") is BackupDecodeResult.Error)
        assertTrue(BackupCodec.decode("{ not json") is BackupDecodeResult.Error)
        assertTrue(BackupCodec.decode("x".repeat(BackupCodec.MAX_BYTES + 1)) is BackupDecodeResult.Error)
    }

    @Test
    fun `unknown format and future version are rejected`() {
        assertTrue(decodeError(validFile().copy(format = "other-app")).isNotBlank())
        assertTrue(decodeError(validFile().copy(version = BackupCodec.CURRENT_VERSION + 1)).contains("Обновите"))
    }

    @Test
    fun `duplicate nights and impossible durations are rejected`() {
        val duplicate = validFile().copy(nights = listOf(night(), night()))
        assertTrue(decodeError(duplicate).contains("повторяется"))
        val tooLong = validFile().copy(nights = listOf(night(estimated = 600)))
        assertTrue(decodeError(tooLong).contains("больше времени"))
        val reversed = validFile().copy(
            nights = listOf(night().copy(bedTime = Instant.parse("2026-12-02T07:00:00Z").toEpochMilli()))
        )
        assertTrue(decodeError(reversed).contains("пробуждение"))
    }

    @Test
    fun `invalid alarms and wellbeing are rejected`() {
        assertTrue(decodeError(validFile().copy(alarms = listOf(BackupAlarm(hour = 24, minute = 0)))).isNotBlank())
        assertTrue(decodeError(validFile().copy(alarms = listOf(BackupAlarm(hour = 7, minute = 60)))).isNotBlank())
        assertTrue(decodeError(validFile().copy(wellbeing = listOf(BackupWellbeing("2026-12-02", 9)))).isNotBlank())
        assertTrue(decodeError(validFile().copy(wellbeing = listOf(BackupWellbeing("not-a-date", 3)))).isNotBlank())
        assertTrue(decodeError(validFile().copy(settings = BackupSettings(sleepLatencyMinutes = 500))).isNotBlank())
    }

    @Test
    fun `manual flag and sleep stages survive a round trip`() {
        val source = validFile().copy(
            nights = listOf(
                night().copy(
                    manuallyEdited = true,
                    deepSleepMinutes = 90,
                    remSleepMinutes = 80,
                    lightSleepMinutes = 300,
                )
            )
        )
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        val restored = (result as BackupDecodeResult.Success).file.nights.single()
        assertTrue(restored.manuallyEdited)
        assertEquals(90, restored.deepSleepMinutes)
        assertEquals(80, restored.remSleepMinutes)
        assertEquals(300, restored.lightSleepMinutes)
        assertEquals(1, restored.intervals.size)
    }

    @Test
    fun `alarm melody volume and louder mode survive a round trip`() {
        val source = validFile().copy(
            alarms = listOf(
                BackupAlarm(
                    hour = 6,
                    minute = 45,
                    soundKey = "user:content://media/external/audio/media/123",
                    volume = 1f,
                    louder = true,
                )
            ),
            settings = BackupSettings(
                alarmDefaultSoundKey = "system:content://settings/system/alarm_alert",
                alarmDefaultVolume = 0.75f,
                alarmDefaultLouder = true,
            ),
        )
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        val restored = (result as BackupDecodeResult.Success).file
        val alarm = restored.alarms.single()
        assertEquals("user:content://media/external/audio/media/123", alarm.soundKey)
        assertEquals(1f, alarm.volume, 0.0001f)
        assertTrue(alarm.louder)
        assertTrue(restored.settings.alarmDefaultLouder)
        assertEquals(0.75f, restored.settings.alarmDefaultVolume, 0.0001f)
    }

    @Test
    fun `version one backups without the new fields remain importable`() {
        val old = validFile().copy(version = 1)
        val result = BackupCodec.decode(BackupCodec.encode(old))
        assertTrue(result is BackupDecodeResult.Success)
        val file = (result as BackupDecodeResult.Success).file
        assertTrue(!file.alarms.single().louder)
        assertEquals(0.9f, file.settings.alarmDefaultVolume, 0.0001f)
    }

    @Test
    fun `long user file uri is accepted but absurd sound values are rejected`() {
        val longUri = "user:content://media/external/audio/" + "a".repeat(300)
        val result = BackupCodec.decode(
            BackupCodec.encode(
                validFile().copy(alarms = listOf(BackupAlarm(hour = 7, minute = 0, soundKey = longUri)))
            )
        )
        assertTrue(result is BackupDecodeResult.Success)
        val tooLong = validFile().copy(
            alarms = listOf(BackupAlarm(hour = 7, minute = 0, soundKey = "user:" + "a".repeat(5_000)))
        )
        assertTrue(decodeError(tooLong).contains("длинное"))
    }

    @Test
    fun `invalid default melody volume is rejected`() {
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(alarmDefaultVolume = 2f))).isNotBlank()
        )
    }

    @Test
    fun `reserve melody fields survive a backup round trip`() {
        val source = validFile().copy(
            alarms = listOf(
                BackupAlarm(
                    hour = 7,
                    minute = 30,
                    label = "Подъём",
                    daysMask = 1,
                    soundKey = "user:content://media/external/audio/media/123",
                    volume = 1f,
                    louder = true,
                    fallbackSoundKey = "morning_bells",
                )
            ),
            settings = BackupSettings(
                displayName = "Тест",
                sleepLatencyMinutes = 15,
                alarmDefaultSoundKey = "system:content://settings/system/alarm_alert",
                alarmDefaultFallbackSoundKey = "soft_rain",
            ),
        )
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        val file = (result as BackupDecodeResult.Success).file
        assertEquals("morning_bells", file.alarms.single().fallbackSoundKey)
        assertTrue(file.alarms.single().louder)
        assertEquals("soft_rain", file.settings.alarmDefaultFallbackSoundKey)
    }

    @Test
    fun `version one backups fall back to the bundled reserve melody`() {
        val file = validFile().copy(version = 1)
        val result = BackupCodec.decode(BackupCodec.encode(file))
        assertTrue(result is BackupDecodeResult.Success)
        val restored = (result as BackupDecodeResult.Success).file
        assertEquals("dawn_light", restored.alarms.single().fallbackSoundKey)
        assertEquals("dawn_light", restored.settings.alarmDefaultFallbackSoundKey)
    }

    @Test
    fun `unknown fields are ignored for forward compatibility`() {
        val text = BackupCodec.encode(validFile())
        val withExtra = text.dropLast(1) + ",\"futureField\": {\"x\": 1}}"
        val result = BackupCodec.decode(withExtra)
        assertTrue(result is BackupDecodeResult.Success)
    }

    @Test
    fun `sleep plan settings survive a backup round trip`() {
        val source = validFile().copy(
            settings = BackupSettings(
                displayName = "Тест",
                sleepPlanDesiredMinutes = 450,
                sleepPlanBedtimeMinutes = 23 * 60,
                eveningReminderEnabled = true,
                eveningReminderMinutesBeforeSleep = 45,
                alarmDefaultFallbackSoundKey = "soft_rain",
            ),
        )
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        val restored = (result as BackupDecodeResult.Success).file.settings
        assertEquals(450, restored.sleepPlanDesiredMinutes)
        assertEquals(23 * 60, restored.sleepPlanBedtimeMinutes)
        assertTrue(restored.eveningReminderEnabled)
        assertEquals(45, restored.eveningReminderMinutesBeforeSleep)
        assertEquals("soft_rain", restored.alarmDefaultFallbackSoundKey)
    }

    @Test
    fun `a manual bedtime of midnight is preserved and not confused with absent`() {
        val source = validFile().copy(
            settings = BackupSettings(sleepPlanBedtimeMinutes = 0),
        )
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        assertEquals(0, (result as BackupDecodeResult.Success).file.settings.sleepPlanBedtimeMinutes)
    }

    @Test
    fun `old backups without sleep plan fields use safe defaults`() {
        // A v1.4.3 file: no sleep plan, no evening reminder, no reserve melody.
        val legacyJson = """
            {"format":"${BackupCodec.FORMAT}","version":1,"exportedAt":1,"appVersion":"1.4.3",
             "nights":[],"alarms":[{"hour":7,"minute":30}],
             "wellbeing":[],
             "settings":{"displayName":"Старый","sleepLatencyMinutes":15,
                         "alarmDefaultSoundKey":"dawn_light","alarmDefaultVolume":0.9}}
        """.trimIndent()
        val result = BackupCodec.decode(legacyJson)
        assertTrue(result is BackupDecodeResult.Success)
        val settings = (result as BackupDecodeResult.Success).file.settings
        assertEquals(480, settings.sleepPlanDesiredMinutes)
        assertEquals(null, settings.sleepPlanBedtimeMinutes)
        assertTrue(!settings.eveningReminderEnabled)
        assertEquals(10, settings.eveningReminderMinutesBeforeSleep)
        assertEquals("dawn_light", settings.alarmDefaultFallbackSoundKey)
    }

    @Test
    fun `invalid sleep plan values are rejected`() {
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(sleepPlanDesiredMinutes = 60))).contains("продолжительность")
        )
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(sleepPlanDesiredMinutes = 900))).contains("продолжительность")
        )
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(sleepPlanBedtimeMinutes = 1500))).contains("отхода")
        )
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(sleepPlanBedtimeMinutes = -1))).contains("отхода")
        )
        assertTrue(
            decodeError(validFile().copy(settings = BackupSettings(eveningReminderMinutesBeforeSleep = 500))).contains("напоминания")
        )
    }

    @Test
    fun `per weekday sleep plan survives a backup round trip`() {
        val weekly = WeeklySleepPlan(
            mapOf(
                5 to DaySleepPlan(bedtimeMinutes = 1439, eveningReminderEnabled = false),
                7 to DaySleepPlan(desiredSleepMinutes = 540, eveningReminderMinutesBeforeSleep = 0),
            ),
        )
        val source = validFile().copy(settings = BackupSettings(weeklySleepPlan = weekly.encode()))
        val result = BackupCodec.decode(BackupCodec.encode(source))
        assertTrue(result is BackupDecodeResult.Success)
        val restored = WeeklySleepPlan.decode((result as BackupDecodeResult.Success).file.settings.weeklySleepPlan)
        assertEquals(weekly, restored)
    }

    @Test
    fun `an old backup without a weekly plan restores to the shared plan for every day`() {
        val legacyJson = """
            {"format":"${BackupCodec.FORMAT}","version":2,"exportedAt":1,"appVersion":"1.4.5",
             "nights":[],"alarms":[],"wellbeing":[],
             "settings":{"sleepPlanDesiredMinutes":450,"sleepPlanBedtimeMinutes":1380,
                         "eveningReminderEnabled":true,"eveningReminderMinutesBeforeSleep":20}}
        """.trimIndent()
        val result = BackupCodec.decode(legacyJson)
        assertTrue(result is BackupDecodeResult.Success)
        val settings = (result as BackupDecodeResult.Success).file.settings
        assertEquals("", settings.weeklySleepPlan)
        val weekly = WeeklySleepPlan.decode(settings.weeklySleepPlan)
        assertTrue(weekly.days.isEmpty())
    }

    @Test
    fun `an oversized weekly plan payload is rejected`() {
        val huge = "1:480:::|".repeat(400)
        assertTrue(decodeError(validFile().copy(settings = BackupSettings(weeklySleepPlan = huge))).contains("дням недели"))
    }
}
