package com.nvllz.stepsy.service

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.Database
import com.nvllz.stepsy.util.Util
import java.time.Instant
import java.time.ZoneId
import java.util.ArrayDeque
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Owns Health Connect scheduling, timestamped writes, retries, and aggregate checkpoints.
 * MotionService remains the owner of the hardware sensor and the app's live counter.
 * All mutable coordinator state is confined to the MotionService handler thread.
 */
internal class HealthConnectSyncCoordinator(
    context: Context,
    private val handler: Handler,
    private val onAggregateCheckpoint: (date: String, aggregate: Int, hourly: IntArray, liveDeltaDuringRead: Int) -> Unit,
    private val currentLiveSteps: () -> Int,
    private val onSyncError: (message: String, error: Throwable?) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val database = Database.getInstance(appContext)
    private val manager = HealthConnectManager(appContext)
    private val provider = HealthConnectStepProvider(manager)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var enabled = false
    private var readEnabled = false
    private var writeEnabled = false
    private var intervalMinutes = HealthConnectSyncPolicy.RECOMMENDED_INTERVAL_MINUTES
    private var restoredPendingWrites = false
    private var activeSensorBatch: HealthConnectSensorBatch? = null
    private val queuedBatches = ArrayDeque<HealthConnectSensorBatch>()
    private var writeInProgress = false
    private var readInProgress = false
    private var refreshAfterWriteQueueDrains = false
    private var deferredTrigger: HealthConnectSyncTrigger? = null
    private var lastPendingPersistMillis = 0L
    private var requestGeneration = 0
    private var closed = false

    private val periodicSync = Runnable {
        if (enabled && (readEnabled || writeEnabled)) runCheckpoint(HealthConnectSyncTrigger.INTERVAL)
    }
    private val retryPendingWrite = Runnable { startNextWrite() }

    // Flush partial current-day sensor batches after a quiet period. This is deliberately
    // driven by sensor events as well as Activity Recognition: FOSS builds and devices where
    // Play Services activity updates are unavailable must still upload today's steps.
    private val activityIdleSync = Runnable {
        if (enabled && writeEnabled && pendingSteps() > 0L) {
            Log.i(TAG, "No new sensor steps for ${HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS}ms; flushing pending steps")
            runCheckpoint(HealthConnectSyncTrigger.ACTIVITY_IDLE)
        }
    }

    /** Called once after MotionService has restored its local daily sensor total. */
    fun start(
        syncEnabled: Boolean,
        mode: HealthConnectSyncMode,
        intervalMinutes: Int,
        localDate: String,
        localSensorSteps: Int,
    ) = dispatch {
        configureInternal(syncEnabled, mode, intervalMinutes, localDate, localSensorSteps, syncNow = true)
    }

    /** Reconfigure after the user changes global sync, advanced mode, or interval. */
    fun configure(
        syncEnabled: Boolean,
        mode: HealthConnectSyncMode,
        intervalMinutes: Int,
        localDate: String,
        localSensorSteps: Int,
        syncNow: Boolean = true,
    ) = dispatch {
        configureInternal(syncEnabled, mode, intervalMinutes, localDate, localSensorSteps, syncNow)
    }

    private fun configureInternal(
        syncEnabled: Boolean,
        mode: HealthConnectSyncMode,
        intervalMinutes: Int,
        localDate: String,
        localSensorSteps: Int,
        syncNow: Boolean,
    ) {
        if (closed) return
        val wasEnabled = enabled
        val wasWriting = writeEnabled

        enabled = syncEnabled
        readEnabled = syncEnabled && mode.readsAggregates
        writeEnabled = syncEnabled && mode.writesSteps
        this.intervalMinutes = HealthConnectSyncPolicy.clampIntervalMinutes(intervalMinutes)

        if (!enabled || (!readEnabled && !writeEnabled)) {
            handler.removeCallbacks(periodicSync)
            handler.removeCallbacks(activityIdleSync)
            handler.removeCallbacks(retryPendingWrite)
            persistActiveBatch(force = true)
            // A disabled sync must not leave a stale checkpoint barrier that blocks the next
            // opt-in session after an in-flight read/write completes.
            refreshAfterWriteQueueDrains = false
            deferredTrigger = null
            requestGeneration++
            return
        }

        restorePendingWritesIfNeeded()
        if (writeEnabled) {
            // Reconcile today's known local total whenever the mode/settings are applied. The
            // write ledger and durable pending queue make this idempotent; this also recovers
            // records previously acknowledged as skipped by older overlap-filtering builds.
            queueExistingLocalSteps(localDate, localSensorSteps)
        }
        schedulePeriodicSync()

        // Settings changes may be delivered again after the user grants permissions. Run a
        // checkpoint on every explicit syncNow request, even if the mode bits did not change.
        if (syncNow) {
            if (readInProgress) {
                // The in-flight read may belong to the previous settings generation. Queue a
                // fresh app-open checkpoint so re-enabling cannot wait for the periodic timer.
                deferredTrigger = HealthConnectSyncTrigger.APP_OPEN
            } else {
                runCheckpoint(HealthConnectSyncTrigger.APP_OPEN)
            }
        } else if (writeEnabled && queuedBatches.isNotEmpty()) {
            startNextWrite()
        }
    }

    /** Receives the delta and hardware timestamp; local counting never waits for this method. */
    fun onSensorDelta(delta: Int, eventTimestampNanos: Long) = dispatch {
        if (closed || !enabled || !writeEnabled || delta <= 0) return@dispatch

        val before = pendingSteps()
        val ageMillis = ((SystemClock.elapsedRealtimeNanos() - eventTimestampNanos)
            .coerceAtLeast(0L) / 1_000_000L)
        val eventTime = Instant.ofEpochMilli(System.currentTimeMillis() - ageMillis)
        val date = Util.label(eventTime.toEpochMilli())
        val hour = eventTime.atZone(ZoneId.systemDefault()).hour
        val result = HealthConnectSyncPolicy.append(
            current = activeSensorBatch,
            date = date,
            hour = hour,
            eventTime = eventTime,
            delta = delta,
            clientRecordId = "stepsy-sensor-$date-${UUID.randomUUID()}",
            clientRecordVersion = System.currentTimeMillis().coerceAtLeast(1L),
        )
        result.sealed?.let(::enqueue)
        activeSensorBatch = result.active
        persistActiveBatch(force = false)
        // Unlike the configured interval, this short debounce guarantees that small batches
        // are written even when no Activity Recognition walking-stop callback is delivered.
        handler.removeCallbacks(activityIdleSync)
        handler.postDelayed(activityIdleSync, HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS)

        if (HealthConnectSyncPolicy.shouldSync(
                trigger = HealthConnectSyncTrigger.STEP_THRESHOLD,
                readEnabled = readEnabled,
                writeEnabled = writeEnabled,
                previousPendingSteps = before,
                pendingSteps = pendingSteps(),
            )
        ) {
            runCheckpoint(HealthConnectSyncTrigger.STEP_THRESHOLD)
        }
    }

    /** Manual additions remain a distinct manual Health Connect record with a durable ID. */
    fun onManualStepsAdded(date: String, count: Int, timestampMillis: Long = System.currentTimeMillis()) = dispatch {
        if (closed || !enabled || !writeEnabled || !HealthConnectSyncPolicy.isWritableManualAdjustment(count)) return@dispatch

        // Seal sensor steps before recording the manual adjustment. Its interval begins after the
        // last pending sensor interval, preventing Stepsy's own sensor/manual records from
        // overlapping. Health Connect receives all eligible Stepsy records without raw-record filtering.
        activeSensorBatch?.let { active ->
            activeSensorBatch = null
            enqueue(active)
        }
        val previousEnd = queuedBatches.filter { it.date == date }.maxOfOrNull { it.end }
        val (start, end) = HealthConnectSyncPolicy.manualInterval(Instant.ofEpochMilli(timestampMillis), previousEnd)
        val batch = HealthConnectSensorBatch(
            date = date,
            hour = -1,
            start = start,
            end = end,
            count = count.toLong(),
            clientRecordId = "stepsy-manual-$date-${UUID.randomUUID()}",
            clientRecordVersion = timestampMillis.coerceAtLeast(1L),
            manual = true,
        )
        enqueue(batch)
        // Manual edits are infrequent and explicitly user initiated. Upload them immediately
        // rather than waiting for the next timer/500-step threshold.
        runCheckpoint(HealthConnectSyncTrigger.MANUAL_ADDITION)
    }

    /** Request a checkpoint when the app returns to the foreground or permissions change. */
    fun requestSyncNow(trigger: HealthConnectSyncTrigger = HealthConnectSyncTrigger.APP_OPEN) = dispatch {
        if (enabled && (readEnabled || writeEnabled)) runCheckpoint(trigger)
    }

    fun onWalkingStopped() = dispatch {
        if (!enabled || !writeEnabled) return@dispatch
        handler.removeCallbacks(activityIdleSync)
        handler.postDelayed(activityIdleSync, HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS)
    }

    fun onWalkingStarted() = dispatch {
        // Sensor events reset the idle debounce. Do not cancel it here: Activity Recognition can
        // report walking before the next hardware counter callback arrives.
    }

    /** Reconciliation is deliberately not triggered from onDestroy. */
    fun close() {
        val closeOnHandler = {
            if (!closed) {
                // Persist only; app shutdown must never initiate an upload.
                persistActiveBatch(force = true)
                handler.removeCallbacks(periodicSync)
                handler.removeCallbacks(activityIdleSync)
                handler.removeCallbacks(retryPendingWrite)
                closed = true
                requestGeneration++
                ioScope.cancel()
            }
        }
        if (Looper.myLooper() == handler.looper) {
            closeOnHandler()
        } else {
            val finished = CountDownLatch(1)
            if (handler.post { closeOnHandler(); finished.countDown() }) {
                finished.await(1, TimeUnit.SECONDS)
            }
        }
    }

    private fun restorePendingWritesIfNeeded() {
        if (restoredPendingWrites) return
        runCatching { database.loadPendingHealthConnectSensorBatches() }
            .onSuccess { batches ->
                queuedBatches.clear()
                batches.forEach(queuedBatches::addLast)
                restoredPendingWrites = true
                if (batches.isNotEmpty()) Log.i(TAG, "Restored ${batches.size} pending Health Connect writes")
            }
            .onFailure { Log.w(TAG, "Could not restore pending Health Connect writes", it) }
    }

    private fun queueExistingLocalSteps(date: String, localSensorSteps: Int) {
        if (date != Util.todayDateString() || localSensorSteps <= 0) return
        val pendingForDate = queuedBatches.filter { it.date == date }.sumOf { it.count } +
            (activeSensorBatch?.takeIf { it.date == date }?.count ?: 0L)
        val alreadyHandled = runCatching {
            database.handledHealthConnectSteps(date)
        }.onFailure { Log.w(TAG, "Could not read the Health Connect write cursor for $date", it) }
            .getOrDefault(0L)
        val remaining = HealthConnectSyncPolicy.remainingLocalSteps(
            localSteps = localSensorSteps,
            handledSteps = alreadyHandled,
            pendingSteps = pendingForDate,
        )
        if (remaining <= 0L) return
        val dayStart = runCatching { Util.labelBounds(date).start }.getOrElse {
            Log.w(TAG, "Could not resolve the local day boundary for the initial Health Connect write", it)
            return
        }
        val lastHandledEnd = runCatching { database.latestHealthConnectWriteEnd(date) }
            .onFailure { Log.w(TAG, "Could not read the previous Health Connect write boundary for $date", it) }
            .getOrNull()
        val lastPendingEnd = (queuedBatches.filter { it.date == date }.map { it.end } +
            listOfNotNull(activeSensorBatch?.takeIf { it.date == date }?.end)).maxOrNull()
        val interval = HealthConnectSyncPolicy.baselineInterval(
            dayStart = dayStart,
            lastHandledEnd = lastHandledEnd,
            lastPendingEnd = lastPendingEnd,
            now = Instant.now(),
        ) ?: return
        enqueue(
            HealthConnectSensorBatch(
                date = date,
                hour = -1,
                start = interval.first,
                end = interval.second,
                count = remaining,
                // A new ID is required for every baseline segment; the persisted pending row keeps
                // it stable across retries and process restarts.
                clientRecordId = "stepsy-sensor-baseline-$date-${interval.first.toEpochMilli()}-${interval.second.toEpochMilli()}",
                clientRecordVersion = System.currentTimeMillis().coerceAtLeast(1L),
            ),
            first = true,
        )
    }

    private fun enqueue(batch: HealthConnectSensorBatch, first: Boolean = false) {
        runCatching { database.savePendingHealthConnectSensorBatch(batch) }
            .onFailure { Log.e(TAG, "Could not persist a pending Health Connect interval", it) }
        if (first) queuedBatches.addFirst(batch) else queuedBatches.addLast(batch)
    }

    private fun persistActiveBatch(force: Boolean) {
        val batch = activeSensorBatch ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPendingPersistMillis < PENDING_PERSIST_INTERVAL_MS) return
        runCatching { database.savePendingHealthConnectSensorBatch(batch) }
            .onSuccess { lastPendingPersistMillis = now }
            .onFailure { Log.e(TAG, "Could not persist the active Health Connect interval", it) }
    }

    private fun pendingSteps(): Long = queuedBatches.sumOf { it.count } + (activeSensorBatch?.count ?: 0L)

    private fun schedulePeriodicSync() {
        handler.removeCallbacks(periodicSync)
        if (enabled && (readEnabled || writeEnabled)) {
            handler.postDelayed(periodicSync, intervalMinutes.toLong() * 60_000L)
        }
    }

    private fun runCheckpoint(trigger: HealthConnectSyncTrigger) {
        if (closed || !enabled || (!readEnabled && !writeEnabled)) return
        schedulePeriodicSync()
        if (readInProgress || refreshAfterWriteQueueDrains) {
            if (HealthConnectSyncPolicy.shouldDeferWhenCheckpointBusy(trigger)) deferredTrigger = trigger
            return
        }

        if (writeEnabled) {
            refreshAfterWriteQueueDrains = readEnabled
            activeSensorBatch?.let { active ->
                activeSensorBatch = null
                enqueue(active)
            }
            startNextWrite()
            finishWriteQueueIfReady()
        } else if (readEnabled) {
            refreshAggregate()
        }
    }

    private fun startNextWrite() {
        if (closed || !enabled || !writeEnabled || writeInProgress) return
        val batch = queuedBatches.peekFirst() ?: run {
            finishWriteQueueIfReady()
            return
        }
        val nextVersion = maxOf(System.currentTimeMillis().coerceAtLeast(1L), batch.clientRecordVersion + 1L)
        val versionedBatch = batch.copy(clientRecordVersion = nextVersion)
        val persisted = runCatching { database.savePendingHealthConnectSensorBatch(versionedBatch) }
            .onFailure { Log.e(TAG, "Could not persist the pending Health Connect retry version; deferring upload", it) }
            .isSuccess
        if (!persisted) {
            handler.removeCallbacks(retryPendingWrite)
            handler.postDelayed(retryPendingWrite, RETRY_DELAY_MS)
            return
        }
        queuedBatches.removeFirst()
        queuedBatches.addFirst(versionedBatch)
        writeInProgress = true

        ioScope.launch {
            val result = runCatching {
                manager.writeStepsBatch(
                    listOf(
                        HealthConnectStepWrite(
                            start = versionedBatch.start,
                            end = versionedBatch.end,
                            count = versionedBatch.count,
                            clientRecordId = versionedBatch.clientRecordId,
                            clientRecordVersion = versionedBatch.clientRecordVersion,
                            manual = versionedBatch.manual,
                        ),
                    ),
                )
            }
            handler.post {
                writeInProgress = false
                if (closed) return@post
                val head = queuedBatches.peekFirst()
                if (result.isSuccess && head?.clientRecordId == versionedBatch.clientRecordId) {
                    val writeResult = result.getOrThrow()
                    val wasHandled = versionedBatch.clientRecordId in writeResult.handledClientRecordIds
                    if (!wasHandled) {
                        Log.e(TAG, "Health Connect returned no acknowledgement for ${versionedBatch.clientRecordId}; keeping the durable batch pending")
                        onSyncError("Health Connect did not confirm the step record", null)
                        scheduleWriteRetry()
                        return@post
                    }
                    try {
                        database.recordHealthConnectWriteHandled(
                            clientRecordId = versionedBatch.clientRecordId,
                            date = versionedBatch.date,
                            steps = versionedBatch.count,
                            start = versionedBatch.start,
                            end = versionedBatch.end,
                            skippedForOverlap = versionedBatch.clientRecordId in writeResult.skippedClientRecordIds,
                        )
                        database.deletePendingHealthConnectSensorBatch(versionedBatch.clientRecordId)
                        queuedBatches.removeFirst()
                        startNextWrite()
                        finishWriteQueueIfReady()
                        runDeferredIfReady()
                    } catch (error: Exception) {
                        Log.e(TAG, "Could not finalize a completed Health Connect write; its stable ID will be retried", error)
                        onSyncError("Could not save Health Connect sync state", error)
                        scheduleWriteRetry()
                    }
                } else if (result.isFailure) {
                    val error = result.exceptionOrNull()
                    Log.w(TAG, "Health Connect write failed; the durable batch remains pending", error)
                    onSyncError("Health Connect write failed", error)
                    if (error is SecurityException) {
                        // Settings enables the service before launching the permission prompt.
                        // In READ_AND_WRITE mode the write can therefore fail before WRITE_STEPS
                        // is granted. Do not leave the read-after-write barrier latched: the
                        // settings-changed event after the grant must be able to retry this batch.
                        refreshAfterWriteQueueDrains = false
                    } else {
                        scheduleWriteRetry()
                    }
                }
            }
        }
    }

    private fun scheduleWriteRetry() {
        if (!closed && enabled && writeEnabled && queuedBatches.isNotEmpty()) {
            handler.removeCallbacks(retryPendingWrite)
            handler.postDelayed(retryPendingWrite, RETRY_DELAY_MS)
        }
    }

    private fun finishWriteQueueIfReady() {
        if (!refreshAfterWriteQueueDrains || writeInProgress || queuedBatches.isNotEmpty()) return
        // Sensor events can continue while uploads are in flight. Seal and write that new interval
        // before starting the aggregate read so the read is a fixed point after all queued writes.
        activeSensorBatch?.let { active ->
            activeSensorBatch = null
            enqueue(active)
            startNextWrite()
            return
        }
        refreshAfterWriteQueueDrains = false
        if (readEnabled) refreshAggregate()
    }

    private fun refreshAggregate() {
        if (closed || !enabled || !readEnabled || readInProgress) return
        val date = Util.todayDateString()
        val range = runCatching { Util.labelBounds(date) }.getOrElse {
            onSyncError("Could not resolve today's Health Connect range", it)
            return
        }
        val generation = ++requestGeneration
        // Capture the live counter at the same fixed point as the aggregate request. Sensor/manual
        // changes arriving while the read is in flight remain provisional on top of that result.
        val liveStepsAtRequest = currentLiveSteps()
        readInProgress = true

        ioScope.launch {
            val result = provider.readDailyTotal(date, range)
            val hourly = if (result is HealthConnectStepsResult.Success) {
                runCatching { manager.aggregateHourlySteps(range.start, range.end) }
                    .onFailure { Log.w(TAG, "Health Connect hourly aggregate failed", it) }
                    .getOrNull()
            } else null
            handler.post {
                readInProgress = false
                if (closed || generation != requestGeneration || !enabled || !readEnabled) {
                    runDeferredIfReady()
                    return@post
                }
                when (result) {
                    is HealthConnectStepsResult.Success -> {
                        if (hourly != null) {
                            runCatching { database.saveHealthConnectDay(result.date, result.steps, hourly) }
                                .onFailure { Log.e(TAG, "Could not cache the Health Connect daily/hourly aggregate", it) }
                        }
                        runCatching { database.markHealthConnectReadDate(result.date) }
                            .onFailure { Log.w(TAG, "Could not mark the Health Connect read date", it) }
                        // This is the fixed point: do not add provisional local deltas to an
                        // aggregate that may already include the phone's own Health Connect source.
                        val liveDeltaDuringRead = currentLiveSteps() - liveStepsAtRequest
                        onAggregateCheckpoint(
                            result.date,
                            result.steps,
                            hourly ?: IntArray(Database.SLOT_COUNT),
                            liveDeltaDuringRead,
                        )
                    }
                    HealthConnectStepsResult.PermissionRequired ->
                        onSyncError("Health Connect read permission is required", null)
                    HealthConnectStepsResult.Unavailable ->
                        onSyncError("Health Connect is unavailable", null)
                    HealthConnectStepsResult.UpdateRequired ->
                        onSyncError("Health Connect needs an update", null)
                    is HealthConnectStepsResult.Failure ->
                        onSyncError("Health Connect aggregate failed", result.error)
                }
                runDeferredIfReady()
            }
        }
    }

    private fun runDeferredIfReady() {
        if (readInProgress || writeInProgress || refreshAfterWriteQueueDrains || queuedBatches.isNotEmpty()) return
        val deferred = deferredTrigger
        deferredTrigger = null
        if (deferred != null) handler.post { runCheckpoint(deferred) }
        else if (writeEnabled && pendingSteps() >= HealthConnectSyncPolicy.UNSYNCED_STEP_THRESHOLD) {
            handler.post { runCheckpoint(HealthConnectSyncTrigger.STEP_THRESHOLD) }
        }
    }

    private fun dispatch(block: () -> Unit) {
        if (Looper.myLooper() == handler.looper) block() else handler.post(block)
    }

    companion object {
        private const val TAG = "StepsyHealthConnect"
        private const val PENDING_PERSIST_INTERVAL_MS = 7_500L
        private const val RETRY_DELAY_MS = 60_000L
    }
}
