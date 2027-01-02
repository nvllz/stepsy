package com.nvllz.stepsy.util

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.Cursor.*
import android.util.Log
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import androidx.core.database.sqlite.transaction
import com.nvllz.stepsy.service.HealthConnectSensorBatch
import java.time.Instant

internal data class HealthConnectDayCache(val totalSteps: Int, val hourlySteps: IntArray)

internal data class HealthConnectHistoryDay(
    val date: String,
    val totalSteps: Int,
    val hourlySteps: IntArray,
    val adjustments: List<Pair<Int, Int>>,
)

internal class Database private constructor(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    private val changes = AtomicLong()
    internal val changeStamp: Long get() = changes.get()

    private fun touch(date: String?) {
        if (date == null || date < Util.todayDateString()) changes.incrementAndGet()
    }

    private fun querySingle(columns: Array<String>, selection: String? = null, selectionArgs: Array<String>? = null): Any? {
        val cursor = readableDatabase.query(HISTORY_TABLE, columns, selection, selectionArgs, null, null, null)
        if (!cursor.moveToFirst()) {
            cursor.close()
            return null
        }
        val result: Any? = when (cursor.getType(0)) {
            FIELD_TYPE_INTEGER -> cursor.getLong(0)
            FIELD_TYPE_FLOAT   -> cursor.getFloat(0)
            FIELD_TYPE_STRING  -> cursor.getString(0)
            FIELD_TYPE_NULL    -> null
            else               -> null
        }
        cursor.close()
        return result
    }

    internal val firstEntry: String?
        get() = querySingle(arrayOf("min(date)"), "date > ?", arrayOf("")) as? String

    internal val lastEntry: String?
        get() = querySingle(arrayOf("max(date)"), "date > ?", arrayOf("")) as? String

    /** Earliest/latest date in the independent Health Connect aggregate cache. */
    internal val firstHealthConnectEntry: String?
        get() = readableDatabase.rawQuery(
            "SELECT MIN(date) FROM $HEALTH_CONNECT_DAILY_TABLE", null,
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    internal val lastHealthConnectEntry: String?
        get() = readableDatabase.rawQuery(
            "SELECT MAX(date) FROM $HEALTH_CONNECT_DAILY_TABLE", null,
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    internal fun avgSteps(minDate: String, maxDate: String): Int {
        val result = querySingle(arrayOf("avg(stepsy)"), "date >= ? AND date <= ?", arrayOf(minDate, maxDate))
        return when (result) {
            is Long  -> result.toInt()
            is Float -> result.toInt()
            else     -> 0
        }
    }

    internal fun getSumSteps(minDate: String, maxDate: String): Int {
        val sql = """SELECT COALESCE(SUM(steps), 0) FROM (
            SELECT h.date AS date, COALESCE(l.steps, h.stepsy) AS steps
            FROM $HISTORY_TABLE h LEFT JOIN $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l ON l.date = h.date
            UNION ALL
            SELECT l.date AS date, l.steps AS steps FROM $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l
            WHERE NOT EXISTS (SELECT 1 FROM $HISTORY_TABLE h WHERE h.date = l.date)
        ) WHERE date >= ? AND date <= ?""".trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(minDate, maxDate)).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() else 0
        }
    }

    internal fun totalStepsExcluding(excludeDate: String): Long {
        val sql = """SELECT COALESCE(SUM(steps), 0) FROM (
            SELECT h.date AS date, COALESCE(l.steps, h.stepsy) AS steps
            FROM $HISTORY_TABLE h LEFT JOIN $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l ON l.date = h.date
            UNION ALL
            SELECT l.date AS date, l.steps AS steps FROM $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l
            WHERE NOT EXISTS (SELECT 1 FROM $HISTORY_TABLE h WHERE h.date = l.date)
        ) WHERE date <> ?""".trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(excludeDate)).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0).coerceAtLeast(0L) else 0L
        }
    }

    internal fun getEntries(minDate: String?, maxDate: String?): List<Entry> {
        val entries = mutableListOf<Entry>()
        val cursor = readableDatabase.rawQuery(
            """SELECT date, steps FROM (
                SELECT h.date AS date, COALESCE(l.steps, h.stepsy) AS steps
                FROM $HISTORY_TABLE h LEFT JOIN $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l ON l.date = h.date
                UNION ALL
                SELECT l.date AS date, l.steps AS steps FROM $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l
                WHERE NOT EXISTS (SELECT 1 FROM $HISTORY_TABLE h WHERE h.date = l.date)
            ) WHERE date >= ? AND date <= ? ORDER BY date ASC""".trimIndent(),
            arrayOf(minDate ?: "", maxDate ?: "9999-12-31"),
        )
        while (cursor.moveToNext()) {
            val dateStr = cursor.getString(0)
            entries.add(Entry(Util.dateStringToCalendarMillis(dateStr), dateStr, cursor.getInt(1)))
        }
        cursor.close()
        return entries
    }

    internal fun addEntry(date: String, steps: Int) {
        val values = ContentValues().apply {
            put("date", date)
            put("stepsy", steps)
        }
        if (writableDatabase.update(HISTORY_TABLE, values, "date = ?", arrayOf(date)) == 0) {
            writableDatabase.insertOrThrow(HISTORY_TABLE, null, values)
        }
        touch(date)
    }

    /**
     * Store only data originating in Stepsy. The separate table can replace values for dates
     * previously marked as Health Connect imports without mutating the old History row.
     * For ordinary local-only dates, mirror into History so existing backup/export paths remain
     * compatible with older app versions.
     */
    internal fun addLocalSensorEntry(date: String, steps: Int) {
        val db = writableDatabase
        val importedLegacyTotal = hasHealthConnectReadDate(date)
        db.transaction {
            val localValues = ContentValues().apply {
                put("date", date)
                put("steps", steps.coerceAtLeast(0))
            }
            insertWithOnConflict(
                HEALTH_CONNECT_LOCAL_HISTORY_TABLE,
                null,
                localValues,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            if (!importedLegacyTotal) {
                val historyValues = ContentValues().apply {
                    put("date", date)
                    put("stepsy", steps.coerceAtLeast(0))
                }
                insertWithOnConflict(HISTORY_TABLE, null, historyValues, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        touch(date)
    }

    internal fun loadDaySteps(minDate: String, beforeDate: String): List<Pair<String, Int>> {
        val rows = ArrayList<Pair<String, Int>>()
        readableDatabase.rawQuery(
            """SELECT date, steps FROM (
                SELECT h.date AS date, COALESCE(l.steps, h.stepsy) AS steps
                FROM $HISTORY_TABLE h LEFT JOIN $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l ON l.date = h.date
                UNION ALL
                SELECT l.date AS date, l.steps AS steps FROM $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l
                WHERE NOT EXISTS (SELECT 1 FROM $HISTORY_TABLE h WHERE h.date = l.date)
            ) WHERE date >= ? AND date < ? ORDER BY date ASC""".trimIndent(),
            arrayOf(minDate, beforeDate),
        ).use { c -> while (c.moveToNext()) rows.add(c.getString(0) to c.getInt(1)) }
        return rows
    }

    internal class DayPartRow(val date: String, val parts: IntArray)

    internal fun loadDayParts(minDate: String, maxDate: String): List<DayPartRow> {
        val per = SLOT_COUNT / 4
        val sums = (0..3).joinToString(", ") { "SUM(CASE WHEN slot / $per = $it THEN steps ELSE 0 END)" }
        val rows = ArrayList<DayPartRow>()
        readableDatabase.rawQuery(
            "SELECT date, $sums, SUM(steps) FROM $SLOTS_TABLE WHERE date >= ? AND date <= ? GROUP BY date ORDER BY date ASC",
            arrayOf(minDate, maxDate),
        ).use { c ->
            while (c.moveToNext()) rows.add(DayPartRow(c.getString(0), IntArray(5) { c.getInt(it + 1) }))
        }
        return rows
    }

    internal fun loadSlots(date: String): IntArray {
        val slots = IntArray(SLOT_COUNT)
        val cursor = readableDatabase.query(
            SLOTS_TABLE, arrayOf("slot", "steps"), "date = ?", arrayOf(date), null, null, null
        )
        while (cursor.moveToNext()) {
            val slot = cursor.getInt(0)
            if (slot in 0 until SLOT_COUNT) slots[slot] = cursor.getInt(1)
        }
        cursor.close()
        return slots
    }

    internal fun saveSlots(date: String, slots: IntArray, dirtyMask: Long) {
        writableDatabase.transaction {
            for (slot in 0 until SLOT_COUNT) {
                if ((dirtyMask and (1L shl slot)) == 0L) continue
                val steps = slots[slot]
                if (steps > 0) {
                    val values = ContentValues().apply {
                        put("date", date)
                        put("slot", slot)
                        put("steps", steps)
                    }
                    insertWithOnConflict(SLOTS_TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                } else {
                    delete(SLOTS_TABLE, "date = ? AND slot = ?", arrayOf(date, slot.toString()))
                }
            }
        }
        touch(date)
    }

    internal fun addAdjust(date: String, minute: Int, delta: Int) {
        val values = ContentValues().apply {
            put("date", date)
            put("minute", minute)
            put("delta", delta)
        }
        writableDatabase.insertOrThrow(ADJUST_TABLE, null, values)
        touch(date)
    }

    internal fun hasSlots(date: String): Boolean {
        val cursor = readableDatabase.rawQuery(
            "SELECT 1 FROM $SLOTS_TABLE WHERE date = ? LIMIT 1", arrayOf(date)
        )
        val exists = cursor.moveToFirst()
        cursor.close()
        return exists
    }

    internal fun firstHourlyDate(): String? {
        val cursor = readableDatabase.rawQuery(
            "SELECT MIN(date) FROM $SLOTS_TABLE", emptyArray()
        )
        val value = if (cursor.moveToFirst()) cursor.getString(0) else null
        cursor.close()
        return value
    }

    internal fun loadAdjust(date: String): List<Adjustment> {
        val adjustments = mutableListOf<Adjustment>()
        val cursor = readableDatabase.query(
            ADJUST_TABLE, arrayOf("minute", "delta"), "date = ?", arrayOf(date), null, null, "minute ASC, rowid ASC"
        )
        while (cursor.moveToNext()) {
            adjustments.add(Adjustment(cursor.getInt(0), cursor.getInt(1)))
        }
        cursor.close()
        return adjustments
    }

    /** Store Health Connect's own hourly aggregate separately from Stepsy's original sensor history. */
    internal fun saveHealthConnectDay(date: String, totalSteps: Int, hourlySteps: IntArray) {
        require(hourlySteps.size == SLOT_COUNT) { "Expected $SLOT_COUNT hourly values" }
        val db = writableDatabase
        db.transaction {
            val dailyValues = ContentValues().apply {
                put("date", date)
                put("steps", totalSteps.coerceAtLeast(0))
            }
            insertWithOnConflict(HEALTH_CONNECT_DAILY_TABLE, null, dailyValues, SQLiteDatabase.CONFLICT_REPLACE)
            delete(HEALTH_CONNECT_HOURLY_TABLE, "date = ?", arrayOf(date))
            for (hour in hourlySteps.indices) {
                val count = hourlySteps[hour].coerceAtLeast(0)
                if (count <= 0) continue
                val values = ContentValues().apply {
                    put("date", date)
                    put("hour", hour)
                    put("steps", count)
                }
                insertWithOnConflict(HEALTH_CONNECT_HOURLY_TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    /** Daily Health Connect aggregates in a range, kept separate from local History rows. */
    internal fun getHealthConnectEntries(minDate: String?, maxDate: String?): List<Entry> {
        val entries = mutableListOf<Entry>()
        readableDatabase.query(
            HEALTH_CONNECT_DAILY_TABLE, arrayOf("date", "steps"),
            "date >= ? AND date <= ?", arrayOf(minDate ?: "", maxDate ?: "9999-12-31"),
            null, null, "date ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val date = cursor.getString(0)
                entries += Entry(Util.dateStringToCalendarMillis(date), date, cursor.getInt(1))
            }
        }
        return entries
    }

    internal fun loadHealthConnectDay(date: String): HealthConnectDayCache? {
        var total: Int? = null
        readableDatabase.query(
            HEALTH_CONNECT_DAILY_TABLE, arrayOf("steps"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor -> if (cursor.moveToFirst()) total = cursor.getInt(0) }
        val dailyTotal = total ?: return null
        val hourly = IntArray(SLOT_COUNT)
        readableDatabase.query(
            HEALTH_CONNECT_HOURLY_TABLE, arrayOf("hour", "steps"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val hour = cursor.getInt(0)
                if (hour in hourly.indices) hourly[hour] = cursor.getInt(1)
            }
        }
        return HealthConnectDayCache(dailyTotal, hourly)
    }


    /** Store a pending timestamped sensor batch so closing or killing the process cannot lose it. */
    internal fun savePendingHealthConnectSensorBatch(batch: HealthConnectSensorBatch) {
        val values = ContentValues().apply {
            put("client_record_id", batch.clientRecordId)
            put("date", batch.date)
            put("hour", batch.hour)
            put("start_ms", batch.start.toEpochMilli())
            put("end_ms", batch.end.toEpochMilli())
            put("steps", batch.count)
            put("client_record_version", batch.clientRecordVersion)
            put("manual_entry", if (batch.manual) 1 else 0)
        }
        writableDatabase.insertWithOnConflict(
            HEALTH_CONNECT_PENDING_WRITES_TABLE,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** Pending batches are replayed in their original chronological order on service startup. */
    internal fun loadPendingHealthConnectSensorBatches(): List<HealthConnectSensorBatch> {
        val batches = mutableListOf<HealthConnectSensorBatch>()
        readableDatabase.query(
            HEALTH_CONNECT_PENDING_WRITES_TABLE,
            arrayOf("date", "hour", "start_ms", "end_ms", "steps", "client_record_id", "client_record_version", "manual_entry"),
            null, null, null, null, "start_ms ASC, rowid ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                batches.add(
                    HealthConnectSensorBatch(
                        date = cursor.getString(0),
                        hour = cursor.getInt(1),
                        start = Instant.ofEpochMilli(cursor.getLong(2)),
                        end = Instant.ofEpochMilli(cursor.getLong(3)),
                        count = cursor.getLong(4),
                        clientRecordId = cursor.getString(5),
                        clientRecordVersion = cursor.getLong(6),
                        manual = cursor.getInt(7) != 0,
                    ),
                )
            }
        }
        return batches
    }

    internal fun deletePendingHealthConnectSensorBatch(clientRecordId: String) {
        writableDatabase.delete(
            HEALTH_CONNECT_PENDING_WRITES_TABLE,
            "client_record_id = ?",
            arrayOf(clientRecordId),
        )
    }

    /**
     * Returns only a Stepsy-originated local total for a date. A null result means the legacy
     * History row is known to have been imported from Health Connect and no separate local total
     * exists yet; callers must not reinterpret that imported aggregate as sensor data.
     */
    internal fun loadLocalSensorStepsForDate(date: String): Int? {
        readableDatabase.query(
            HEALTH_CONNECT_LOCAL_HISTORY_TABLE, arrayOf("steps"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getInt(0).coerceAtLeast(0)
        }
        if (hasHealthConnectReadDate(date)) return null
        readableDatabase.query(
            HISTORY_TABLE, arrayOf("stepsy"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getInt(0).coerceAtLeast(0)
        }
        // No local history row is a known zero, not an unknown imported total.
        return 0
    }

    /** Distinguishes an explicitly stored local zero from a date with no local history row yet. */
    internal fun hasLocalSensorHistoryForDate(date: String): Boolean {
        readableDatabase.query(
            HEALTH_CONNECT_LOCAL_HISTORY_TABLE, arrayOf("date"), "date = ?", arrayOf(date), null, null, null,
        ).use { if (it.moveToFirst()) return true }
        if (hasHealthConnectReadDate(date)) return false
        readableDatabase.query(
            HISTORY_TABLE, arrayOf("date"), "date = ?", arrayOf(date), null, null, null,
        ).use { return it.moveToFirst() }
    }

    /** True only for dates that an earlier integration explicitly marked as imported aggregates. */
    internal fun hasHealthConnectReadDate(date: String): Boolean {
        readableDatabase.query(
            HEALTH_CONNECT_DATE_FLAGS_TABLE, arrayOf("read_imported"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) != 0
        }
    }

    /**
     * Sum successfully inserted Stepsy-originated steps for the logical day. Historical written
     * flags are not treated as an upload cursor: older builds may have marked skipped or partial
     * days without a reliable ledger, and new local steps must still be eligible for writing.
     */
    internal fun handledHealthConnectSteps(date: String): Long {
        val handledSteps = readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(CASE WHEN skipped_overlap = 0 THEN steps ELSE 0 END), 0) " +
                "FROM $HEALTH_CONNECT_WRITE_LEDGER_TABLE WHERE date = ?",
            arrayOf(date),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
        // Older versions recorded overlap-skipped intervals as handled. They were never inserted
        // into Health Connect, so they must not reduce the amount still eligible for writing.
        return handledSteps.coerceAtLeast(0L)
    }

    /** Latest end time of a handled local write for a logical day, used to avoid baseline overlap. */
    internal fun latestHealthConnectWriteEnd(date: String): Instant? {
        val value = readableDatabase.rawQuery(
            "SELECT MAX(end_ms) FROM $HEALTH_CONNECT_WRITE_LEDGER_TABLE WHERE date = ? AND end_ms > 0 AND skipped_overlap = 0",
            arrayOf(date),
        ).use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L }
        return value.takeIf { it > 0L }?.let(Instant::ofEpochMilli)
    }

    /** Idempotent acknowledgement, recorded before deleting a pending batch. */
    internal fun recordHealthConnectWriteHandled(
        clientRecordId: String,
        date: String,
        steps: Long,
        start: Instant,
        end: Instant,
        skippedForOverlap: Boolean,
        markDateHandled: Boolean = true,
    ) {
        val db = writableDatabase
        db.transaction {
            val values = ContentValues().apply {
                put("client_record_id", clientRecordId)
                put("date", date)
                put("steps", steps.coerceAtLeast(0L))
                put("start_ms", start.toEpochMilli())
                put("end_ms", end.toEpochMilli())
                put("skipped_overlap", if (skippedForOverlap) 1 else 0)
            }
            insertWithOnConflict(
                HEALTH_CONNECT_WRITE_LEDGER_TABLE,
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            // An overlap skip is not a successful upload. Keep the date eligible for a later
            // retry/backfill instead of permanently marking the local data as published.
            if (markDateHandled && !skippedForOverlap) markHealthConnectDateFlag(date, "written_live")
        }
    }

    /** Mark days whose History total is an imported aggregate, so backfill never re-publishes it. */
    internal fun markHealthConnectReadDate(date: String) = markHealthConnectDateFlag(date, "read_imported")

    /** Mark days already published live, so a later history backfill cannot upload them twice. */
    internal fun markHealthConnectWriteDate(date: String) = markHealthConnectDateFlag(date, "written_live")

    /** Whether Stepsy has already fully handled this date through Health Connect synchronization. */
    internal fun hasHealthConnectWriteDate(date: String): Boolean {
        readableDatabase.query(
            HEALTH_CONNECT_DATE_FLAGS_TABLE, arrayOf("written_live"), "date = ?", arrayOf(date), null, null, null,
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) != 0
        }
    }

    private fun markHealthConnectDateFlag(date: String, column: String) {
        require(column == "read_imported" || column == "written_live")
        val db = writableDatabase
        db.execSQL(
            "INSERT OR IGNORE INTO $HEALTH_CONNECT_DATE_FLAGS_TABLE (date, read_imported, written_live) VALUES (?, 0, 0)",
            arrayOf(date),
        )
        db.execSQL(
            "UPDATE $HEALTH_CONNECT_DATE_FLAGS_TABLE SET $column = 1 WHERE date = ?",
            arrayOf(date),
        )
    }

    /**
     * Read Stepsy's own historical database rows only. No raw Health Connect overlap check or
     * written-date filter is applied: Health Connect receives every eligible local day and performs
     * its normal source aggregation. The only exclusion is an imported-only date with no separate
     * Stepsy local-history row, which prevents a read -> write -> read loop. The current day is left
     * to live synchronization so a pending sensor write cannot race with historical backfill.
     */
    internal fun loadHealthConnectHistoryForUpload(beforeDate: String): List<HealthConnectHistoryDay> {
        val candidates = mutableListOf<Pair<String, Int>>()
        readableDatabase.rawQuery(
            """SELECT source.date, source.steps
               FROM (
                   SELECT h.date AS date, COALESCE(l.steps, h.stepsy) AS steps, l.date AS local_date
                   FROM $HISTORY_TABLE h LEFT JOIN $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l ON l.date = h.date
                   UNION ALL
                   SELECT l.date AS date, l.steps AS steps, l.date AS local_date
                   FROM $HEALTH_CONNECT_LOCAL_HISTORY_TABLE l
                   WHERE NOT EXISTS (SELECT 1 FROM $HISTORY_TABLE h WHERE h.date = l.date)
               ) source
               LEFT JOIN $HEALTH_CONNECT_DATE_FLAGS_TABLE f ON f.date = source.date
               WHERE source.date < ? AND source.steps > 0
                 AND (source.local_date IS NOT NULL OR COALESCE(f.read_imported, 0) = 0)
               ORDER BY source.date ASC""".trimIndent(),
            arrayOf(beforeDate),
        ).use { cursor -> while (cursor.moveToNext()) candidates.add(cursor.getString(0) to cursor.getInt(1)) }

        return candidates.map { (date, total) ->
            val adjustments = loadAdjust(date).map { it.minute to it.delta }
            HealthConnectHistoryDay(date, total, loadSlots(date), adjustments)
        }
    }

    internal fun loadSlotsRange(minDate: String, maxDate: String): List<SlotDay> {
        val days = mutableListOf<SlotDay>()
        var currentDate: String? = null
        var currentSlots: IntArray? = null
        val cursor = readableDatabase.query(
            SLOTS_TABLE, arrayOf("date", "slot", "steps"),
            "date >= ? AND date <= ?", arrayOf(minDate, maxDate), null, null, "date ASC, slot ASC"
        )
        while (cursor.moveToNext()) {
            val date = cursor.getString(0)
            if (date != currentDate) {
                currentSlots?.let { days.add(SlotDay(currentDate!!, it)) }
                currentDate = date
                currentSlots = IntArray(SLOT_COUNT)
            }
            val slot = cursor.getInt(1)
            if (slot in 0 until SLOT_COUNT) currentSlots?.set(slot, cursor.getInt(2))
        }
        currentSlots?.let { days.add(SlotDay(currentDate!!, it)) }
        cursor.close()
        return days
    }

    internal fun clearDay(date: String) {
        writableDatabase.transaction {
            delete(SLOTS_TABLE, "date = ?", arrayOf(date))
            delete(ADJUST_TABLE, "date = ?", arrayOf(date))
            // This legacy local-clear helper must not discard Health Connect provenance,
            // cached aggregates, or pending/acknowledged sync records. Those are independent
            // sync state and are not represented by the legacy hourly clear operation.
        }
        touch(date)
    }

    internal fun clearAllHourly() {
        writableDatabase.transaction {
            delete(SLOTS_TABLE, null, null)
            delete(ADJUST_TABLE, null, null)
        }
        touch(null)
    }

    internal fun loadSlotsAll(): List<Triple<String, Int, Int>> {
        val rows = mutableListOf<Triple<String, Int, Int>>()
        val cursor = readableDatabase.query(
            SLOTS_TABLE, arrayOf("date", "slot", "steps"),
            null, null, null, null, "date ASC, slot ASC"
        )
        while (cursor.moveToNext()) {
            rows.add(Triple(cursor.getString(0), cursor.getInt(1), cursor.getInt(2)))
        }
        cursor.close()
        return rows
    }

    internal fun loadBestSlot(): Triple<String, Int, Int>? {
        var best: Triple<String, Int, Int>? = null
        readableDatabase.rawQuery(
            "SELECT date, slot, steps FROM $SLOTS_TABLE WHERE slot >= 0 AND slot < ? AND steps > 0 ORDER BY steps DESC, date ASC, slot ASC LIMIT 1",
            arrayOf(SLOT_COUNT.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                best = Triple(c.getString(0), c.getInt(1), c.getInt(2))
            }
        }
        return best
    }

    internal fun loadAdjustAll(): List<Triple<String, Int, Int>> {
        val rows = mutableListOf<Triple<String, Int, Int>>()
        val cursor = readableDatabase.query(
            ADJUST_TABLE, arrayOf("date", "minute", "delta"),
            null, null, null, null, "date ASC, rowid ASC"
        )
        while (cursor.moveToNext()) {
            rows.add(Triple(cursor.getString(0), cursor.getInt(1), cursor.getInt(2)))
        }
        cursor.close()
        return rows
    }

    internal fun replaceAllFromBackup(
        entries: List<Pair<String, Int>>,
        slots: List<Triple<String, Int, Int>>,
        adjustments: List<Triple<String, Int, Int>>,
    ) {
        val db = writableDatabase
        db.transaction {
            // Backup archives do not carry the Health Connect provenance, client-record IDs,
            // or pending-write cursor. Preserve these additive tables rather than guessing how
            // to reconstruct them from a legacy backup.
            db.compileStatement("DELETE FROM $HISTORY_TABLE").use { it.execute() }
            db.compileStatement("DELETE FROM $SLOTS_TABLE").use { it.execute() }
            db.compileStatement("DELETE FROM $ADJUST_TABLE").use { it.execute() }

            db.compileStatement(
                "INSERT OR REPLACE INTO $HISTORY_TABLE (date, stepsy) VALUES (?, ?)"
            ).use { insertHistory ->
                for ((date, steps) in entries) {
                    insertHistory.bindString(1, date)
                    insertHistory.bindLong(2, steps.toLong())
                    insertHistory.executeInsert()
                }
            }
            db.compileStatement(
                "INSERT OR REPLACE INTO $SLOTS_TABLE (date, slot, steps) VALUES (?, ?, ?)"
            ).use { insertSlot ->
                for ((date, slot, steps) in slots) {
                    insertSlot.bindString(1, date)
                    insertSlot.bindLong(2, slot.toLong())
                    insertSlot.bindLong(3, steps.toLong())
                    insertSlot.executeInsert()
                }
            }
            db.compileStatement(
                "INSERT INTO $ADJUST_TABLE (date, minute, delta) VALUES (?, ?, ?)"
            ).use { insertAdjust ->
                for ((date, minute, delta) in adjustments) {
                    insertAdjust.bindString(1, date)
                    insertAdjust.bindLong(2, minute.toLong())
                    insertAdjust.bindLong(3, delta.toLong())
                    insertAdjust.executeInsert()
                }
            }
        }
        touch(null)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(DATABASE_CREATE_HISTORY)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            db.execSQL(DATABASE_CREATE_SLOTS)
            db.execSQL(DATABASE_CREATE_ADJUST)
            db.execSQL(DATABASE_CREATE_ADJUST_DATE)
            // Additive tables only: keep the existing History, Slots and Adjust tables untouched.
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_DAILY)
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_HOURLY)
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_DATE_FLAGS)
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_PENDING_WRITES)
            ensureColumn(db, HEALTH_CONNECT_PENDING_WRITES_TABLE, "manual_entry", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_WRITE_LEDGER)
            ensureColumn(db, HEALTH_CONNECT_WRITE_LEDGER_TABLE, "start_ms", "INTEGER NOT NULL DEFAULT 0")
            ensureColumn(db, HEALTH_CONNECT_WRITE_LEDGER_TABLE, "end_ms", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_LOCAL_HISTORY)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        Log.i(TAG, "Upgrading database from version $oldVersion to $newVersion")
        // All upgrades after v1 are additive. Never drop History, Slots or Adjust: those tables
        // contain the user's existing step history.
        if (oldVersion <= 1) migrateV1ToV2(db)
        db.execSQL(DATABASE_CREATE_SLOTS)
        db.execSQL(DATABASE_CREATE_ADJUST)
        db.execSQL(DATABASE_CREATE_ADJUST_DATE)
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_DAILY)
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_HOURLY)
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_DATE_FLAGS)
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_PENDING_WRITES)
        ensureColumn(db, HEALTH_CONNECT_PENDING_WRITES_TABLE, "manual_entry", "INTEGER NOT NULL DEFAULT 0")
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_WRITE_LEDGER)
        ensureColumn(db, HEALTH_CONNECT_WRITE_LEDGER_TABLE, "start_ms", "INTEGER NOT NULL DEFAULT 0")
        ensureColumn(db, HEALTH_CONNECT_WRITE_LEDGER_TABLE, "end_ms", "INTEGER NOT NULL DEFAULT 0")
        db.execSQL(DATABASE_CREATE_HEALTH_CONNECT_LOCAL_HISTORY)
    }

    private fun ensureColumn(db: SQLiteDatabase, table: String, column: String, definition: String) {
        val present = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            var found = false
            while (cursor.moveToNext()) if (cursor.getString(1) == column) found = true
            found
        }
        if (!present) db.execSQL("ALTER TABLE $table ADD COLUMN $column $definition")
    }

    private fun migrateV1ToV2(db: SQLiteDatabase) {
        Log.i(TAG, "Migrating database from v1 (timestamp) to v2 (date string)")

        val tableCursor = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='$HISTORY_TABLE'", null
        )
        val tableExists = tableCursor.moveToFirst()
        tableCursor.close()

        if (!tableExists) {
            Log.i(TAG, "No existing table found, creating fresh")
            db.execSQL(DATABASE_CREATE_HISTORY)
            return
        }

        val tableInfo = db.rawQuery("PRAGMA table_info($HISTORY_TABLE)", null)
        var hasTimestampColumn = false
        var hasDateColumn = false
        while (tableInfo.moveToNext()) {
            when (tableInfo.getString(1)) {
                "timestamp" -> hasTimestampColumn = true
                "date"      -> hasDateColumn = true
            }
        }
        tableInfo.close()

        if (hasDateColumn && !hasTimestampColumn) {
            Log.i(TAG, "Already on date format, nothing to do")
            return
        }

        if (!hasTimestampColumn) {
            Log.w(TAG, "Unknown schema, recreating")
            db.execSQL("DROP TABLE IF EXISTS $HISTORY_TABLE")
            db.execSQL(DATABASE_CREATE_HISTORY)
            return
        }

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS ${HISTORY_TABLE}_new (
                date TEXT PRIMARY KEY,
                stepsy INT NOT NULL
            )
        """)

        val oldEntries = db.query(HISTORY_TABLE, arrayOf("timestamp", "stepsy"), null, null, null, null, null)
        var migrated = 0
        var merged = 0
        var skipped = 0

        while (oldEntries.moveToNext()) {
            val timestampMs = oldEntries.getLong(0)
            val steps = oldEntries.getInt(1)

            if (timestampMs <= 0 || steps < 0) {
                skipped++
                continue
            }

            try {
                val dateStr = snapTimestampToDate(timestampMs)
                val existing = db.query(
                    "${HISTORY_TABLE}_new", arrayOf("stepsy"),
                    "date = ?", arrayOf(dateStr),
                    null, null, null
                )
                val newSteps = if (existing.moveToFirst()) existing.getInt(0) + steps else steps
                existing.close()

                val values = ContentValues().apply {
                    put("date", dateStr)
                    put("stepsy", newSteps)
                }
                if (db.update("${HISTORY_TABLE}_new", values, "date = ?", arrayOf(dateStr)) == 0) {
                    db.insertOrThrow("${HISTORY_TABLE}_new", null, values)
                    migrated++
                } else {
                    Log.d(TAG, "Merged duplicate date $dateStr, combined steps: $newSteps")
                    merged++
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error migrating timestamp $timestampMs: ${e.message}")
                skipped++
            }
        }
        oldEntries.close()

        db.execSQL("DROP TABLE IF EXISTS $HISTORY_TABLE")
        db.execSQL("ALTER TABLE ${HISTORY_TABLE}_new RENAME TO $HISTORY_TABLE")

        Log.i(TAG, "Migration complete: $migrated rows migrated, $merged merged, $skipped skipped")
    }

    fun clearAllAndImport(entries: List<Pair<String, Int>>) {
        writableDatabase.transaction {
            execSQL("DELETE FROM $HISTORY_TABLE")
            execSQL("DELETE FROM $SLOTS_TABLE")
            execSQL("DELETE FROM $ADJUST_TABLE")
            // A backup import replaces the legacy history payload, but it does not contain
            // Health Connect provenance, pending batches, client IDs, or acknowledgements.
            // Preserve those tables rather than discarding in-flight sync state or guessing
            // whether imported backup totals are safe to publish.
            for ((date, steps) in entries) {
                val values = ContentValues().apply {
                    put("date", date)
                    put("stepsy", steps)
                }
                insertOrThrow(HISTORY_TABLE, null, values)
            }
        }
        touch(null)
    }

    internal fun clearAllAndInsert(
        entries: List<Pair<String, Int>>,
        slots: Map<String, IntArray>,
        adjustments: List<Triple<String, Int, Int>>,
    ) {
        writableDatabase.transaction {
            execSQL("DELETE FROM $HISTORY_TABLE")
            execSQL("DELETE FROM $SLOTS_TABLE")
            execSQL("DELETE FROM $ADJUST_TABLE")
            // A backup import replaces the legacy history payload, but it does not contain
            // Health Connect provenance, pending batches, client IDs, or acknowledgements.
            // Preserve those tables rather than discarding in-flight sync state or guessing
            // whether imported backup totals are safe to publish.
            for ((date, steps) in entries) {
                val values = ContentValues().apply {
                    put("date", date)
                    put("stepsy", steps)
                }
                insertOrThrow(HISTORY_TABLE, null, values)
            }
            for ((date, slotArray) in slots) {
                for (slot in 0 until SLOT_COUNT) {
                    val steps = slotArray[slot]
                    if (steps <= 0) continue
                    val values = ContentValues().apply {
                        put("date", date)
                        put("slot", slot)
                        put("steps", steps)
                    }
                    insertWithOnConflict(SLOTS_TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            for ((date, minute, delta) in adjustments) {
                val values = ContentValues().apply {
                    put("date", date)
                    put("minute", minute)
                    put("delta", delta)
                }
                insertOrThrow(ADJUST_TABLE, null, values)
            }
        }
        touch(null)
    }

    internal class Entry(
        val timestamp: Long,
        val date: String,
        val steps: Int
    )

    internal class Adjustment(
        val minute: Int,
        val delta: Int
    )

    internal class SlotDay(
        val date: String,
        val slots: IntArray
    )

    companion object {
        private const val TAG = "Database"
        private const val DATABASE_NAME = "Stepsy"
        private const val DATABASE_VERSION = 3
        internal const val SLOT_MINUTES = 60
        internal const val SLOT_COUNT = 1440 / SLOT_MINUTES
        private const val HISTORY_TABLE = "History"
        private const val SLOTS_TABLE = "Slots"
        private const val ADJUST_TABLE = "Adjust"
        private const val HEALTH_CONNECT_DAILY_TABLE = "HealthConnectDaily"
        private const val HEALTH_CONNECT_HOURLY_TABLE = "HealthConnectHourly"
        private const val HEALTH_CONNECT_DATE_FLAGS_TABLE = "HealthConnectDateFlags"
        private const val HEALTH_CONNECT_PENDING_WRITES_TABLE = "HealthConnectPendingSensorWrites"
        private const val HEALTH_CONNECT_WRITE_LEDGER_TABLE = "HealthConnectWriteLedger"
        private const val HEALTH_CONNECT_LOCAL_HISTORY_TABLE = "HealthConnectLocalHistory"
        private const val DATABASE_CREATE_HISTORY = """
            CREATE TABLE IF NOT EXISTS $HISTORY_TABLE (
                date TEXT PRIMARY KEY,
                stepsy INT NOT NULL
            )
        """
        private const val DATABASE_CREATE_SLOTS = """
            CREATE TABLE IF NOT EXISTS $SLOTS_TABLE (
                date TEXT NOT NULL,
                slot INTEGER NOT NULL,
                steps INTEGER NOT NULL,
                PRIMARY KEY(date, slot)
            ) WITHOUT ROWID
        """
        private const val DATABASE_CREATE_ADJUST = """
            CREATE TABLE IF NOT EXISTS $ADJUST_TABLE (
                date TEXT NOT NULL,
                minute INTEGER NOT NULL,
                delta INTEGER NOT NULL
            )
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_DAILY = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_DAILY_TABLE (
                date TEXT PRIMARY KEY,
                steps INTEGER NOT NULL
            ) WITHOUT ROWID
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_HOURLY = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_HOURLY_TABLE (
                date TEXT NOT NULL,
                hour INTEGER NOT NULL,
                steps INTEGER NOT NULL,
                PRIMARY KEY(date, hour)
            ) WITHOUT ROWID
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_DATE_FLAGS = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_DATE_FLAGS_TABLE (
                date TEXT PRIMARY KEY,
                read_imported INTEGER NOT NULL DEFAULT 0,
                written_live INTEGER NOT NULL DEFAULT 0
            ) WITHOUT ROWID
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_PENDING_WRITES = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_PENDING_WRITES_TABLE (
                client_record_id TEXT PRIMARY KEY,
                date TEXT NOT NULL,
                hour INTEGER NOT NULL,
                start_ms INTEGER NOT NULL,
                end_ms INTEGER NOT NULL,
                steps INTEGER NOT NULL,
                client_record_version INTEGER NOT NULL,
                manual_entry INTEGER NOT NULL DEFAULT 0
            )
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_WRITE_LEDGER = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_WRITE_LEDGER_TABLE (
                client_record_id TEXT PRIMARY KEY,
                date TEXT NOT NULL,
                steps INTEGER NOT NULL,
                start_ms INTEGER NOT NULL DEFAULT 0,
                end_ms INTEGER NOT NULL DEFAULT 0,
                skipped_overlap INTEGER NOT NULL DEFAULT 0
            )
        """
        private const val DATABASE_CREATE_HEALTH_CONNECT_LOCAL_HISTORY = """
            CREATE TABLE IF NOT EXISTS $HEALTH_CONNECT_LOCAL_HISTORY_TABLE (
                date TEXT PRIMARY KEY,
                steps INTEGER NOT NULL
            ) WITHOUT ROWID
        """
        private const val DATABASE_CREATE_ADJUST_DATE =
            "CREATE INDEX IF NOT EXISTS ${ADJUST_TABLE}_date ON $ADJUST_TABLE(date)"

        @Volatile private var instance: Database? = null

        internal fun getInstance(context: Context): Database {
            return instance ?: synchronized(this) {
                instance ?: Database(context.applicationContext).also { instance = it }
            }
        }

        internal fun snapTimestampToDate(timestampMs: Long): String {
            val msIntoDay = timestampMs % 86_400_000L
            val snappedMs = if (msIntoDay >= 12 * 3_600_000L) {
                timestampMs + (86_400_000L - msIntoDay)
            } else {
                timestampMs - msIntoDay
            }
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = snappedMs
            }
            return "%04d-%02d-%02d".format(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }
    }
}