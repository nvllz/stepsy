package com.nvllz.stepsy.service

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectSyncPolicyTest {
    @Test
    fun defaultIntervalIsFifteenMinutesAndCustomValuesAreClampedToValidRange() {
        assertEquals(15, HealthConnectSyncPolicy.RECOMMENDED_INTERVAL_MINUTES)
        assertEquals(1, HealthConnectSyncPolicy.clampIntervalMinutes(-10))
        assertEquals(37, HealthConnectSyncPolicy.clampIntervalMinutes(37))
        assertEquals(1_440, HealthConnectSyncPolicy.clampIntervalMinutes(2_000))
    }

    @Test
    fun automaticSyncUsesOnlyAppOpenIntervalIdleAndStepThresholdTriggers() {
        assertEquals(
            setOf(
                HealthConnectSyncTrigger.APP_OPEN,
                HealthConnectSyncTrigger.INTERVAL,
                HealthConnectSyncTrigger.ACTIVITY_IDLE,
                HealthConnectSyncTrigger.STEP_THRESHOLD,
            ),
            HealthConnectSyncTrigger.values().toSet(),
        )
        assertTrue(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.APP_OPEN,
                readEnabled = true,
                writeEnabled = false,
            ),
        )
        assertTrue(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.INTERVAL,
                readEnabled = false,
                writeEnabled = true,
            ),
        )
        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.APP_OPEN,
                readEnabled = false,
                writeEnabled = false,
            ),
        )
    }

    @Test
    fun onlyActivityIdleAndStepThresholdTriggersAreDeferredWhileBusy() {
        assertFalse(HealthConnectSyncPolicy.shouldDeferWhenCheckpointBusy(HealthConnectSyncTrigger.APP_OPEN))
        assertFalse(HealthConnectSyncPolicy.shouldDeferWhenCheckpointBusy(HealthConnectSyncTrigger.INTERVAL))
        assertTrue(HealthConnectSyncPolicy.shouldDeferWhenCheckpointBusy(HealthConnectSyncTrigger.ACTIVITY_IDLE))
        assertTrue(HealthConnectSyncPolicy.shouldDeferWhenCheckpointBusy(HealthConnectSyncTrigger.STEP_THRESHOLD))
    }

    @Test
    fun activityStopWaitsForNinetySecondsWithoutFurtherActivity() {
        val stoppedAt = 1_000_000L
        assertFalse(
            HealthConnectSyncPolicy.activityIdleWindowElapsed(
                stoppedAt,
                stoppedAt + HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS - 1,
            ),
        )
        assertTrue(
            HealthConnectSyncPolicy.activityIdleWindowElapsed(
                stoppedAt,
                stoppedAt + HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS,
            ),
        )
        assertFalse(HealthConnectSyncPolicy.activityIdleWindowElapsed(0L, stoppedAt + 500_000L))
    }

    @Test
    fun thresholdTriggersAtFiveHundredUnsyncedStepsNotBefore() {
        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.STEP_THRESHOLD,
                readEnabled = false,
                writeEnabled = true,
                previousPendingSteps = 498L,
                pendingSteps = 499L,
            ),
        )
        assertTrue(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.STEP_THRESHOLD,
                readEnabled = false,
                writeEnabled = true,
                previousPendingSteps = 499L,
                pendingSteps = 500L,
            ),
        )
        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.STEP_THRESHOLD,
                readEnabled = false,
                writeEnabled = false,
                previousPendingSteps = 499L,
                pendingSteps = 500L,
            ),
        )
    }

    @Test
    fun activityIdleSyncRequiresWritingPendingStepsAndTheFullNinetySecondQuietWindow() {
        val stoppedAt = 2_000_000L
        val readyAt = stoppedAt + HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS

        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.ACTIVITY_IDLE,
                readEnabled = true,
                writeEnabled = false,
                pendingSteps = 700L,
                activityStoppedAtMillis = stoppedAt,
                nowMillis = readyAt,
            ),
        )
        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.ACTIVITY_IDLE,
                readEnabled = true,
                writeEnabled = true,
                pendingSteps = 0L,
                activityStoppedAtMillis = stoppedAt,
                nowMillis = readyAt,
            ),
        )
        assertFalse(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.ACTIVITY_IDLE,
                readEnabled = false,
                writeEnabled = true,
                pendingSteps = 200L,
                activityStoppedAtMillis = stoppedAt,
                nowMillis = readyAt - 1L,
            ),
        )
        assertTrue(
            HealthConnectSyncPolicy.shouldSync(
                HealthConnectSyncTrigger.ACTIVITY_IDLE,
                readEnabled = false,
                writeEnabled = true,
                pendingSteps = 200L,
                activityStoppedAtMillis = stoppedAt,
                nowMillis = readyAt,
            ),
        )
    }

    @Test
    fun batchesMergeSensorEventsAndPreserveTheFirstAndLastTimestamps() {
        val firstTime = Instant.parse("2026-12-31T12:01:00Z")
        val lastTime = Instant.parse("2026-12-31T12:09:00Z")
        val first = HealthConnectSyncPolicy.append(
            current = null,
            date = "2026-12-31",
            hour = 12,
            eventTime = firstTime,
            delta = 230,
            clientRecordId = "batch-1",
            clientRecordVersion = 1L,
        )
        val second = HealthConnectSyncPolicy.append(
            current = first.active,
            date = "2026-12-31",
            hour = 12,
            eventTime = lastTime,
            delta = 270,
            clientRecordId = "unused-new-id",
            clientRecordVersion = 2L,
        )

        assertNull(second.sealed)
        assertEquals(firstTime, second.active.start)
        assertEquals(lastTime, second.active.end)
        assertEquals(500L, second.active.count)
        assertEquals("batch-1", second.active.clientRecordId)
    }

    @Test
    fun hourBoundarySealsOldIntervalAndStartsANewIndependentInterval() {
        val beforeBoundary = Instant.parse("2026-12-31T12:59:40Z")
        val afterBoundary = Instant.parse("2026-12-31T13:00:20Z")
        val first = HealthConnectSyncPolicy.append(
            current = null,
            date = "2026-12-31",
            hour = 12,
            eventTime = beforeBoundary,
            delta = 100,
            clientRecordId = "batch-12",
            clientRecordVersion = 1L,
        )
        val next = HealthConnectSyncPolicy.append(
            current = first.active,
            date = "2026-12-31",
            hour = 13,
            eventTime = afterBoundary,
            delta = 40,
            clientRecordId = "batch-13",
            clientRecordVersion = 1L,
        )

        assertNotNull(next.sealed)
        val sealed = next.sealed!!
        assertEquals(100L, sealed.count)
        assertEquals(beforeBoundary, sealed.start)
        assertEquals(12, sealed.hour)
        assertEquals(40L, next.active.count)
        assertEquals(afterBoundary, next.active.start)
        assertEquals(13, next.active.hour)
    }

    @Test
    fun stepsArrivingAfterSnapshotStayInANewBatchAndAreAddedToTheLiveCheckpoint() {
        val firstTime = Instant.parse("2026-12-31T12:01:00Z")
        val afterSnapshot = Instant.parse("2026-12-31T12:02:00Z")
        val beforeUpload = HealthConnectSyncPolicy.append(
            current = null,
            date = "2026-12-31",
            hour = 12,
            eventTime = firstTime,
            delta = 300,
            clientRecordId = "in-flight-batch",
            clientRecordVersion = 1L,
        )
        val sealedForUpload = beforeUpload.active
        val whileUploadRuns = HealthConnectSyncPolicy.append(
            current = null,
            date = "2026-12-31",
            hour = 12,
            eventTime = afterSnapshot,
            delta = 25,
            clientRecordId = "next-batch",
            clientRecordVersion = 1L,
        )

        assertEquals(300L, sealedForUpload.count)
        assertEquals(firstTime, sealedForUpload.start)
        assertEquals(25L, whileUploadRuns.active.count)
        assertEquals(afterSnapshot, whileUploadRuns.active.start)
        assertEquals(1_025, HealthConnectSyncPolicy.totalAtCheckpoint(1_000, 700, 725))
    }
}
