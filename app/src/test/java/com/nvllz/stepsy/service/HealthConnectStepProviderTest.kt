package com.nvllz.stepsy.service

import com.nvllz.stepsy.util.StepDayRange
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectStepProviderTest {
    private val range = StepDayRange(
        start = Instant.parse("2026-12-30T00:00:00Z"),
        end = Instant.parse("2026-12-31T00:00:00Z"),
    )

    @Test
    fun aggregatesGrantedStepDataAsOneAuthoritativeTotal() = runBlocking {
        val backend = FakeBackend(aggregate = 3_456L)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.Success("2026-12-30", 3_456), result)
        assertEquals(1, backend.aggregateCalls)
    }

    @Test
    fun zeroAggregateIsAValidDailyTotal() = runBlocking {
        val backend = FakeBackend(aggregate = 0L)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.Success("2026-12-30", 0), result)
        assertEquals(1, backend.aggregateCalls)
    }

    @Test
    fun missingPermissionDoesNotQueryHealthConnect() = runBlocking {
        val backend = FakeBackend(permissionGranted = false)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.PermissionRequired, result)
        assertEquals(0, backend.aggregateCalls)
    }

    @Test
    fun unavailableProviderDoesNotQueryHealthConnect() = runBlocking {
        val backend = FakeBackend(availability = HealthConnectAvailability.UNAVAILABLE)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.Unavailable, result)
        assertEquals(0, backend.aggregateCalls)
    }

    @Test
    fun providerUpdateIsReportedSeparately() = runBlocking {
        val backend = FakeBackend(availability = HealthConnectAvailability.UPDATE_REQUIRED)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.UpdateRequired, result)
        assertEquals(0, backend.aggregateCalls)
    }

    @Test
    fun aggregationFailureIsReturnedInsteadOfCrashing() = runBlocking {
        val failure = IllegalStateException("provider unavailable")
        val backend = FakeBackend(aggregateFailure = failure)
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertTrue(result is HealthConnectStepsResult.Failure)
        assertEquals(failure, (result as HealthConnectStepsResult.Failure).error)
    }

    @Test
    fun securityExceptionIsTreatedAsPermissionRevocation() = runBlocking {
        val backend = FakeBackend(aggregateFailure = SecurityException("permission revoked"))
        val result = HealthConnectStepProvider(backend).readDailyTotal("2026-12-30", range)

        assertEquals(HealthConnectStepsResult.PermissionRequired, result)
    }

    private class FakeBackend(
        private val availability: HealthConnectAvailability = HealthConnectAvailability.AVAILABLE,
        private val permissionGranted: Boolean = true,
        private val aggregate: Long = 0L,
        private val aggregateFailure: Exception? = null,
    ) : HealthConnectBackend {
        var aggregateCalls = 0
            private set

        override fun availability() = availability
        override suspend fun hasReadStepsPermission() = permissionGranted

        override suspend fun aggregateSteps(start: Instant, end: Instant): Long {
            aggregateCalls++
            aggregateFailure?.let { throw it }
            assertTrue(start < end)
            return aggregate
        }
    }
}
