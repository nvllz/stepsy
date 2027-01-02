package com.nvllz.stepsy.service

import android.content.Context
import com.nvllz.stepsy.util.Database
import com.nvllz.stepsy.util.Util
import java.time.LocalDate

internal data class HealthConnectHistoryReadResult(
    val daysImported: Int,
    val stepsImported: Long,
)

/**
 * Imports historical Health Connect data into the separate aggregate cache.
 *
 * Raw StepsRecord values are inspected only to discover the date range. Counts are never summed
 * from raw records; all imported totals/hourly buckets come from Health Connect aggregation.
 * Existing Stepsy History/Slots/Adjust rows are not modified.
 */
internal class HealthConnectHistoryReader(
    context: Context,
    private val manager: HealthConnectManager,
) {
    private val appContext = context.applicationContext

    suspend fun readOldData(): HealthConnectHistoryReadResult {
        if (manager.availability() != HealthConnectAvailability.AVAILABLE) {
            throw IllegalStateException("Health Connect is not available")
        }
        if (!manager.canReadHealthDataHistory()) {
            throw IllegalStateException("This Health Connect provider does not support full history access")
        }
        if (!manager.hasReadStepsPermission()) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        if (!manager.hasReadHealthDataHistoryPermission()) {
            throw SecurityException("Allow Health Connect access to past data before syncing history")
        }

        // The current logical day remains owned by live synchronization. Historical import stops
        // exactly at its start, respecting Stepsy's configured day boundary and DST rules.
        val today = Util.todayDateString()
        val todayStart = Util.labelBounds(today).start
        val bounds = manager.findStepRecordTimeBounds(todayStart)
            ?: return HealthConnectHistoryReadResult(0, 0L)
        val firstLogicalDate = Util.label(bounds.earliestStart.toEpochMilli())
        val historyStart = Util.labelBounds(firstLogicalDate).start
        if (!historyStart.isBefore(todayStart)) return HealthConnectHistoryReadResult(0, 0L)

        // One bounded aggregate query sequence returns hourly buckets grouped by Stepsy logical
        // date. Do not copy raw Health Connect records into the local sensor history.
        val hourlyByDate = manager.aggregateHourlyStepsByDate(historyStart, todayStart)
        val database = Database.getInstance(appContext)
        var daysImported = 0
        var stepsImported = 0L

        // Persist zero-step days as well. In read mode, an aggregate of zero is meaningful: it
        // must replace a local display value for that covered date rather than fall back to it.
        var date = LocalDate.parse(firstLogicalDate)
        val todayDate = LocalDate.parse(today)
        while (date.isBefore(todayDate)) {
            val dateKey = date.toString()
            val hourly = hourlyByDate[dateKey] ?: IntArray(Database.SLOT_COUNT)
            val total = hourly.sumOf { it.coerceAtLeast(0).toLong() }
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

            // Cache first, then mark the date as imported. If persistence fails partway through,
            // retrying the import replaces the same cache and cannot modify local Stepsy rows.
            database.saveHealthConnectDay(dateKey, total, hourly)
            database.markHealthConnectReadDate(dateKey)
            daysImported++
            stepsImported += total.toLong()
            date = date.plusDays(1)
        }

        return HealthConnectHistoryReadResult(daysImported, stepsImported)
    }
}
