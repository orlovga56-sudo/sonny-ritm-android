package ru.sonnyritm.app.data.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.domain.model.HealthImportOutcome
import ru.sonnyritm.app.domain.model.HealthImportStatus
import ru.sonnyritm.app.domain.repository.HealthConnectRepository
import ru.sonnyritm.app.domain.usecase.HealthSleepImporter
import ru.sonnyritm.app.domain.usecase.RawSleepSession
import ru.sonnyritm.app.domain.usecase.RawSleepStage
import ru.sonnyritm.app.domain.usecase.RawSleepStageType
import java.time.Instant
import java.time.ZoneId

class HealthConnectManager(private val context: Context) : HealthConnectRepository {
    override suspend fun availability(): HealthAvailability = try {
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
            else -> HealthAvailability.NOT_INSTALLED
        }
    } catch (_: Exception) {
        HealthAvailability.ERROR
    }

    override suspend fun sleepPermissionGranted(): Boolean {
        return try {
            if (availability() != HealthAvailability.AVAILABLE) return false
            HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions().contains(
                HealthPermission.getReadPermission(SleepSessionRecord::class),
            )
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun importLastNight(now: Instant, zone: ZoneId): HealthImportOutcome {
        val availability = availability()
        if (availability != HealthAvailability.AVAILABLE) {
            return HealthImportOutcome(
                HealthImportStatus.NOT_AVAILABLE,
                reason = when (availability) {
                    HealthAvailability.UPDATE_REQUIRED -> "Требуется обновить Health Connect."
                    HealthAvailability.NOT_INSTALLED -> "Health Connect не установлен."
                    else -> "Health Connect недоступен."
                },
            )
        }
        return try {
            val client = HealthConnectClient.getOrCreate(context)
            val granted = client.permissionController.getGrantedPermissions()
            if (HealthPermission.getReadPermission(SleepSessionRecord::class) !in granted) {
                return HealthImportOutcome(
                    HealthImportStatus.NOT_AVAILABLE,
                    reason = "Нет разрешения на чтение сна в Health Connect.",
                )
            }
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(now.minusSeconds(48 * 3600), now),
                )
            )
            val imported = response.records
                .map { it.toRawSession() }
                .mapNotNull { HealthSleepImporter.build(it, now, zone) }
                .maxByOrNull { it.wakeTime }
            if (imported == null) {
                HealthImportOutcome(
                    HealthImportStatus.NO_DATA,
                    reason = "За прошедшую ночь нет завершённых записей сна с достаточной длительностью.",
                )
            } else {
                HealthImportOutcome(HealthImportStatus.IMPORTED, imported)
            }
        } catch (_: Exception) {
            HealthImportOutcome(
                HealthImportStatus.NO_DATA,
                reason = "Не удалось прочитать записи Health Connect.",
            )
        }
    }

    private fun SleepSessionRecord.toRawSession(): RawSleepSession = RawSleepSession(
        start = startTime,
        end = endTime,
        stages = stages.map { stage ->
            RawSleepStage(
                start = stage.startTime,
                end = stage.endTime,
                type = when (stage.stage) {
                    SleepSessionRecord.STAGE_TYPE_DEEP -> RawSleepStageType.DEEP
                    SleepSessionRecord.STAGE_TYPE_REM -> RawSleepStageType.REM
                    SleepSessionRecord.STAGE_TYPE_LIGHT -> RawSleepStageType.LIGHT
                    SleepSessionRecord.STAGE_TYPE_SLEEPING -> RawSleepStageType.SLEEPING
                    SleepSessionRecord.STAGE_TYPE_AWAKE,
                    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> RawSleepStageType.AWAKE
                    else -> RawSleepStageType.UNKNOWN
                },
            )
        },
        sourceLabel = metadata.dataOrigin.packageName,
    )

    companion object {
        val sleepPermission: String = HealthPermission.getReadPermission(SleepSessionRecord::class)
    }
}
