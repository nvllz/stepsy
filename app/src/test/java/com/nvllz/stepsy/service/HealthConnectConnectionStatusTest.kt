package com.nvllz.stepsy.service

import org.junit.Assert.assertEquals
import org.junit.Test

class HealthConnectConnectionStatusTest {
    @Test
    fun grantedPermissionMeansConnected() {
        assertEquals(
            HealthConnectConnectionStatus.CONNECTED,
            resolveHealthConnectConnectionStatus(HealthConnectAvailability.AVAILABLE, true, true),
        )
    }

    @Test
    fun neverGrantedPermissionMeansPermissionRequired() {
        assertEquals(
            HealthConnectConnectionStatus.PERMISSION_REQUIRED,
            resolveHealthConnectConnectionStatus(HealthConnectAvailability.AVAILABLE, false, false),
        )
    }

    @Test
    fun previouslyGrantedButNowMissingPermissionMeansDisconnected() {
        assertEquals(
            HealthConnectConnectionStatus.DISCONNECTED,
            resolveHealthConnectConnectionStatus(HealthConnectAvailability.AVAILABLE, false, true),
        )
    }

    @Test
    fun unavailableProviderTakesPrecedenceOverPermissionState() {
        assertEquals(
            HealthConnectConnectionStatus.UNAVAILABLE,
            resolveHealthConnectConnectionStatus(HealthConnectAvailability.UNAVAILABLE, false, true),
        )
        assertEquals(
            HealthConnectConnectionStatus.UPDATE_REQUIRED,
            resolveHealthConnectConnectionStatus(HealthConnectAvailability.UPDATE_REQUIRED, false, false),
        )
    }
}
