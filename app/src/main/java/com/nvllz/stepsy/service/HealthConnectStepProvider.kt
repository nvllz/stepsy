package com.nvllz.stepsy.service

import com.nvllz.stepsy.util.StepDayRange
import kotlinx.coroutines.CancellationException

internal sealed interface HealthConnectStepsResult {
    data class Success(val date: String, val steps: Int) : HealthConnectStepsResult
    data object PermissionRequired : HealthConnectStepsResult
    data object Unavailable : HealthConnectStepsResult
    data object UpdateRequired : HealthConnectStepsResult
    data class Failure(val error: Throwable) : HealthConnectStepsResult
}

/**
 * Resolves the selected logical day using Health Connect's aggregate API. The provider does not
 * fetch raw records, maintain deltas, or perform its own overlap/source-priority deduplication.
 */
internal class HealthConnectStepProvider(
    private val backend: HealthConnectBackend,
) {
    suspend fun readDailyTotal(date: String, range: StepDayRange): HealthConnectStepsResult {
        return try {
            when (backend.availability()) {
                HealthConnectAvailability.UNAVAILABLE -> return HealthConnectStepsResult.Unavailable
                HealthConnectAvailability.UPDATE_REQUIRED -> return HealthConnectStepsResult.UpdateRequired
                HealthConnectAvailability.AVAILABLE -> Unit
            }

            if (!backend.hasReadStepsPermission()) return HealthConnectStepsResult.PermissionRequired

            val total = backend.aggregateSteps(range.start, range.end)
            HealthConnectStepsResult.Success(date, total.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        } catch (securityException: SecurityException) {
            HealthConnectStepsResult.PermissionRequired
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            HealthConnectStepsResult.Failure(error)
        }
    }
}
