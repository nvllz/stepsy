package com.nvllz.stepsy.service

import java.time.Instant

/** Narrow backend contract used by the provider so permission/query behavior can be unit tested. */
internal interface HealthConnectBackend {
    fun availability(): HealthConnectAvailability
    suspend fun hasReadStepsPermission(): Boolean
    suspend fun aggregateSteps(start: Instant, end: Instant): Long
}
