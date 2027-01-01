package com.nvllz.stepsy.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit
import androidx.core.net.toUri
import kotlinx.coroutines.delay
import androidx.core.content.edit
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.NonCancellable

object BackupScheduler {
    private const val TAG = "BackupScheduler"
    private const val IMMEDIATE_BACKUP_WORK_NAME = "stepsy_immediate_backup"
    private const val IMMEDIATE_CLEANUP_WORK_NAME = "stepsy_immediate_cleanup"
    private const val PERIODIC_BACKUP_WORK_NAME = "stepsy_periodic_backup"

    fun ensureBackupScheduled(context: Context) {
        Log.d(TAG, "Ensuring backup is properly scheduled...")

        if (AppPreferences.backupFrequency == 0) {
            Log.d(TAG, "Backup disabled - cancelling all scheduled backups")
            cancelBackup(context)
            return
        }

        if (AppPreferences.backupLocationUri == null) {
            Log.d(TAG, "Backup location not set - skipping scheduling")
            return
        }

        val workManager = WorkManager.getInstance(context)

        val periodicBackupWorkInfos = workManager.getWorkInfosForUniqueWork(PERIODIC_BACKUP_WORK_NAME)
            .get()

        if (periodicBackupWorkInfos.any { it.state == WorkInfo.State.RUNNING }) {
            Log.d(TAG, "Backup already running")
            return
        }

        val hasActiveWork = periodicBackupWorkInfos.any {
            it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.BLOCKED
        }
        val nextBackupTime = getNextBackupTime(context)
        val now = System.currentTimeMillis()
        val overdue = nextBackupTime > 0L && nextBackupTime <= now

        if (overdue) {
            Log.d(TAG, "Backup overdue - running catch-up backup")
            scheduleBackup(context, immediate = true, anchorMillis = nextBackupTime)
        } else if (!hasActiveWork) {
            Log.d(TAG, "Backup needs to be rescheduled")
            scheduleBackup(context, anchorMillis = nextBackupTime.takeIf { it > now })
        } else {
            Log.d(TAG, "Backup already scheduled properly")
        }
    }

    fun getNextBackupTime(context: Context): Long {
        val frequency = AppPreferences.backupFrequency
        if (frequency <= 0) return 0L

        val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)
        return prefs.getLong("next_backup_time", 0L)
    }

    fun scheduleBackup(context: Context, immediate: Boolean = false, anchorMillis: Long? = null) {
        Log.d(TAG, "Scheduling backup...")
        cancelBackup(context)

        if (AppPreferences.backupFrequency == 0) {
            Log.d(TAG, "Auto backup disabled - backup cancelled")
            return
        }

        if (AppPreferences.backupLocationUri == null) {
            Log.d(TAG, "Backup location not set - cannot schedule backup")
            return
        }

        val backupIntervalDays = AppPreferences.backupFrequency.toLong()
        val nextRunMillis = resolveNextRunMillis(backupIntervalDays, anchorMillis)
        val initialDelay = (nextRunMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val nextRunTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            .format(Date(nextRunMillis))

        Log.d(TAG, "Next backup scheduled for: $nextRunTime (every $backupIntervalDays days)")

        val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)
        prefs.edit {
            putLong("next_backup_time", nextRunMillis)
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        if (immediate) {
            val backupWork = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(constraints)
                .addTag("backup")
                .build()

            val cleanupWork = OneTimeWorkRequestBuilder<BackupWorker>()
                .setConstraints(constraints)
                .addTag("cleanup")
                .build()

            WorkManager.getInstance(context)
                .beginUniqueWork(
                    IMMEDIATE_BACKUP_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    backupWork
                )
                .then(cleanupWork)
                .enqueue()
        }

        val work = OneTimeWorkRequestBuilder<BackupWorker>()
            .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .addTag("backup_and_cleanup")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            PERIODIC_BACKUP_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            work
        )
    }

    private fun resolveNextRunMillis(intervalDays: Long, anchorMillis: Long?): Long {
        val now = System.currentTimeMillis()
        if (anchorMillis == null || anchorMillis <= 0L) {
            return now + calculateNextBackupTime(intervalDays)
        }
        val next = Calendar.getInstance().apply { timeInMillis = anchorMillis }
        var guard = 0
        while (next.timeInMillis <= now && guard < 1000) {
            next.add(Calendar.DAY_OF_MONTH, intervalDays.toInt())
            guard++
        }
        if (next.timeInMillis <= now) {
            return now + calculateNextBackupTime(intervalDays)
        }
        return next.timeInMillis
    }

    internal fun calculateNextBackupTime(intervalDays: Long): Long {
        val now = System.currentTimeMillis()
        val dayStartHour = AppPreferences.dayStartHour

        val next = Calendar.getInstance().apply {
            timeInMillis = now

            set(Calendar.HOUR_OF_DAY, dayStartHour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)

            if (timeInMillis <= now) {
                add(Calendar.DAY_OF_MONTH, 1)
            }

            if (intervalDays > 1) {
                add(Calendar.DAY_OF_MONTH, (intervalDays - 1).toInt())
            }
        }

        val nextBackupTime = next.timeInMillis - now

        val totalSeconds = nextBackupTime / 1000
        Log.d(TAG, String.format("Next backup in %02dh %02dm %02ds (day starts at %02d:00)",
            totalSeconds / 3600, (totalSeconds % 3600) / 60, totalSeconds % 60, dayStartHour))

        return nextBackupTime
    }

    fun scheduleImmediateCleanup(context: Context) {
        if (AppPreferences.backupFrequency == 0) {
            Log.d(TAG, "Auto backup disabled - cannot schedule cleanup")
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val cleanupWork = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(constraints)
            .addTag("cleanup")
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                IMMEDIATE_CLEANUP_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                cleanupWork
            )
    }

    fun cancelBackup(context: Context) {
        Log.d(TAG, "Cancelling all backup work")
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE_BACKUP_WORK_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE_CLEANUP_WORK_NAME)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_BACKUP_WORK_NAME)
    }
}

class BackupWorker(context: Context, workerParams: WorkerParameters) : CoroutineWorker(context, workerParams) {
    private val TAG = "BackupWorker"

    override suspend fun doWork(): Result {
        Log.d(TAG, "Starting backup work at ${Date(System.currentTimeMillis())}...")
        Log.d(TAG, "Tags: $tags")

        if (AppPreferences.backupFrequency == 0 &&
            (tags.contains("backup") || tags.contains("backup_and_cleanup"))) {
            Log.d(TAG, "Auto backup disabled - skipping backup task")
            return Result.success()
        }

        val isPeriodicBackup = tags.contains("backup_and_cleanup")
        val scheduledTime = if (isPeriodicBackup) BackupScheduler.getNextBackupTime(applicationContext) else 0L

        return try {
            when {
                tags.contains("cleanup") -> {
                    Log.d(TAG, "Running cleanup task only")
                    cleanupOldBackups()
                    Result.success()
                }
                tags.contains("backup") -> {
                    Log.d(TAG, "Running backup task only")
                    performBackup()
                }
                tags.contains("backup_and_cleanup") -> {
                    Log.d(TAG, "Running backup task followed by cleanup")
                    val backupResult = performBackup()
                    if (backupResult == Result.success()) {
                        Log.d(TAG, "Backup successful, now running cleanup")
                        cleanupOldBackups()
                        BackupScheduler.scheduleBackup(applicationContext, anchorMillis = scheduledTime.takeIf { it > 0L })
                        Result.success()
                    } else {
                        Log.w(TAG, "Backup failed, skipping cleanup")
                        if (backupResult == Result.failure()) {
                            BackupScheduler.scheduleBackup(applicationContext, anchorMillis = scheduledTime.takeIf { it > 0L })
                        }
                        backupResult
                    }
                }
                else -> {
                    Log.w(TAG, "Worker running with no recognized tags")
                    Result.success()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in doWork", e)
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                if (isPeriodicBackup) {
                    BackupScheduler.scheduleBackup(applicationContext, anchorMillis = scheduledTime.takeIf { it > 0L })
                }
                Result.failure()
            }
        }
    }

    private suspend fun performBackup(): Result {
        val uriString = AppPreferences.backupLocationUri
        if (uriString == null) {
            Log.e(TAG, "No backup location URI set")
            return Result.failure()
        }

        val uri = uriString.toUri()

        return try {
            withContext(Dispatchers.IO) {
                try {
                    applicationContext.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Permission check failed, trying to proceed anyway: ${e.message}")
                }

                val documentDir = DocumentFile.fromTreeUri(applicationContext, uri) ?: run {
                    Log.e(TAG, "Cannot access backup directory")
                    return@withContext unusableLocationResult(uri)
                }

                if (!documentDir.exists()) {
                    Log.e(TAG, "Backup directory doesn't exist")
                    return@withContext unusableLocationResult(uri)
                }

                if (!documentDir.canWrite()) {
                    Log.e(TAG, "Cannot write to backup directory")
                    return@withContext unusableLocationResult(uri)
                }

                val dateFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault())
                val fileName = "stepsy_${dateFormat.format(Date())}.json"
                Log.d(TAG, "Attempting to create backup file: $fileName")

                var backupFile: DocumentFile? = null
                var attempts = 0
                while (backupFile == null && attempts < 3) {
                    try {
                        backupFile = documentDir.createFile("application/json", fileName)
                        if (backupFile == null) {
                            Log.w(TAG, "Attempt ${attempts + 1}: File creation returned null")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Attempt ${attempts + 1}: File creation failed", e)
                    }
                    attempts++
                    if (backupFile == null && attempts < 3) {
                        delay(1000)
                    }
                }

                backupFile ?: run {
                    Log.e(TAG, "Failed to create backup file after 3 attempts")
                    return@withContext finalizeRetryResult(uri)
                }

                try {
                    applicationContext.contentResolver.openOutputStream(backupFile.uri)?.use { outputStream ->
                        BackupExport.writeFull(applicationContext, outputStream)
                        Log.d(TAG, "Backup completed successfully: ${backupFile.name}")
                        updateNextBackupTimeAfterBackup(applicationContext)
                    } ?: run {
                        Log.e(TAG, "Failed to open output stream")
                        return@withContext finalizeRetryResult(uri)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error writing backup data", e)
                    try {
                        backupFile.delete()
                    } catch (deleteEx: Exception) {
                        Log.w(TAG, "Failed to delete partial backup", deleteEx)
                    }
                    return@withContext finalizeRetryResult(uri)
                }
                Result.success()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Backup failed", e)
            if (!hasPersistedWritePermission(uri)) {
                disableAutoBackupAfterLocationLoss(uri)
                return Result.failure()
            }
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    private fun hasPersistedWritePermission(uri: Uri): Boolean {
        return applicationContext.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
    }

    private suspend fun unusableLocationResult(uri: Uri): Result {
        if (hasPersistedWritePermission(uri)) return Result.retry()
        disableAutoBackupAfterLocationLoss(uri)
        return Result.failure()
    }

    private suspend fun finalizeRetryResult(uri: Uri): Result {
        if (runAttemptCount < 3) return Result.retry()
        if (!hasPersistedWritePermission(uri)) disableAutoBackupAfterLocationLoss(uri)
        return Result.failure()
    }

    private suspend fun disableAutoBackupAfterLocationLoss(uri: Uri) {
        Log.w(TAG, "Backup location no longer accessible - clearing location and disabling auto backup")
        withContext(NonCancellable) {
            var wiped = false
            AppPreferences.dataStore.edit { prefs ->
                if (prefs[AppPreferences.PreferenceKeys.BACKUP_LOCATION_URI] == uri.toString()) {
                    prefs.remove(AppPreferences.PreferenceKeys.BACKUP_LOCATION_URI)
                    prefs[AppPreferences.PreferenceKeys.BACKUP_FREQUENCY] = "0"
                    wiped = true
                }
            }
            if (wiped) BackupScheduler.cancelBackup(applicationContext)
        }
    }

    private suspend fun cleanupOldBackups() {
        val retentionCount = AppPreferences.backupRetention
        if (retentionCount <= 0) {
            Log.d(TAG, "Backup retention is disabled")
            return
        }

        val uriString = AppPreferences.backupLocationUri ?: return
        val uri = uriString.toUri()
        val documentFile = DocumentFile.fromTreeUri(applicationContext, uri) ?: return

        withContext(Dispatchers.IO) {
            try {
                val backupFiles = documentFile.listFiles()
                    .filter { file ->
                        file.isFile &&
                                file.name?.startsWith("stepsy_") == true &&
                                (file.name?.endsWith(".csv") == true || file.name?.endsWith(".json") == true)
                    }
                    .mapNotNull { file ->
                        val name = file.name ?: return@mapNotNull null
                        val extension = if (name.endsWith(".csv")) "csv" else "json"
                        val timestamp = name.removePrefix("stepsy_").removeSuffix(".$extension")
                        val parsedTime = try {
                            when {
                                "-" in timestamp -> {
                                    val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
                                    java.time.LocalDateTime.parse(timestamp, formatter)
                                }
                                else -> {
                                    val formatter = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")
                                    java.time.LocalDate.parse(timestamp, formatter).atStartOfDay()
                                }
                            }.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to parse timestamp from: $name", e)
                            0L
                        }
                        Triple(file, parsedTime, extension)
                    }

                val pools = backupFiles.groupBy { (_, _, extension) -> extension }

                Log.d(TAG, "Found ${backupFiles.size} backup files, retaining $retentionCount per extension")

                for ((_, files) in pools) {
                    val sorted = files.sortedByDescending { (_, timestamp, _) -> timestamp }
                        .map { (file, _, _) -> file }
                    if (sorted.size > retentionCount) {
                        val filesToDelete = sorted.drop(retentionCount)
                        filesToDelete.forEach { file ->
                            try {
                                Log.d(TAG, "Attempting to delete: ${file.name}")
                                val deleted = file.delete()
                                Log.d(TAG, "Deleted old backup ${file.name}: $deleted")
                            } catch (e: Exception) {
                                Log.e(TAG, "Error deleting backup ${file.name}", e)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during backup cleanup", e)
            }
        }
    }

    fun updateNextBackupTimeAfterBackup(context: Context) {
        val frequency = AppPreferences.backupFrequency
        if (frequency <= 0) return

        val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val existing = prefs.getLong("next_backup_time", 0L)
        val nextBackupMillis = if (existing > now) {
            existing
        } else {
            now + BackupScheduler.calculateNextBackupTime(frequency.toLong())
        }
        prefs.edit {
            putLong("next_backup_time", nextBackupMillis)
        }

        Log.d(TAG, "Updated next backup time to: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(nextBackupMillis))}")
    }
}
