package com.nvllz.stepsy.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectSyncModeTest {
    @Test
    fun recommendedModeReadsAndWrites() {
        assertTrue(HealthConnectSyncMode.READ_AND_WRITE.readsAggregates)
        assertTrue(HealthConnectSyncMode.READ_AND_WRITE.writesSteps)
    }

    @Test
    fun advancedReadOnlyAndWriteOnlyModesAreIndependent() {
        assertTrue(HealthConnectSyncMode.READ_ONLY.readsAggregates)
        assertFalse(HealthConnectSyncMode.READ_ONLY.writesSteps)
        assertFalse(HealthConnectSyncMode.WRITE_ONLY.readsAggregates)
        assertTrue(HealthConnectSyncMode.WRITE_ONLY.writesSteps)
    }

    @Test
    fun historicalSyncFollowsReadAndWriteMode() {
        val both = HealthConnectHistorySyncPlan.forMode(HealthConnectSyncMode.READ_AND_WRITE)
        assertTrue(both.readHealthConnectHistory)
        assertTrue(both.uploadLocalStepsHistory)
        assertTrue(both.requiresReadStepsPermission)
        assertTrue(both.requiresWriteStepsPermission)
        assertTrue(both.requiresHistoryPermission)

        val readOnly = HealthConnectHistorySyncPlan.forMode(HealthConnectSyncMode.READ_ONLY)
        assertTrue(readOnly.readHealthConnectHistory)
        assertFalse(readOnly.uploadLocalStepsHistory)
        assertTrue(readOnly.requiresReadStepsPermission)
        assertFalse(readOnly.requiresWriteStepsPermission)
        assertTrue(readOnly.requiresHistoryPermission)

        val writeOnly = HealthConnectHistorySyncPlan.forMode(HealthConnectSyncMode.WRITE_ONLY)
        assertFalse(writeOnly.readHealthConnectHistory)
        assertTrue(writeOnly.uploadLocalStepsHistory)
        // Write-only does not read other apps' data; Health Connect handles aggregation.
        assertFalse(writeOnly.requiresReadStepsPermission)
        assertTrue(writeOnly.requiresWriteStepsPermission)
        assertTrue(writeOnly.requiresHistoryPermission)
    }

    @Test
    fun unknownStoredModeFallsBackToRecommendedReadAndWrite() {
        assertTrue(HealthConnectSyncMode.fromKey(null).readsAggregates)
        assertTrue(HealthConnectSyncMode.fromKey("not-a-mode").writesSteps)
    }
}
