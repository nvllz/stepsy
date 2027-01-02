package com.nvllz.stepsy.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class StepDayRangeResolverTest {
    private val zone = ZoneId.of("Europe/Berlin")


    @Test
    fun historicalDateUsesAReferenceWindowNearThatDate() {
        val logicalDate = LocalDate.parse("2023-12-31")
        val reference = StepDayRangeResolver.referenceTimeForDate(logicalDate.toString(), zone)

        assertEquals(
            logicalDate.plusDays(2).atTime(12, 0).atZone(zone).toInstant(),
            Instant.ofEpochMilli(reference),
        )

        val range = resolve(logicalDate, dayStart = LocalTime.of(4, 0))
        assertEquals(logicalDate.atTime(4, 0).atZone(zone).toInstant(), range.start)
        assertEquals(logicalDate.plusDays(1).atTime(4, 0).atZone(zone).toInstant(), range.end)
    }

    @Test
    fun localDayRangeIsTwentyThreeHoursAcrossSpringDstTransition() {
        val range = resolve(LocalDate.parse("2026-03-29"))

        assertEquals(23L, (range.end.epochSecond - range.start.epochSecond) / 3_600L)
    }

    @Test
    fun localDayRangeIsTwentyFiveHoursAcrossAutumnDstTransition() {
        val range = resolve(LocalDate.parse("2026-10-25"))

        assertEquals(25L, (range.end.epochSecond - range.start.epochSecond) / 3_600L)
    }

    @Test
    fun customLogicalDayBoundaryIsRespected() {
        val logicalDate = LocalDate.parse("2026-06-15")
        val start = logicalDate.atTime(4, 0).atZone(zone).toInstant()
        val end = logicalDate.plusDays(1).atTime(4, 0).atZone(zone).toInstant()
        val range = resolve(logicalDate, dayStart = LocalTime.of(4, 0))

        assertEquals(start, range.start)
        assertEquals(end, range.end)
    }

    @Test
    fun localDayBoundariesFollowTheCurrentDeviceTimezone() {
        val currentZone = ZoneId.of("America/Los_Angeles")
        val logicalDate = LocalDate.parse("2026-12-30")
        val range = resolve(logicalDate, zone = currentZone)

        assertEquals(logicalDate.atStartOfDay(currentZone).toInstant(), range.start)
        assertEquals(logicalDate.plusDays(1).atStartOfDay(currentZone).toInstant(), range.end)
    }

    private fun resolve(
        date: LocalDate,
        dayStart: LocalTime = LocalTime.MIDNIGHT,
        zone: ZoneId = this.zone,
    ): StepDayRange {
        fun labelAt(epochMillis: Long): String {
            val localDateTime = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime()
            val labelDate = if (localDateTime.toLocalTime() < dayStart) {
                localDateTime.toLocalDate().minusDays(1)
            } else {
                localDateTime.toLocalDate()
            }
            return labelDate.toString()
        }

        fun nextBoundary(epochMillis: Long): Long {
            val localDate = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
            val todayBoundary = localDate.atTime(dayStart).atZone(zone).toInstant().toEpochMilli()
            val nextDate = if (todayBoundary > epochMillis) localDate else localDate.plusDays(1)
            return nextDate.atTime(dayStart).atZone(zone).toInstant().toEpochMilli()
        }

        val reference = StepDayRangeResolver.referenceTimeForDate(date.toString(), zone)
        return StepDayRangeResolver.resolve(
            date = date.toString(),
            referenceTimeMillis = reference,
            labelAt = ::labelAt,
            nextLabelChangeAt = ::nextBoundary,
        )
    }
}
