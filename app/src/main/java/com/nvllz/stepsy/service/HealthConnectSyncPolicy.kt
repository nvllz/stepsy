package com.nvllz.stepsy.service

import java.time.Instant
import java.time.Duration

/** A single contiguous, timestamped group of sensor steps waiting to be written. */
internal data class HealthConnectSensorBatch(
    val date: String,
    val hour: Int,
    val start: Instant,
    val end: Instant,
    val count: Long,
    val clientRecordId: String,
    var clientRecordVersion: Long,
    val manual: Boolean = false,
)

internal data class HealthConnectBatchAppendResult(
    val sealed: HealthConnectSensorBatch?,
    val active: HealthConnectSensorBatch,
)

/** Only supported automatic triggers. Deliberately no app-close trigger. */
internal enum class HealthConnectSyncTrigger {
    APP_OPEN,
    INTERVAL,
    ACTIVITY_IDLE,
    STEP_THRESHOLD,
    MANUAL_ADDITION,
}

/** Pure scheduling and batching rules shared by MotionService and unit tests. */
internal object HealthConnectSyncPolicy {
    const val RECOMMENDED_INTERVAL_MINUTES = 15
    const val MIN_INTERVAL_MINUTES = 1
    const val MAX_INTERVAL_MINUTES = 1_440
    const val ACTIVITY_IDLE_DELAY_MS = 90_000L
    const val UNSYNCED_STEP_THRESHOLD = 500L

    /**
     * Add a sensor delta to the current interval. A date/hour transition seals the previous
     * interval, and the next interval starts at the timestamp of its first sensor event.
     */
    fun append(
        current: HealthConnectSensorBatch?,
        date: String,
        hour: Int,
        eventTime: Instant,
        delta: Int,
        clientRecordId: String,
        clientRecordVersion: Long,
    ): HealthConnectBatchAppendResult {
        require(delta > 0) { "A sensor batch requires a positive step delta" }

        val sameBucket = current != null && current.date == date && current.hour == hour
        val sealed = if (current != null && !sameBucket) current else null
        val previous = current.takeIf { sameBucket }

        val active = if (previous == null) {
            HealthConnectSensorBatch(
                date = date,
                hour = hour,
                start = eventTime,
                end = eventTime.plusMillis(1),
                count = delta.toLong(),
                clientRecordId = clientRecordId,
                clientRecordVersion = clientRecordVersion,
                manual = false,
            )
        } else {
            val nextEnd = if (eventTime.isAfter(previous.start)) eventTime.plusMillis(1) else previous.start.plusMillis(1)
            HealthConnectSensorBatch(
                date = previous.date,
                hour = previous.hour,
                start = previous.start,
                end = maxOf(previous.end, nextEnd),
                count = previous.count + delta.toLong(),
                clientRecordId = previous.clientRecordId,
                clientRecordVersion = previous.clientRecordVersion,
                manual = previous.manual,
            )
        }
        return HealthConnectBatchAppendResult(sealed, active)
    }

    fun shouldSync(
        trigger: HealthConnectSyncTrigger,
        readEnabled: Boolean,
        writeEnabled: Boolean,
        pendingSteps: Long = 0L,
        previousPendingSteps: Long = 0L,
        activityStoppedAtMillis: Long = 0L,
        nowMillis: Long = 0L,
    ): Boolean {
        if (!readEnabled && !writeEnabled) return false
        return when (trigger) {
            HealthConnectSyncTrigger.APP_OPEN,
            HealthConnectSyncTrigger.INTERVAL -> true
            HealthConnectSyncTrigger.MANUAL_ADDITION -> writeEnabled
            HealthConnectSyncTrigger.ACTIVITY_IDLE -> writeEnabled && pendingSteps > 0L &&
                activityIdleWindowElapsed(activityStoppedAtMillis, nowMillis)
            HealthConnectSyncTrigger.STEP_THRESHOLD -> writeEnabled &&
                crossedStepThreshold(previousPendingSteps, pendingSteps)
        }
    }

    fun shouldDeferWhenCheckpointBusy(trigger: HealthConnectSyncTrigger): Boolean =
        trigger == HealthConnectSyncTrigger.ACTIVITY_IDLE ||
            trigger == HealthConnectSyncTrigger.STEP_THRESHOLD ||
            trigger == HealthConnectSyncTrigger.MANUAL_ADDITION

    fun crossedStepThreshold(before: Long, after: Long): Boolean =
        before < UNSYNCED_STEP_THRESHOLD && after >= UNSYNCED_STEP_THRESHOLD

    /** Local totals remain eligible after prior writes; only acknowledged local writes are subtracted. */
    fun remainingLocalSteps(localSteps: Int, handledSteps: Long, pendingSteps: Long): Long =
        (localSteps.toLong() - handledSteps.coerceAtLeast(0L) - pendingSteps.coerceAtLeast(0L))
            .coerceAtLeast(0L)

    /** Never bootstrap the local sensor cache from a displayed Health Connect checkpoint. */
    fun mayUseDisplayedTotalAsLocalFallback(
        appDateMatches: Boolean,
        healthConnectReadEnabled: Boolean,
        healthConnectCheckpointDateMatches: Boolean,
    ): Boolean = appDateMatches && !(healthConnectReadEnabled && healthConnectCheckpointDateMatches)

    fun shouldResumeHistoryAfterPermissionReturn(requested: Boolean, status: String): Boolean =
        requested && status == "permission_required"

    /** Half-open time intervals overlap only when each starts before the other ends. */
    fun intervalsOverlap(start: Instant, end: Instant, otherStart: Instant, otherEnd: Instant): Boolean =
        start.isBefore(otherEnd) && otherStart.isBefore(end)

    /** Only positive local manual additions can be represented as Health Connect step records. */
    fun isWritableManualAdjustment(delta: Int): Boolean = delta > 0

    /** Keep a manual record after the previous pending interval so Stepsy records never overlap. */
    fun manualInterval(timestamp: Instant, previousIntervalEnd: Instant?): Pair<Instant, Instant> {
        val requestedStart = timestamp.minusSeconds(1)
        val start = previousIntervalEnd?.takeIf { it.isAfter(requestedStart) } ?: requestedStart
        val end = if (timestamp.isAfter(start)) timestamp else start.plusMillis(1)
        return start to end
    }

    /** Create an initial/restart baseline strictly after handled and already-pending intervals. */
    fun baselineInterval(
        dayStart: Instant,
        lastHandledEnd: Instant?,
        lastPendingEnd: Instant?,
        now: Instant,
    ): Pair<Instant, Instant>? {
        val start = listOfNotNull(dayStart, lastHandledEnd, lastPendingEnd).maxOrNull() ?: dayStart
        return if (now.isAfter(start)) start to now else null
    }

    fun activityIdleWindowElapsed(stoppedAtMillis: Long, nowMillis: Long): Boolean =
        stoppedAtMillis > 0L && nowMillis >= stoppedAtMillis &&
            nowMillis - stoppedAtMillis >= ACTIVITY_IDLE_DELAY_MS

    /**
     * Health Connect is the fixed base at a successful read checkpoint. Keep steps that arrived
     * after the request began live on top; the next checkpoint reconciles any temporary overlap.
     */
    fun totalFromAggregateAndLiveDelta(aggregateSteps: Int, liveDelta: Int): Int =
        (aggregateSteps.toLong() + liveDelta.toLong())
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()

    fun clampIntervalMinutes(value: Int): Int =
        value.coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)
}
