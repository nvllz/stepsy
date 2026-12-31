package com.nvllz.stepsy.service

import java.time.Instant

/** A single contiguous, timestamped group of sensor steps waiting to be written. */
internal data class HealthConnectSensorBatch(
    val date: String,
    val hour: Int,
    val start: Instant,
    val end: Instant,
    val count: Long,
    val clientRecordId: String,
    var clientRecordVersion: Long,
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
            )
        } else {
            val nextEnd = if (eventTime.isAfter(previous.start)) eventTime else previous.start.plusMillis(1)
            HealthConnectSensorBatch(
                date = previous.date,
                hour = previous.hour,
                start = previous.start,
                end = maxOf(previous.end, nextEnd),
                count = previous.count + delta.toLong(),
                clientRecordId = previous.clientRecordId,
                clientRecordVersion = previous.clientRecordVersion,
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
            HealthConnectSyncTrigger.ACTIVITY_IDLE -> writeEnabled && pendingSteps > 0L &&
                activityIdleWindowElapsed(activityStoppedAtMillis, nowMillis)
            HealthConnectSyncTrigger.STEP_THRESHOLD -> writeEnabled &&
                crossedStepThreshold(previousPendingSteps, pendingSteps)
        }
    }

    fun shouldDeferWhenCheckpointBusy(trigger: HealthConnectSyncTrigger): Boolean =
        trigger == HealthConnectSyncTrigger.ACTIVITY_IDLE ||
            trigger == HealthConnectSyncTrigger.STEP_THRESHOLD

    fun crossedStepThreshold(before: Long, after: Long): Boolean =
        before < UNSYNCED_STEP_THRESHOLD && after >= UNSYNCED_STEP_THRESHOLD

    fun activityIdleWindowElapsed(stoppedAtMillis: Long, nowMillis: Long): Boolean =
        stoppedAtMillis > 0L && nowMillis >= stoppedAtMillis &&
            nowMillis - stoppedAtMillis >= ACTIVITY_IDLE_DELAY_MS

    /** Keep sensor steps captured after a read began visible on top of that read's checkpoint. */
    fun totalAtCheckpoint(aggregateSteps: Int, liveAtRequest: Int, liveNow: Int): Int =
        totalFromAggregateAndLiveDelta(aggregateSteps, liveNow - liveAtRequest)

    fun totalFromAggregateAndLiveDelta(aggregateSteps: Int, liveStepsSinceRequest: Int): Int =
        (aggregateSteps.coerceAtLeast(0).toLong() + liveStepsSinceRequest.coerceAtLeast(0).toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

    fun clampIntervalMinutes(value: Int): Int =
        value.coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)
}
