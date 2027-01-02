package com.nvllz.stepsy.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nvllz.stepsy.R
import com.nvllz.stepsy.util.AppPreferences
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Enqueues/cancels the durable, user-initiated historical Health Connect sync. */
internal object HealthConnectHistorySyncWork {
    const val UNIQUE_WORK_NAME = "stepsy_health_connect_history_sync"

    fun waitingForPermissions() {
        // Persist the user's request before opening the Health Connect permission screen.
        // If Settings is closed while the permission UI is open, the request remains visible
        // and can be resumed from the connected-status action.
        AppPreferences.healthConnectHistorySyncRequested = true
        AppPreferences.healthConnectHistorySyncStatus = STATUS_PERMISSION_REQUIRED
        AppPreferences.healthConnectHistorySyncError = ""
    }

    /**
     * Resume a history request after the user returns from Health Connect's permission UI.
     * This lives outside Settings so closing the settings pane cannot discard the permission
     * result callback before the durable worker has been enqueued.
     */
    suspend fun resumeIfPermissionsGranted(context: Context) {
        if (!HealthConnectSyncPolicy.shouldResumeHistoryAfterPermissionReturn(
                requested = AppPreferences.healthConnectHistorySyncRequested,
                status = AppPreferences.healthConnectHistorySyncStatus,
            )
        ) return

        val mode = AppPreferences.healthConnectSyncMode
        val plan = HealthConnectHistorySyncPlan.forMode(mode)
        val manager = HealthConnectManager(context.applicationContext)
        if (manager.availability() != HealthConnectAvailability.AVAILABLE ||
            !manager.canReadHealthDataHistory() ||
            !manager.hasReadHealthDataHistoryPermission()
        ) return
        if (plan.requiresReadStepsPermission && !manager.hasReadStepsPermission()) return
        if (plan.requiresWriteStepsPermission && !manager.hasWriteStepsPermission()) return

        enqueue(context.applicationContext, mode)
    }

    fun enqueue(context: Context, mode: HealthConnectSyncMode) {
        // Persist intent before enqueueing. Leaving Settings or killing the process must not
        // switch the control back off while WorkManager continues the operation.
        AppPreferences.healthConnectHistorySyncRequested = true
        AppPreferences.healthConnectHistorySyncStatus = STATUS_QUEUED
        AppPreferences.healthConnectHistorySyncError = ""
        val request = OneTimeWorkRequestBuilder<HealthConnectHistorySyncWorker>()
            .setInputData(workDataOf(HealthConnectHistorySyncWorker.KEY_MODE to mode.key))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(UNIQUE_WORK_NAME)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        AppPreferences.healthConnectHistorySyncRequested = false
        AppPreferences.healthConnectOldDataUploaded = false
        AppPreferences.healthConnectHistorySyncStatus = STATUS_IDLE
        AppPreferences.healthConnectHistorySyncError = ""
    }

    const val STATUS_IDLE = "idle"
    const val STATUS_QUEUED = "queued"
    const val STATUS_RUNNING = "running"
    const val STATUS_RETRYING = "retrying"
    const val STATUS_COMPLETE = "complete"
    const val STATUS_FAILED = "failed"
    const val STATUS_PERMISSION_REQUIRED = "permission_required"
}

/**
 * Performs historical import/upload independently of the Settings composable and app process.
 * WorkManager persists this request and restarts it after process death or device restart.
 */
class HealthConnectHistorySyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!AppPreferences.healthConnectHistorySyncRequested) return Result.success()

        val mode = HealthConnectSyncMode.fromKey(
            inputData.getString(KEY_MODE) ?: AppPreferences.healthConnectSyncMode.key,
        )
        AppPreferences.healthConnectHistorySyncStatus = HealthConnectHistorySyncWork.STATUS_RUNNING
        // Keep the last failure visible across WorkManager retries. It is cleared only when a
        // genuinely new request is queued or the previous request completes/cancels.
        Log.i(TAG, "History worker starting: mode=${mode.key}, attempt=${runAttemptCount + 1}, id=$id")

        return try {
            // Foreground promotion is required for a long-running user-initiated history sync.
            // Manifest declarations below provide both the dataSync type and permission.
            setForeground(createForegroundInfo())
            val manager = HealthConnectManager(applicationContext)
            val plan = HealthConnectHistorySyncPlan.forMode(mode)

            if (!manager.hasReadHealthDataHistoryPermission()) {
                throw SecurityException("READ_HEALTH_DATA_HISTORY permission has not been granted")
            }
            if (plan.readHealthConnectHistory && !manager.hasReadStepsPermission()) {
                throw SecurityException("READ_STEPS permission has not been granted")
            }
            if (plan.uploadLocalStepsHistory && !manager.hasWriteStepsPermission()) {
                throw SecurityException("WRITE_STEPS permission has not been granted")
            }

            // In read/write mode, publish Stepsy-owned rows first, then import the final HC
            // aggregate. The reader writes only to the separate HC cache, never to local history.
            if (plan.uploadLocalStepsHistory) {
                Log.i(TAG, "Uploading Stepsy-owned historical records to Health Connect")
                val uploadResult = HealthConnectHistoryUploader(applicationContext, manager).uploadOldData()
                Log.i(TAG, "Historical upload complete: ${uploadResult.recordsUploaded} records, ${uploadResult.stepsUploaded} steps")
            }
            currentCoroutineContext().ensureActive()
            if (!AppPreferences.healthConnectHistorySyncRequested) return Result.success()
            if (plan.readHealthConnectHistory) {
                Log.i(TAG, "Reading historical step aggregates from Health Connect")
                HealthConnectHistoryReader(applicationContext, manager).readOldData()
                Log.i(TAG, "Historical Health Connect read completed")
            }
            currentCoroutineContext().ensureActive()
            if (!AppPreferences.healthConnectHistorySyncRequested) return Result.success()

            AppPreferences.healthConnectOldDataUploaded = true
            AppPreferences.healthConnectHistorySyncStatus = HealthConnectHistorySyncWork.STATUS_COMPLETE
            AppPreferences.healthConnectHistorySyncError = ""

            // Reconcile today's live total too. Historical reader intentionally excludes today;
            // MotionService queues today's local baseline and reads the current HC aggregate.
            if (AppPreferences.healthConnectEnabled) {
                runCatching {
                    ContextCompat.startForegroundService(
                        applicationContext,
                        Intent(applicationContext, MotionService::class.java)
                            .setAction(MotionService.ACTION_HEALTH_CONNECT_SETTINGS_CHANGED),
                    )
                }.onFailure { Log.w(TAG, "Could not request the live Health Connect checkpoint after history sync", it) }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SecurityException) {
            Log.e(TAG, "Historical Health Connect sync is missing a required permission", error)
            AppPreferences.healthConnectHistorySyncRequested = true
            AppPreferences.healthConnectOldDataUploaded = false
            AppPreferences.healthConnectHistorySyncStatus = HealthConnectHistorySyncWork.STATUS_PERMISSION_REQUIRED
            AppPreferences.healthConnectHistorySyncError = diagnosticMessage(error)
            Result.failure(workDataOf(KEY_ERROR to (error.message ?: "Permission required")))
        } catch (error: Exception) {
            Log.e(TAG, "Historical Health Connect sync failed", error)
            AppPreferences.healthConnectHistorySyncError = diagnosticMessage(error)
            if (runAttemptCount < MAX_RETRIES) {
                AppPreferences.healthConnectHistorySyncStatus = HealthConnectHistorySyncWork.STATUS_RETRYING
                Result.retry()
            } else {
                AppPreferences.healthConnectHistorySyncRequested = true
                AppPreferences.healthConnectOldDataUploaded = false
                AppPreferences.healthConnectHistorySyncStatus = HealthConnectHistorySyncWork.STATUS_FAILED
                Result.failure(workDataOf(KEY_ERROR to (error.message ?: error.javaClass.simpleName)))
            }
        }
    }

    private fun diagnosticMessage(error: Throwable): String = buildString {
        append(error.javaClass.simpleName)
        error.message?.takeIf(String::isNotBlank)?.let { append(": ").append(it) }
        error.cause?.let { cause ->
            append("\nCaused by: ").append(cause.javaClass.simpleName)
            cause.message?.takeIf(String::isNotBlank)?.let { append(": ").append(it) }
        }
        error.stackTrace.firstOrNull()?.let { frame ->
            append("\nAt ").append(frame.className).append(".").append(frame.methodName)
            append(":").append(frame.lineNumber)
        }
    }.take(1_200)

    private fun createForegroundInfo(): ForegroundInfo {
        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            notificationManager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.health_connect_history_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(applicationContext.getString(R.string.health_connect_history_notification_title))
            .setContentText(applicationContext.getString(R.string.health_connect_history_notification_summary))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_MODE = "history_sync_mode"
        const val KEY_ERROR = "history_sync_error"
        private const val TAG = "StepsyHealthConnect"
        private const val CHANNEL_ID = "stepsy_health_connect_history"
        private const val NOTIFICATION_ID = 8217
        private const val MAX_RETRIES = 8
    }
}
