package com.nvllz.stepsy.service

import com.nvllz.stepsy.util.AppPreferences

/** Handles the service intents that configure or explicitly trigger Health Connect sync. */
internal class HealthConnectServiceHandler(
    private val coordinator: () -> HealthConnectSyncCoordinator?,
    private val refreshCachedSettings: () -> Unit,
    private val localSensorState: () -> LocalSensorState,
    private val onSettingsChanged: () -> Unit,
) {
    /** Returns true when [action] was a Health Connect service action and has been handled. */
    fun handle(action: String?): Boolean = when (action) {
        MotionService.ACTION_HEALTH_CONNECT_SETTINGS_CHANGED -> {
            refreshCachedSettings()
            val state = localSensorState()
            coordinator()?.configure(
                syncEnabled = AppPreferences.healthConnectEnabled,
                mode = AppPreferences.healthConnectSyncMode,
                intervalMinutes = AppPreferences.healthConnectSyncIntervalMinutes,
                localDate = state.date,
                localSensorSteps = state.steps,
                syncNow = true,
            )
            onSettingsChanged()
            true
        }

        MotionService.ACTION_HEALTH_CONNECT_INTERVAL_CHANGED -> {
            refreshCachedSettings()
            val state = localSensorState()
            coordinator()?.configure(
                syncEnabled = AppPreferences.healthConnectEnabled,
                mode = AppPreferences.healthConnectSyncMode,
                intervalMinutes = AppPreferences.healthConnectSyncIntervalMinutes,
                localDate = state.date,
                localSensorSteps = state.steps,
                syncNow = false,
            )
            true
        }

        MotionService.ACTION_FLUSH_HEALTH_CONNECT -> {
            coordinator()?.requestSyncNow(HealthConnectSyncTrigger.APP_OPEN)
            true
        }

        else -> false
    }
}
