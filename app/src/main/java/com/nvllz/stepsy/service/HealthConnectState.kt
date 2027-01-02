package com.nvllz.stepsy.service

internal enum class HealthConnectAvailability {
    AVAILABLE,
    UNAVAILABLE,
    UPDATE_REQUIRED,
}

internal enum class HealthConnectConnectionStatus {
    CONNECTED,
    PERMISSION_REQUIRED,
    DISCONNECTED,
    UNAVAILABLE,
    UPDATE_REQUIRED,
}

internal fun resolveHealthConnectConnectionStatus(
    availability: HealthConnectAvailability,
    permissionGranted: Boolean,
    wasConnected: Boolean,
): HealthConnectConnectionStatus = when (availability) {
    HealthConnectAvailability.UNAVAILABLE -> HealthConnectConnectionStatus.UNAVAILABLE
    HealthConnectAvailability.UPDATE_REQUIRED -> HealthConnectConnectionStatus.UPDATE_REQUIRED
    HealthConnectAvailability.AVAILABLE -> when {
        permissionGranted -> HealthConnectConnectionStatus.CONNECTED
        wasConnected -> HealthConnectConnectionStatus.DISCONNECTED
        else -> HealthConnectConnectionStatus.PERMISSION_REQUIRED
    }
}
