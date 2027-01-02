package com.nvllz.stepsy.util

import org.junit.Assert.assertEquals
import org.junit.Test

class StepDataSourceTest {
    @Test
    fun healthConnectPreferenceDefaultsToBuiltInSensorWhenDisabled() {
        assertEquals(
            StepDataSource.BUILT_IN_SENSOR,
            StepDataSource.active(enabled = false, selected = StepDataSource.HEALTH_CONNECT),
        )
    }

    @Test
    fun selectedProviderIsTheOnlySourceOfTheDisplayedTotal() {
        assertEquals(
            3_000,
            dailyStepsForSource(StepDataSource.BUILT_IN_SENSOR, 3_000, 3_400),
        )
        assertEquals(
            3_400,
            dailyStepsForSource(StepDataSource.HEALTH_CONNECT, 3_000, 3_400),
        )
    }

    @Test
    fun aMissingSourceCacheIsZeroRatherThanTheOtherProvidersTotal() {
        assertEquals(
            0,
            dailyStepsForSource(StepDataSource.HEALTH_CONNECT, 5_000, 0),
        )
        assertEquals(
            0,
            dailyStepsForSource(StepDataSource.BUILT_IN_SENSOR, 0, 5_000),
        )
    }
    @Test
    fun restoresTheBuiltInSensorCacheForTheCurrentDay() {
        assertEquals(2_700, restoreBuiltInSensorDailyTotal(
            today = "2026-12-30",
            cachedDate = "2026-12-30",
            cachedSteps = 2_700,
            selectedSource = StepDataSource.HEALTH_CONNECT,
            appTotalDate = "2026-12-30",
            appTotalSteps = 3_400,
        ))
    }

    @Test
    fun neverMigratesAHealthConnectApplicationTotalIntoTheSensorCache() {
        assertEquals(0, restoreBuiltInSensorDailyTotal(
            today = "2026-12-30",
            cachedDate = "",
            cachedSteps = 0,
            selectedSource = StepDataSource.HEALTH_CONNECT,
            appTotalDate = "2026-12-30",
            appTotalSteps = 3_400,
        ))
    }

    @Test
    fun migratesAnExistingSensorTotalForUsersUpgradingFromTheOldVersion() {
        assertEquals(3_000, restoreBuiltInSensorDailyTotal(
            today = "2026-12-30",
            cachedDate = "",
            cachedSteps = 0,
            selectedSource = StepDataSource.BUILT_IN_SENSOR,
            appTotalDate = "2026-12-30",
            appTotalSteps = 3_000,
        ))
    }

    @Test
    fun doesNotReuseThePreviousLogicalDaySensorTotalAfterMidnight() {
        assertEquals(0, restoreBuiltInSensorDailyTotal(
            today = "2026-12-31",
            cachedDate = "2026-12-30",
            cachedSteps = 3_000,
            selectedSource = StepDataSource.BUILT_IN_SENSOR,
            appTotalDate = "2026-12-30",
            appTotalSteps = 3_000,
        ))
    }

    @Test
    fun keepsExistingSensorStepsWhenHealthConnectInitiallyReturnsZero() {
        assertEquals(4_250, mergeHealthConnectAndBuiltInSteps(0, 4_250))
    }

    @Test
    fun usesHealthConnectWhenItsDeduplicatedAggregateIsHigher() {
        assertEquals(6_100, mergeHealthConnectAndBuiltInSteps(6_100, 4_250))
    }

    @Test
    fun neverProducesNegativeMergedSteps() {
        assertEquals(0, mergeHealthConnectAndBuiltInSteps(-10, -20))
    }

}
