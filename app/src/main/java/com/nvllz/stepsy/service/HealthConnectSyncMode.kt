package com.nvllz.stepsy.service

/** Data direction selected when the optional Health Connect integration is enabled. */
internal enum class HealthConnectSyncMode(
    val readsAggregates: Boolean,
    val writesSteps: Boolean,
    val key: String,
) {
    READ_AND_WRITE(true, true, "read_write"),
    READ_ONLY(true, false, "read_only"),
    WRITE_ONLY(false, true, "write_only");

    companion object {
        fun fromKey(key: String?): HealthConnectSyncMode =
            entries.firstOrNull { it.key == key } ?: READ_AND_WRITE
    }
}


/** Direction-aware work performed by the one-time historical sync action. */
internal data class HealthConnectHistorySyncPlan(
    val readHealthConnectHistory: Boolean,
    val uploadLocalStepsHistory: Boolean,
    val requiresReadStepsPermission: Boolean,
    val requiresWriteStepsPermission: Boolean,
    val requiresHistoryPermission: Boolean = true,
) {
    companion object {
        fun forMode(mode: HealthConnectSyncMode): HealthConnectHistorySyncPlan =
            HealthConnectHistorySyncPlan(
                readHealthConnectHistory = mode.readsAggregates,
                uploadLocalStepsHistory = mode.writesSteps,
                // Only aggregate-reading modes require READ_STEPS. Uploading Stepsy records
                // requires WRITE_STEPS and must not be blocked by missing read access.
                requiresReadStepsPermission = mode.readsAggregates,
                requiresWriteStepsPermission = mode.writesSteps,
            )
    }
}
