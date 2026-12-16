package app.serenas.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.serenas.core.Interval
import app.serenas.core.Workout
import java.time.Instant
import kotlin.reflect.KClass

data class HealthData(val sleep: List<Interval>, val workouts: List<Workout>, val fetchedAt: Long) {
    companion object { val EMPTY = HealthData(emptyList(), emptyList(), 0L) }
}

/** Sleep and workouts from Health Connect (D30). */
class HealthSource(private val context: Context) {

    val permissions: Set<String> = setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        BACKGROUND_PERMISSION,
    )

    fun available(): Boolean = HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    /** Health Connect is a separate app that is missing or too old (Android 13 and earlier), so it can be installed. */
    fun installable(): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    suspend fun granted(): Set<String> =
        if (!available()) emptySet() else runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())

    /** Returns null when reading is not possible (no permission, background without D30 permission, etc.). */
    suspend fun read(from: Instant, now: Long): HealthData? {
        if (!available()) return null
        return runCatching {
            val granted = client.permissionController.getGrantedPermissions()
            val sleep = if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
                readAll(SleepSessionRecord::class, from).map { Interval(it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }
            } else emptyList()
            val workouts = if (HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted) {
                readAll(ExerciseSessionRecord::class, from).map {
                    Workout(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.exerciseType)
                }
            } else emptyList()
            HealthData(sleep, workouts, now)
        }.getOrNull()
    }

    private suspend fun <T : Record> readAll(type: KClass<T>, from: Instant): List<T> {
        val all = ArrayList<T>()
        var token: String? = null
        do {
            val resp = client.readRecords(ReadRecordsRequest(type, TimeRangeFilter.after(from), pageSize = 1000, pageToken = token))
            all += resp.records
            token = resp.pageToken
        } while (token != null)
        return all
    }

    companion object {
        const val BACKGROUND_PERMISSION = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        const val HISTORY_DAYS = 30L
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"
    }
}
