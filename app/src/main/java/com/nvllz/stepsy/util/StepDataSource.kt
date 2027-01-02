package com.nvllz.stepsy.util

/** The active source for Stepsy's current-day step total. */
enum class StepDataSource(val key: String) {
    BUILT_IN_SENSOR("built_in_sensor"),
    HEALTH_CONNECT("health_connect");

    companion object {
        fun fromKey(key: String?): StepDataSource =
            entries.firstOrNull { it.key == key } ?: BUILT_IN_SENSOR

        /** Opt-out always resolves to the original sensor, regardless of the remembered choice. */
        fun active(enabled: Boolean, selected: StepDataSource): StepDataSource =
            if (enabled) selected else BUILT_IN_SENSOR
    }
}

/** Selects one authoritative daily total; provider totals are never combined. */
internal fun dailyStepsForSource(
    source: StepDataSource,
    builtInSensorSteps: Int,
    healthConnectSteps: Int,
): Int = when (source) {
    StepDataSource.BUILT_IN_SENSOR -> builtInSensorSteps.coerceAtLeast(0)
    StepDataSource.HEALTH_CONNECT -> healthConnectSteps.coerceAtLeast(0)
}


/**
 * Restores the separately cached built-in sensor total. Only migrate the legacy application total
 * when the persisted provider preference is still the sensor; after a Health Connect session the
 * application total may be an aggregate and must never be mistaken for sensor steps.
 */
internal fun restoreBuiltInSensorDailyTotal(
    today: String,
    cachedDate: String,
    cachedSteps: Int,
    selectedSource: StepDataSource,
    appTotalDate: String,
    appTotalSteps: Int,
): Int = when {
    cachedDate == today -> cachedSteps.coerceAtLeast(0)
    selectedSource == StepDataSource.BUILT_IN_SENSOR && appTotalDate == today ->
        appTotalSteps.coerceAtLeast(0)
    else -> 0
}


/**
 * Preserve the already-counted local sensor total when Health Connect reading is enabled.
 * Health Connect may initially return zero while device data is still syncing; using the greater
 * value prevents the source switch from resetting today's visible count.
 */
internal fun mergeHealthConnectAndBuiltInSteps(
    healthConnectSteps: Int,
    builtInSensorSteps: Int,
): Int = maxOf(healthConnectSteps.coerceAtLeast(0), builtInSensorSteps.coerceAtLeast(0))
