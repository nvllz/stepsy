package com.nvllz.stepsy.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** An exclusive-end range for one Stepsy logical day. */
internal data class StepDayRange(val start: Instant, val end: Instant) {
    init {
        require(start < end) { "A step-day range must have a positive duration" }
    }
}

/**
 * Resolves the interval for a logical date by following Stepsy's own date-label transitions.
 * This keeps custom day-start times, pending day-start changes and DST transitions aligned with
 * the dates used by the database and goals.
 */
internal object StepDayRangeResolver {
    private const val LOOKBACK_HOURS = 72L

    /**
     * Places the resolver's bounded search window around the date being requested instead of
     * around the current time. This is important for historical records: a 72-hour lookback from
     * today cannot find a logical day from years ago.
     */
    fun referenceTimeForDate(date: String, zone: ZoneId): Long =
        LocalDate.parse(date)
            .plusDays(2)
            .atTime(LocalTime.NOON)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    private const val MAX_TRANSITIONS = 16

    fun resolve(
        date: String,
        referenceTimeMillis: Long,
        labelAt: (Long) -> String,
        nextLabelChangeAt: (Long) -> Long,
    ): StepDayRange {
        var cursor = referenceTimeMillis - LOOKBACK_HOURS * 60L * 60L * 1_000L
        var previousLabel = labelAt(cursor)
        var start: Long? = if (previousLabel == date) cursor else null

        repeat(MAX_TRANSITIONS) {
            val next = nextLabelChangeAt(cursor)
            check(next > cursor) { "Step-day boundary did not advance" }
            val nextLabel = labelAt(next)

            if (start == null && nextLabel == date) {
                start = next
            } else if (start != null && previousLabel == date && nextLabel != date) {
                val startMillis = start ?: error("Missing start boundary for Stepsy date $date")
                return StepDayRange(Instant.ofEpochMilli(startMillis), Instant.ofEpochMilli(next))
            }

            cursor = next
            previousLabel = nextLabel
        }

        throw IllegalStateException("Could not resolve the boundaries for Stepsy date $date")
    }
}
