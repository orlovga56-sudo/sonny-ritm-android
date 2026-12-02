package ru.sonnyritm.app.data.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import ru.sonnyritm.app.domain.model.HealthAvailability
import ru.sonnyritm.app.domain.model.HealthSleepImport
import ru.sonnyritm.app.domain.repository.HealthConnectRepository
import java.time.Instant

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

    override suspend fun importLastNight(): HealthSleepImport? {
        if (availability() != HealthAvailability.AVAILABLE) return null
        val client = HealthConnectClient.getOrCreate(context)
        val granted = client.permissionController.getGrantedPermissions()
        if (HealthPermission.getReadPermission(SleepSessionRecord::class) !in granted) return null
        val now = Instant.now()
        val response = client.readRecords(
            ReadRecordsRequest(
                recordType = SleepSessionRecord::class,
                timeRangeFilter = TimeRangeFilter.between(now.minusSeconds(36 * 3600), now),
            )
        )
        val record = response.records.maxByOrNull { it.endTime } ?: return null
        var deep = 0L
        var rem = 0L
        var light = 0L
        for (stage in record.stages) {
            val minutes = (stage.endTime.epochSecond - stage.startTime.epochSecond) / 60
            when (stage.stage) {
                SleepSessionRecord.STAGE_TYPE_DEEP -> deep += minutes
                SleepSessionRecord.STAGE_TYPE_REM -> rem += minutes
                SleepSessionRecord.STAGE_TYPE_LIGHT -> light += minutes
            }
        }
        return HealthSleepImport(
            bedTime = record.startTime,
            wakeTime = record.endTime,
            deepMinutes = deep.takeIf { it > 0 }?.toInt(),
            remMinutes = rem.takeIf { it > 0 }?.toInt(),
            lightMinutes = light.takeIf { it > 0 }?.toInt(),
            sourceLabel = record.metadata.dataOrigin.packageName,
        )
    }

    companion object {
        val sleepPermission: String = HealthPermission.getReadPermission(SleepSessionRecord::class)
    }
}
