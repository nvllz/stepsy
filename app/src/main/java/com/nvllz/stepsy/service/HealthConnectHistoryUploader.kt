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
)

/**
 * One-time backfill from Stepsy's local History database into Health Connect.
 *
 * This class deliberately does not call any Health Connect read API. Data is taken exclusively
 * from Stepsy's own database. Dates already known to contain imported Health Connect totals or
 * live records already written by Stepsy are excluded by Database.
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

        val today = Util.todayDateString()
        val history = Database.getInstance(appContext).loadHealthConnectHistoryForUpload(today)
        if (history.isEmpty()) return HealthConnectHistoryUploadResult(0, 0, 0L)

        // A fresh, higher version updates a previous attempt with the same stable IDs.
        val version = System.currentTimeMillis().coerceAtLeast(1L)
        val writes = history.flatMap { day -> buildDayRecords(day, version) }
        if (writes.isNotEmpty()) manager.writeStepsBatch(writes)

        return HealthConnectHistoryUploadResult(
            daysUploaded = history.count { it.totalSteps > 0 },
            recordsUploaded = writes.size,
            stepsUploaded = history.sumOf { it.totalSteps.coerceAtLeast(0).toLong() },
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
        // Negative adjustments cannot be represented by a Health Connect StepsRecord. In that
        // uncommon case, upload the recorded net daily total as one record instead.
        if (hasNegativeAdjustment || manualSteps > total.toLong()) {
            return listOf(
                HealthConnectStepWrite(
                    start = range.start,
                    end = range.end,
                    count = total.toLong(),
                    clientRecordId = "stepsy-history-${day.date}-day",
                    clientRecordVersion = version,
                ),
            )
        }

        val sensorTotal = total.toLong() - manualSteps
        val isFullTwentyFourHourDay = Duration.between(range.start, range.end).seconds == 24L * 60L * 60L
        val hourlyIsComplete = isFullTwentyFourHourDay &&
            day.hourlySteps.all { it >= 0 } &&
            day.hourlySteps.sumOf { it.toLong() } == sensorTotal &&
            (sensorTotal == 0L || day.hourlySteps.any { it > 0 })

        val records = mutableListOf<HealthConnectStepWrite>()
        if (hourlyIsComplete) {
            day.hourlySteps.forEachIndexed { hour, count ->
                if (count <= 0) return@forEachIndexed
                // Stepsy's hourly slots use local wall-clock hour indices. Hours before the
                // configured logical-day start belong to the following calendar date.
                val recordDate = if (hour * 60 < dayStartMinute) date.plusDays(1) else date
                val localStart = LocalDateTime.of(recordDate, LocalTime.of(hour, 0))
                val start = localStart.atZone(zone).toInstant()
                val end = localStart.plusHours(1).atZone(zone).toInstant()
                if (end.isAfter(start)) {
                    records += HealthConnectStepWrite(
                        start = start,
                        end = end,
                        count = count.toLong(),
                        clientRecordId = "stepsy-history-${day.date}-hour-$hour",
                        clientRecordVersion = version,
                    )
                }
            }
        } else if (sensorTotal > 0L) {
            // Old days without complete hourly slots retain their exact local daily count.
            records += HealthConnectStepWrite(
                start = range.start,
                end = range.end,
                count = sensorTotal,
                clientRecordId = "stepsy-history-${day.date}-day",
                clientRecordVersion = version,
            )
        }

        // Manual additions are uploaded as manual records, separately from sensor-originated
        // steps, whenever their timestamps are available in Stepsy's adjustment history.
        day.adjustments.forEachIndexed { index, (minute, delta) ->
            if (delta <= 0) return@forEachIndexed
            val minuteOfDay = minute.coerceIn(0, 24 * 60 - 1)
            val recordDate = if (minuteOfDay < dayStartMinute) date.plusDays(1) else date
            val localStart = LocalDateTime.of(recordDate, LocalTime.MIDNIGHT)
                .plusMinutes(minuteOfDay.toLong())
            val start = localStart.atZone(zone).toInstant()
            records += HealthConnectStepWrite(
                start = start,
                end = start.plusSeconds(1),
                count = delta.toLong(),
                clientRecordId = "stepsy-history-${day.date}-manual-$index-$minuteOfDay",
                clientRecordVersion = version,
                manual = true,
            )
        }
        return records
    }

}
