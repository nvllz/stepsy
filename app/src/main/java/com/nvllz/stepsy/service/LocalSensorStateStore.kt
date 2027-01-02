package com.nvllz.stepsy.service

import android.content.Context
import android.util.Log
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.Database

/** A snapshot of Stepsy's own sensor total, kept separate from Health Connect aggregates. */
internal data class LocalSensorState(
    val date: String,
    val steps: Int,
)

/** Restores and persists Stepsy-owned sensor state without importing Health Connect totals. */
internal class LocalSensorStateStore(
    private val context: Context,
    private val writeIntervalMillis: () -> Long,
) {
    private var lastCacheWriteTime = 0L

    /**
     * Restore only original Stepsy sensor data. If a day is known to contain an imported Health
     * Connect aggregate and has no separate local row/cache, return a zero live baseline without
     * copying the imported aggregate into the local history.
     */
    fun restoreLocalSensorState(date: String): LocalSensorState {
        if (AppPreferences.builtInSensorDate == date) {
            return LocalSensorState(date, AppPreferences.builtInSensorSteps)
        }

        val database = Database.getInstance(context)
        val local = runCatching { database.loadLocalSensorStepsForDate(date) }
            .onFailure { Log.w(TAG, "Could not restore Stepsy's local sensor total for $date", it) }
            .getOrNull()
        val hasStoredLocalHistory = runCatching { database.hasLocalSensorHistoryForDate(date) }
            .onFailure { Log.w(TAG, "Could not inspect local history presence for $date", it) }
            .getOrDefault(true)
        val isImportedDate = runCatching { database.hasHealthConnectReadDate(date) }
            .onFailure { Log.w(TAG, "Could not inspect Health Connect provenance for $date", it) }
            .getOrDefault(true)

        // Older versions may have the current local total in preferences before a daily History
        // row has been committed. Reuse it only when no local row exists and this date was never
        // marked as a Health Connect import; never turn an imported aggregate into sensor data.
        val steps = when {
            local == null -> 0
            local > 0 || hasStoredLocalHistory || isImportedDate -> local
            HealthConnectSyncPolicy.mayUseDisplayedTotalAsLocalFallback(
                appDateMatches = AppPreferences.date == date,
                healthConnectReadEnabled = AppPreferences.healthConnectReadEnabled,
                healthConnectCheckpointDateMatches = AppPreferences.healthConnectDate == date,
            ) -> AppPreferences.steps.coerceAtLeast(0)
            else -> local
        }

        if (local != null) {
            persistLocalSensorCache(LocalSensorState(date, steps), force = true)
        }
        return LocalSensorState(date, steps)
    }

    fun persistLocalSensorCache(state: LocalSensorState, force: Boolean) {
        if (state.date.isEmpty()) return
        val now = System.currentTimeMillis()
        if (force || now - lastCacheWriteTime >= writeIntervalMillis()) {
            AppPreferences.builtInSensorDate = state.date
            AppPreferences.builtInSensorSteps = state.steps.coerceAtLeast(0)
            lastCacheWriteTime = now
        }
    }

    private companion object {
        const val TAG = "MotionService"
    }
}
