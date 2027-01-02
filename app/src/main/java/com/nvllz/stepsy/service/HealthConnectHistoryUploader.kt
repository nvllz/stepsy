package com.nvllz.stepsy.service

import android.content.Context
import com.nvllz.stepsy.util.Database
import com.nvllz.stepsy.util.HealthConnectHistoryDay
import com.nvllz.stepsy.util.Util
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

internal data class HealthConnectHistoryUploadResult(
    val daysUploaded: Int,
    val recordsUploaded: Int,
    val stepsUploaded: Long,
    val recordsSkippedForOverlap: Int,
)

/**
 * One-time backfill from Stepsy's local sensor/manual history into Health Connect.
 *
 * This class deliberately does not call any Health Connect read API or compare external records.
 * Every eligible Stepsy-originated local day is uploaded as stored; imported-only Health Connect
 * aggregates are excluded by provenance so they can never be written back as Stepsy data.
 * Stable client IDs make retries idempotent and let Health Connect handle source aggregation.
 */
internal class HealthConnectHistoryUploader(
    context: Context,
    private val manager: HealthConnectManager,
) {
    private val appContext = context.applicationContext

    suspend fun uploadOldData(): HealthConnectHistoryUploadResult {
        if (manager.availability() != HealthConnectAvailability.AVAILABLE) {
            throw IllegalStateException("Health Connect is not available")
        }
        if (!manager.hasWriteStepsPermission()) {
            throw SecurityException("WRITE_STEPS permission has not been granted")
        }
        if (!manager.hasReadHealthDataHistoryPermission()) {
            throw SecurityException("READ_HEALTH_DATA_HISTORY permission has not been granted")
        }

        val today = Util.todayDateString()
        val history = Database.getInstance(appContext).loadHealthConnectHistoryForUpload(today)
        if (history.isEmpty()) return HealthConnectHistoryUploadResult(0, 0, 0L, 0)

        // Stable IDs make a retry an upsert; the higher version never creates another client record.
        val version = System.currentTimeMillis().coerceAtLeast(1L)
        val writes = history.flatMap { day -> buildDayRecords(day, version) }
        val result = if (writes.isNotEmpty()) manager.writeStepsBatch(writes)
            else HealthConnectBatchWriteResult(emptySet(), emptySet())

        val db = Database.getInstance(appContext)
        // Validate every acknowledgement before changing local sync state. If any record is not
        // confirmed, leave the date eligible for retry; existing client IDs make retrying the
        // already-inserted subset an idempotent upsert.
        val unacknowledged = writes.filterNot { it.clientRecordId in result.handledClientRecordIds }
        if (unacknowledged.isNotEmpty()) {
            throw IllegalStateException(
                "Health Connect did not acknowledge historical record ${unacknowledged.first().clientRecordId}",
            )
        }
        for (write in writes) {
            db.recordHealthConnectWriteHandled(
                clientRecordId = write.clientRecordId,
                date = write.logicalDate,
                steps = write.count,
                start = write.start,
                end = write.end,
                skippedForOverlap = write.clientRecordId in result.skippedClientRecordIds,
                markDateHandled = false,
            )
        }
        // Mark a day complete only after every record belonging to it has been acknowledged.
        // A crash/DB failure mid-loop therefore retries the whole day instead of silently
        // excluding the unprocessed remainder. Repeated upserts use the same stable IDs.
        writes.map { it.logicalDate }.distinct().forEach(db::markHealthConnectWriteDate)

        return HealthConnectHistoryUploadResult(
            daysUploaded = history.count { it.totalSteps > 0 },
            recordsUploaded = result.recordsWritten,
            stepsUploaded = history.sumOf { it.totalSteps.coerceAtLeast(0).toLong() },
            recordsSkippedForOverlap = result.recordsSkippedForOverlap,
        )
    }

    private fun buildDayRecords(
        day: HealthConnectHistoryDay,
        version: Long,
    ): List<HealthConnectStepWrite> {
        val total = day.totalSteps.coerceAtLeast(0)
        if (total == 0) return emptyList()
        val range = Util.labelBounds(day.date)
        val zone = ZoneId.systemDefault()
        val date = LocalDate.parse(day.date)
        val dayStartMinute = range.start.atZone(zone).let { it.hour * 60 + it.minute }

        val hasNegativeAdjustment = day.adjustments.any { it.second < 0 }
        val manualSteps = day.adjustments.sumOf { it.second.coerceAtLeast(0).toLong() }
        val sensorTotal = total.toLong() - manualSteps
        // A daily fallback must be one record. Writing a day-wide sensor record plus separate
        // manual records would create overlapping records from Stepsy itself.
        if (hasNegativeAdjustment || sensorTotal < 0L) {
            return listOf(
                HealthConnectStepWrite(
                    start = range.start,
                    end = range.end,
                    count = total.toLong(),
                    clientRecordId = "stepsy-history-${day.date}-day",
                    clientRecordVersion = version,
                    logicalDate = day.date,
                ),
            )
        }

        val isFullTwentyFourHourDay = Duration.between(range.start, range.end).seconds == 24L * 60L * 60L
        val hourlyIsComplete = isFullTwentyFourHourDay &&
            day.hourlySteps.all { it >= 0 } &&
            day.hourlySteps.sumOf { it.toLong() } == sensorTotal &&
            (sensorTotal == 0L || day.hourlySteps.any { it > 0 })

        val records = mutableListOf<HealthConnectStepWrite>()
        if (hourlyIsComplete) {
            // Minute-resolution manual adjustments are folded into their containing hourly
            // record. This preserves the day total without producing an overlapping 1-second
            // manual record inside the same hourly sensor interval.
            val manualByHour = LongArray(24)
            day.adjustments.forEach { (minute, delta) ->
                if (delta <= 0) return@forEach
                val minuteOfDay = minute.coerceIn(0, 24 * 60 - 1)
                manualByHour[minuteOfDay / 60] += delta.toLong()
            }
            day.hourlySteps.forEachIndexed { hour, sensorCount ->
                val manualCount = manualByHour[hour]
                val combinedCount = sensorCount.toLong() + manualCount
                if (combinedCount <= 0L) return@forEachIndexed
                // A record containing only manual steps remains marked as manual. Mixed hourly
                // totals are marked automatic because the record also contains sensor data.
                val manualOnly = sensorCount == 0 && manualCount > 0L
                // Hours before the configured logical-day start belong to the following date.
                val recordDate = if (hour * 60 < dayStartMinute) date.plusDays(1) else date
                val localStart = LocalDateTime.of(recordDate, LocalTime.of(hour, 0))
                val start = localStart.atZone(zone).toInstant()
                val end = localStart.plusHours(1).atZone(zone).toInstant()
                if (end.isAfter(start)) {
                    records += HealthConnectStepWrite(
                        start = start,
                        end = end,
                        count = combinedCount,
                        clientRecordId = "stepsy-history-${day.date}-hour-$hour",
                        clientRecordVersion = version,
                        manual = manualOnly,
                        logicalDate = day.date,
                    )
                }
            }
        } else if (total > 0) {
            // Older/incomplete days cannot be split reliably. Publish the exact local net total
            // as one non-overlapping logical-day record.
            records += HealthConnectStepWrite(
                start = range.start,
                end = range.end,
                count = total.toLong(),
                clientRecordId = "stepsy-history-${day.date}-day",
                clientRecordVersion = version,
                manual = sensorTotal == 0L && manualSteps > 0L,
                logicalDate = day.date,
            )
        }
        return records
    }

}
