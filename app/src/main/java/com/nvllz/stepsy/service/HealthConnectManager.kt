package com.nvllz.stepsy.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.nvllz.stepsy.util.Util
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

internal data class HealthConnectStepWrite(
    val start: Instant,
    val end: Instant,
    val count: Long,
    val clientRecordId: String,
    val clientRecordVersion: Long,
    val manual: Boolean = false,
    val logicalDate: String = "",
)

internal data class HealthConnectBatchWriteResult(
    val writtenClientRecordIds: Set<String>,
    val skippedClientRecordIds: Set<String>,
) {
    val recordsWritten: Int get() = writtenClientRecordIds.size
    val recordsSkippedForOverlap: Int get() = skippedClientRecordIds.size
    val handledClientRecordIds: Set<String> get() = writtenClientRecordIds + skippedClientRecordIds
}

internal data class HealthConnectStepRecordTimeBounds(
    val earliestStart: Instant,
    val latestEnd: Instant,
)

internal class HealthConnectManager(context: Context) : HealthConnectBackend {
    private val appContext = context.applicationContext

    override fun availability(): HealthConnectAvailability = runCatching {
        when (HealthConnectClient.getSdkStatus(appContext)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }
    }.getOrDefault(HealthConnectAvailability.UNAVAILABLE)

    private fun clientOrNull(): HealthConnectClient? =
        if (availability() == HealthConnectAvailability.AVAILABLE) {
            HealthConnectClient.getOrCreate(appContext)
        } else {
            null
        }

    suspend fun hasWriteStepsPermission(): Boolean {
        val client = runCatching { clientOrNull() }.getOrNull() ?: return false
        return runCatching {
            WRITE_STEPS_PERMISSION in client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
    }

    suspend fun canReadHealthDataHistory(): Boolean {
        val client = runCatching { clientOrNull() }.getOrNull() ?: return false
        return runCatching {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
    }

    suspend fun hasReadHealthDataHistoryPermission(): Boolean {
        val client = runCatching { clientOrNull() }.getOrNull() ?: return false
        return runCatching {
            READ_HEALTH_DATA_HISTORY_PERMISSION in client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
    }

    override suspend fun hasReadStepsPermission(): Boolean {
        val client = runCatching { clientOrNull() }.getOrNull() ?: return false
        return runCatching {
            READ_STEPS_PERMISSION in client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
    }

    suspend fun connectionStatus(
        wasConnected: Boolean,
        needsRead: Boolean = true,
        needsWrite: Boolean = false,
    ): HealthConnectConnectionStatus {
        val currentAvailability = availability()
        val permissionGranted = currentAvailability == HealthConnectAvailability.AVAILABLE &&
            (!needsRead || hasReadStepsPermission()) && (!needsWrite || hasWriteStepsPermission())
        return resolveHealthConnectConnectionStatus(currentAvailability, permissionGranted, wasConnected)
    }

    /** Reads only the aggregate metric. Never reads or sums individual StepsRecord instances. */
    override suspend fun aggregateSteps(start: Instant, end: Instant): Long {
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (READ_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        val response = client.aggregate(
            AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end),
            ),
        )
        return (response[StepsRecord.COUNT_TOTAL] ?: 0L).coerceAtLeast(0L)
    }

    /**
     * Finds the extent of available historical step records without importing their individual
     * counts. The actual history import always uses Health Connect aggregates.
     *
     * This scan is user-initiated and page-bounded; only the earliest/latest timestamps are kept
     * in memory. Extended-history permission is required so an old record cannot be silently
     * missed and then replaced with an incomplete historical import.
     */
    suspend fun findStepRecordTimeBounds(beforeExclusive: Instant): HealthConnectStepRecordTimeBounds? {
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        val permissions = client.permissionController.getGrantedPermissions()
        if (READ_STEPS_PERMISSION !in permissions) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        if (READ_HEALTH_DATA_HISTORY_PERMISSION !in permissions) {
            throw SecurityException("Allow Health Connect access to past data before syncing history")
        }
        if (!beforeExclusive.isAfter(Instant.EPOCH)) return null

        var earliest: Instant? = null
        var latest: Instant? = null
        var pageToken: String? = null
        val seenPageTokens = mutableSetOf<String>()
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = StepsRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(Instant.EPOCH, beforeExclusive),
                    pageSize = 1_000,
                    pageToken = pageToken,
                ),
            )
            for (record in response.records) {
                if (earliest == null || record.startTime.isBefore(earliest)) earliest = record.startTime
                if (latest == null || record.endTime.isAfter(latest)) latest = record.endTime
            }
            val nextToken = response.pageToken?.takeIf(String::isNotEmpty)
            if (nextToken != null && !seenPageTokens.add(nextToken)) {
                throw IllegalStateException("Health Connect repeated a history page token")
            }
            pageToken = nextToken
        } while (pageToken != null)

        val first = earliest ?: return null
        val last = latest ?: return null
        return HealthConnectStepRecordTimeBounds(first, last)
    }

    /**
     * Reads Health Connect's deduplicated hourly aggregate. The returned array is indexed by the
     * device's local wall-clock hour, matching the existing Stepsy hourly chart storage.
     */
    suspend fun aggregateHourlySteps(start: Instant, end: Instant): IntArray {
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (READ_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        val buckets = client.aggregateGroupByDuration(
            AggregateGroupByDurationRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end),
                timeRangeSlicer = Duration.ofHours(1),
            ),
        )
        val zone = ZoneId.systemDefault()
        val hourly = IntArray(24)
        for (bucket in buckets) {
            val hour = bucket.startTime.atZone(zone).hour
            val count = (bucket.result[StepsRecord.COUNT_TOTAL] ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            hourly[hour] = (hourly[hour].toLong() + count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        }
        return hourly
    }

    /**
     * Reads hourly Health Connect aggregates for a multi-day range, grouped by Stepsy's logical
     * date. Empty buckets are omitted by Health Connect, so only hours with records are returned.
     */
    suspend fun aggregateHourlyStepsByDate(start: Instant, end: Instant): Map<String, IntArray> {
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (READ_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        val zone = ZoneId.systemDefault()
        val byDate = linkedMapOf<String, IntArray>()
        var chunkStart = start
        // Bound each response while preserving local day/hour boundaries across DST changes.
        while (chunkStart.isBefore(end)) {
            val nextLocalBoundary = chunkStart.atZone(zone).toLocalDateTime()
                .plusDays(90)
                .atZone(zone)
                .toInstant()
            val chunkEnd = if (nextLocalBoundary.isBefore(end)) nextLocalBoundary else end
            val buckets = client.aggregateGroupByDuration(
                AggregateGroupByDurationRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(chunkStart, chunkEnd),
                    timeRangeSlicer = Duration.ofHours(1),
                ),
            )
            for (bucket in buckets) {
                val count = (bucket.result[StepsRecord.COUNT_TOTAL] ?: 0L).coerceAtLeast(0L)
                if (count == 0L) continue
                val bucketStart = bucket.startTime
                val logicalDate = Util.label(bucketStart.toEpochMilli())
                val hour = bucketStart.atZone(zone).hour
                val hourly = byDate.getOrPut(logicalDate) { IntArray(24) }
                hourly[hour] = (hourly[hour].toLong() + count)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
            chunkStart = chunkEnd
        }
        return byDate
    }

    /**
     * Inserts every eligible Stepsy-originated record. No READ_STEPS permission or raw-record
     * overlap query is needed for writing: another source's nearby/overlapping record must never
     * suppress Stepsy's upload. Health Connect applies its own source aggregation and user-selected
     * source priorities. Stable client IDs make retries idempotent.
     */
    suspend fun writeStepsBatch(records: List<HealthConnectStepWrite>): HealthConnectBatchWriteResult {
        if (records.isEmpty()) return HealthConnectBatchWriteResult(emptySet(), emptySet())
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (WRITE_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("WRITE_STEPS permission has not been granted")
        }

        val zone = ZoneId.systemDefault()
        val writtenIds = linkedSetOf<String>()
        for (batch in records.chunked(1_000)) {
            val healthRecords = batch.map { item ->
                require(item.count > 0L) { "Step count must be positive" }
                require(item.end.isAfter(item.start)) { "Step interval must have a positive duration" }
                StepsRecord(
                    startTime = item.start,
                    startZoneOffset = zone.rules.getOffset(item.start),
                    endTime = item.end,
                    endZoneOffset = zone.rules.getOffset(item.end),
                    count = item.count,
                    metadata = if (item.manual) {
                        Metadata.manualEntry(
                            clientRecordId = item.clientRecordId,
                            clientRecordVersion = item.clientRecordVersion,
                            device = Device(type = Device.TYPE_PHONE),
                        )
                    } else {
                        Metadata.autoRecorded(
                            device = Device(type = Device.TYPE_PHONE),
                            clientRecordId = item.clientRecordId,
                            clientRecordVersion = item.clientRecordVersion,
                        )
                    },
                )
            }
            Log.i(TAG, "Inserting ${healthRecords.size} Stepsy step records into Health Connect")
            client.insertRecords(healthRecords)
            writtenIds += batch.map { it.clientRecordId }
        }
        return HealthConnectBatchWriteResult(writtenIds, emptySet())
    }

    /** Writes only Stepsy-originated steps. Callers must never pass a Health Connect aggregate here. */
    suspend fun writeSteps(
        start: Instant,
        end: Instant,
        count: Long,
        clientRecordId: String,
        manual: Boolean = false,
        clientRecordVersion: Long = 0L,
    ) {
        require(count > 0L) { "Step count must be positive" }
        require(end.isAfter(start)) { "Step interval must have a positive duration" }
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (WRITE_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("WRITE_STEPS permission has not been granted")
        }
        val zone = ZoneId.systemDefault()
        val record = StepsRecord(
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            count = count,
            metadata = if (manual) {
                Metadata.manualEntry(
                    clientRecordId = clientRecordId,
                    clientRecordVersion = clientRecordVersion,
                    device = Device(type = Device.TYPE_PHONE),
                )
            } else {
                Metadata.autoRecorded(
                    device = Device(type = Device.TYPE_PHONE),
                    clientRecordId = clientRecordId,
                    clientRecordVersion = clientRecordVersion,
                )
            },
        )
        client.insertRecords(listOf(record))
    }

    companion object {
        private const val TAG = "StepsyHealthConnect"
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"
        val READ_STEPS_PERMISSION: String = HealthPermission.getReadPermission(StepsRecord::class)
        val WRITE_STEPS_PERMISSION: String = HealthPermission.getWritePermission(StepsRecord::class)
        val READ_HEALTH_DATA_HISTORY_PERMISSION: String = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

        fun openHealthConnectSettings(context: Context) {
            val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure {
                    val fallback = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$PROVIDER_PACKAGE"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(fallback) }
                }
        }

        fun openProviderUpdate(context: Context) {
            val storeUri = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
            val marketIntent = Intent(Intent.ACTION_VIEW, storeUri).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("overlay", true)
                putExtra("callerId", context.packageName)
            }
            runCatching { context.startActivity(marketIntent) }.onFailure {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER_PACKAGE"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(webIntent) }
            }
        }
    }
}
