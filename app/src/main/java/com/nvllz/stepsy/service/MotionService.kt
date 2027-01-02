package com.nvllz.stepsy.service

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.ResultReceiver
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import android.util.Log
import android.widget.Toast
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import androidx.core.content.ContextCompat
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.MainActivity
import com.nvllz.stepsy.util.Database
import com.nvllz.stepsy.util.Util
import java.util.*
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.GoalNotificationWorker
import com.nvllz.stepsy.util.NotificationChannels
import com.nvllz.stepsy.util.TimedPauseManager
import com.nvllz.stepsy.util.Util.distanceUnit
import com.nvllz.stepsy.util.WidgetManager

internal class MotionService : Service() {
    private var mTodaysSteps: Int = 0
    private var mLastSteps = -1
    private var mCurrentDate: String = ""
    private var mCachedDailyTarget: Int = 0
    private var mCachedShowProgressbar: Boolean = false
    private var receiver: ResultReceiver? = null
    private lateinit var mListener: SensorEventListener
    private lateinit var mNotificationManager: NotificationManager
    private var isCountingPaused = false
    private var goalReachedToday = false
    private lateinit var activityRecognitionManager: ActivityRecognitionManager
    private var mBaseTotal: Long = 0L
    private var mLastNotifiedMilestone: Long = 0L
    private var mCachedVehicleFilter: Boolean = false
    private var mCachedEncouraging: Boolean = false
    private var mCachedHourly: Boolean? = null
    private val mSlots = IntArray(Database.SLOT_COUNT)
    private var mSlotDirty = 0L
    private var mSlotWindowStart = 0L
    private var mSlotWindowEnd = 0L
    private var mSlotWindowSlot = -1
    private var mSlotWindowDate = ""
    private var mImportHold = false
    private var mSensorManager: SensorManager? = null
    private var mCachedLive = false

    // Original Stepsy sensor totals remain independent from Health Connect aggregate/display totals.
    private var mLocalSensorSteps = 0
    private var mLocalSensorDate = ""
    private var lastLocalSensorCacheWriteTime = 0L
    private var healthConnectCoordinator: HealthConnectSyncCoordinator? = null

    private val pauseChannelId = "com.nvllz.stepsy.PAUSE_CHANNEL_ID"
    private val pauseNotificationId = 3844
    private val notificationUpdateInterval: Long
        get() = if (isBatterySavingEnabled(this)) 5_000L else 2_500L
    private var lastNotificationUpdateTime: Long = 0

    override fun onBind(intent: Intent): IBinder? {
        return null
    }

    override fun onCreate() {
        Log.d(TAG, "Creating MotionService")

        isRunning = true
        serviceThread = HandlerThread(TAG)
        serviceThread.start()
        handler = Handler(serviceThread.getLooper())

        startService()

        handler.post {
            Util.refreshDayStartCache()
            MidnightResetReceiver.scheduleNextMidnightAlarm(this@MotionService)
            checkForExistingTimedPause()

            mCurrentDate = AppPreferences.date
            mTodaysSteps = AppPreferences.steps
            mCachedShowProgressbar = AppPreferences.dailyGoalNotificationProgressbar
            isCountingPaused = AppPreferences.isPaused

            if (mCurrentDate.isEmpty()) {
                mCurrentDate = Util.todayDateString()
                mTodaysSteps = Database.getInstance(this@MotionService).getSumSteps(mCurrentDate, mCurrentDate)
                AppPreferences.date = mCurrentDate
            }

            restoreLocalSensorState(mCurrentDate)
            // Rebase the service date before starting the coordinator or registering the sensor.
            rollOverDayIfNeeded()
            // A stored Health Connect checkpoint is only a display starting point. The separate
            // local sensor baseline remains the source for Stepsy's own history and uploads.
            mTodaysSteps = if (AppPreferences.healthConnectReadEnabled &&
                AppPreferences.healthConnectDate == mCurrentDate
            ) AppPreferences.healthConnectSteps else mLocalSensorSteps
            AppPreferences.steps = mTodaysSteps

            refreshCachedSettings(force = true)
            seedSlots()
            recalcBaseTotal()
            mLastNotifiedMilestone = AppPreferences.lastNotifiedMilestone
            if (mLastNotifiedMilestone <= 0L) {
                mLastNotifiedMilestone = Util.MILESTONES.lastOrNull { it <= mBaseTotal + mTodaysSteps } ?: 0L
                AppPreferences.lastNotifiedMilestone = mLastNotifiedMilestone
            }

            goalReachedToday = AppPreferences.dailyGoalNotification
                    && AppPreferences.dailyGoalTarget > 0
                    && mTodaysSteps >= AppPreferences.dailyGoalTarget

            val sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
                ?: throw IllegalStateException("Could not get sensor service")
            val hasSensorPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(this@MotionService, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
            val stepSensor = if (packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_STEP_COUNTER) && hasSensorPermission) {
                sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            } else null

            if (stepSensor != null) {
                Log.d(TAG, "Using step counter sensor")
                mSensorManager = sensorManager
                mListener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        handleEvent(event.values[0].toInt(), event.timestamp)
                    }

                    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
                }
                val registered = sensorManager.registerListener(
                    mListener, stepSensor, SensorManager.SENSOR_DELAY_UI, 1_000_000, handler,
                )
                if (!registered) {
                    mSensorManager = null
                    if (!AppPreferences.healthConnectReadEnabled) {
                        toastOnMain(R.string.no_sensor)
                        stopSelf()
                        return@post
                    }
                    Log.w(TAG, "Could not register the built-in sensor; continuing with Health Connect reading")
                }
            } else if (!AppPreferences.healthConnectReadEnabled) {
                if (packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_STEP_COUNTER) && !hasSensorPermission) {
                    toastOnMain(R.string.step_sensor_permission_required)
                } else {
                    toastOnMain(R.string.no_sensor)
                }
                stopSelf()
                return@post
            } else {
                // A read-only Health Connect setup can still display external step aggregates on
                // devices without a hardware step counter. Local tracking remains untouched.
                Log.i(TAG, "No built-in step counter available; continuing with Health Connect")
            }

            healthConnectCoordinator = HealthConnectSyncCoordinator(
                context = applicationContext,
                handler = handler,
                onAggregateCheckpoint = { date, aggregate, _, liveDeltaDuringRead ->
                    applyHealthConnectCheckpoint(date, aggregate, liveDeltaDuringRead)
                },
                currentLiveSteps = { mTodaysSteps },
                onSyncError = { message, error ->
                    if (error == null) Log.w(TAG, message) else Log.w(TAG, message, error)
                },
            )
            healthConnectCoordinator?.start(
                syncEnabled = AppPreferences.healthConnectEnabled,
                mode = AppPreferences.healthConnectSyncMode,
                intervalMinutes = AppPreferences.healthConnectSyncIntervalMinutes,
                localDate = mCurrentDate,
                localSensorSteps = mLocalSensorSteps,
            )

            if (mSensorManager != null && ::mListener.isInitialized) {
                activityRecognitionManager = ActivityRecognitionManager(
                    this@MotionService,
                    onWalkingStopped = { handler.post { scheduleSensorIdleHealthConnectSync() } },
                    onWalkingStarted = { handler.post { cancelSensorIdleHealthConnectSync() } },
                )
                activityRecognitionManager.start()
            }
        }
    }

    private lateinit var serviceThread: HandlerThread
    private lateinit var handler: Handler
    private val delayedWriteRunnable = Runnable {
        handleStepUpdate(delayedTrigger = true)
    }
    // Fallback for builds/devices where ActivityRecognition does not report a walking-stop event.
    // Flush the current sensor batch after the same idle window, without waiting for the long interval.
    private val sensorIdleHealthConnectSync = Runnable {
        if (AppPreferences.healthConnectWriteEnabled) {
            healthConnectCoordinator?.requestSyncNow(HealthConnectSyncTrigger.ACTIVITY_IDLE)
        }
    }

    private fun scheduleSensorIdleHealthConnectSync() {
        handler.removeCallbacks(sensorIdleHealthConnectSync)
        handler.postDelayed(sensorIdleHealthConnectSync, HealthConnectSyncPolicy.ACTIVITY_IDLE_DELAY_MS)
    }

    private fun cancelSensorIdleHealthConnectSync() {
        handler.removeCallbacks(sensorIdleHealthConnectSync)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isRunning && ::handler.isInitialized) {
            handler.post { updateAllWidgets() }
        }
    }

    private fun handleEvent(value: Int, eventTimestamp: Long) {
        if (!isCountingPaused) {

            refreshCachedSettings()
            val delta = deltaFresh(value)
            if (mCachedVehicleFilter && this::activityRecognitionManager.isInitialized && activityRecognitionManager.isInVehicle) return

            rollOverDayIfNeeded()
            if (delta > 0) {
                if (mLocalSensorDate != mCurrentDate) restoreLocalSensorState(mCurrentDate)
                mLocalSensorSteps = (mLocalSensorSteps.toLong() + delta.toLong())
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                mLocalSensorDate = mCurrentDate
                persistLocalSensorCache(force = false)
                healthConnectCoordinator?.onSensorDelta(delta, eventTimestamp)
                scheduleSensorIdleHealthConnectSync()
            }
            mTodaysSteps = (mTodaysSteps.toLong() + delta.toLong())
                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if (delta > 0 && mCachedHourly == true) recordSlot(eventTimestamp, delta)
            checkMilestones()

            val target = mCachedDailyTarget
            if (target > 0 && mTodaysSteps >= target && !goalReachedToday) {
                goalReachedToday = true
                GoalNotificationWorker.showDailyGoalNotification(this, target)
            }

            if (mCachedEncouraging && !goalReachedToday && target > 0) {
                GoalNotificationWorker.showEncouragingNotification(this, target, mTodaysSteps)
            }

            handleStepUpdate()

            handler.removeCallbacks(delayedWriteRunnable)
            handler.postDelayed(delayedWriteRunnable, dbWriteInterval)
        } else {
            mLastSteps = value
        }
    }

    private var lastPrefReadTime: Long = 0
    private fun refreshCachedSettings(force: Boolean = false) {
        val currentTime = System.currentTimeMillis()
        if (force || currentTime - lastPrefReadTime >= dataStoreWriteInterval) {
            mCachedVehicleFilter = AppPreferences.vehicleFilterEnabled
            mCachedDailyTarget = AppPreferences.dailyGoalTarget
            mCachedEncouraging = AppPreferences.encouragingNotifications
            mCachedHourly = AppPreferences.hourlyBreakdown
            lastPrefReadTime = currentTime

            val liveWanted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && AppPreferences.liveNotification
            if (liveWanted && force) createLiveUpdateNotificationChannel()
            mCachedLive = liveWanted && livePromotable()
        }
    }

    private fun livePromotable(): Boolean =
        runCatching {
            !NotificationChannels.isBlocked(this, STEP_CHANNEL_ID) &&
                    !NotificationChannels.isBlocked(this, LIVE_UPDATE_CHANNEL_ID)
        }.getOrDefault(false)

    private fun deltaFresh(value: Int): Int {
        if (mLastSteps == -1 || value < mLastSteps) {
            mLastSteps = value
            return 0
        }
        val delta = value - mLastSteps
        mLastSteps = value
        return delta
    }

    private fun postStepsNotification() {
        val notification = createStepsNotification(mCachedShowProgressbar, mCachedDailyTarget).build()
        startForeground(FOREGROUND_ID, notification)
        lastNotificationUpdateTime = System.currentTimeMillis()
    }

    private var lastSharedPrefsWriteTime: Long = 0
    private var lastDbWriteTime: Long = 0
    private var lastWidgetUpdateTime: Long = 0

    private val dataStoreWriteInterval: Long
        get() = if (isBatterySavingEnabled(this)) 15_000L else 7_500L
    private val dbWriteInterval: Long
        get() = if (isBatterySavingEnabled(this)) 60_000L else 30_000L
    private val widgetsUpdateInterval: Long
        get() = if (isBatterySavingEnabled(this)) 15_000L else 7_500L

    private fun handleStepUpdate(
        manualStepCountChange: Boolean = false,
        delayedTrigger: Boolean = false,
        forceUpdate: Boolean = false,
    ) {
        val currentTime = System.currentTimeMillis()
        rollOverDayIfNeeded(currentTime)

        if (forceUpdate || (currentTime - lastSharedPrefsWriteTime >= dataStoreWriteInterval && !manualStepCountChange)) {
            AppPreferences.steps = mTodaysSteps
            lastSharedPrefsWriteTime = currentTime
        }

        if (forceUpdate || currentTime - lastDbWriteTime >= dbWriteInterval || manualStepCountChange) {
            if (!mImportHold) {
                Database.getInstance(this).addLocalSensorEntry(mCurrentDate, mLocalSensorSteps)
                persistLocalSensorCache(force = true)
                flushSlots()
            }
            lastDbWriteTime = currentTime
        }

        if (forceUpdate || currentTime - lastWidgetUpdateTime >= widgetsUpdateInterval || delayedTrigger || manualStepCountChange) {
            updateAllWidgets()
            lastWidgetUpdateTime = currentTime
        }

        sendUpdate()
    }

    private fun rollOverDayIfNeeded(currentTime: Long = System.currentTimeMillis()) {
        val todayStr = Util.todayDateString()
        if (todayStr == mCurrentDate) return

        val database = Database.getInstance(this)
        if (!mImportHold) {
            database.addLocalSensorEntry(mCurrentDate, mLocalSensorSteps)
            persistLocalSensorCache(force = true)
            flushSlots()
        }

        lastDbWriteTime = currentTime
        mCurrentDate = todayStr
        restoreLocalSensorState(todayStr)
        val localSteps = mLocalSensorSteps
        val hasCurrentHealthCheckpoint = AppPreferences.healthConnectReadEnabled &&
            AppPreferences.healthConnectDate == todayStr
        mTodaysSteps = if (hasCurrentHealthCheckpoint) AppPreferences.healthConnectSteps else localSteps
        val isNewDay = localSteps == 0

        if (todayStr > AppPreferences.date) {
            if (isNewDay) {
                goalReachedToday = false
                GoalNotificationWorker.resetEncouragingNotificationFlags()
            } else {
                val target = AppPreferences.dailyGoalTarget
                goalReachedToday = target > 0 && mTodaysSteps >= target
            }
        } else {
            val target = AppPreferences.dailyGoalTarget
            goalReachedToday = target > 0 && mTodaysSteps >= target
        }

        seedSlots()
        AppPreferences.date = mCurrentDate
        AppPreferences.steps = mTodaysSteps
        recalcBaseTotal()
        checkMilestones()
        lastSharedPrefsWriteTime = currentTime.also { lastDbWriteTime = it }
        healthConnectCoordinator?.requestSyncNow(HealthConnectSyncTrigger.APP_OPEN)
    }

    /**
     * Restore only original Stepsy sensor data. If a day is known to contain an imported Health
     * Connect aggregate and has no separate local row/cache, return a zero live baseline without
     * copying the imported aggregate into the local history.
     */
    private fun restoreLocalSensorState(date: String) {
        mLocalSensorDate = date
        if (AppPreferences.builtInSensorDate == date) {
            mLocalSensorSteps = AppPreferences.builtInSensorSteps
            return
        }
        val database = Database.getInstance(this)
        val local = runCatching { database.loadLocalSensorStepsForDate(date) }
            .onFailure { Log.w(TAG, "Could not restore Stepsy's local sensor total for $date", it) }
            .getOrNull()
        val hasStoredLocalHistory = runCatching { database.hasLocalSensorHistoryForDate(date) }
            .onFailure { Log.w(TAG, "Could not inspect local history presence for $date", it) }
            .getOrDefault(true)
        val isImportedDate = runCatching { database.hasHealthConnectReadDate(date) }
            .onFailure { Log.w(TAG, "Could not inspect Health Connect provenance for $date", it) }
            .getOrDefault(true)

        // Older versions may have the current local total in preferences before a daily History
        // row has been committed. Reuse it only when no local row exists and this date was never
        // marked as a Health Connect import; never turn an imported aggregate into sensor data.
        mLocalSensorSteps = when {
            local == null -> 0
            local > 0 || hasStoredLocalHistory || isImportedDate -> local
            HealthConnectSyncPolicy.mayUseDisplayedTotalAsLocalFallback(
                appDateMatches = AppPreferences.date == date,
                healthConnectReadEnabled = AppPreferences.healthConnectReadEnabled,
                healthConnectCheckpointDateMatches = AppPreferences.healthConnectDate == date,
            ) -> AppPreferences.steps.coerceAtLeast(0)
            else -> local
        }
        if (local != null) persistLocalSensorCache(force = true)
    }

    private fun persistLocalSensorCache(force: Boolean) {
        if (mLocalSensorDate.isEmpty()) return
        val now = System.currentTimeMillis()
        if (force || now - lastLocalSensorCacheWriteTime >= dataStoreWriteInterval) {
            AppPreferences.builtInSensorDate = mLocalSensorDate
            AppPreferences.builtInSensorSteps = mLocalSensorSteps.coerceAtLeast(0)
            lastLocalSensorCacheWriteTime = now
        }
    }

    /** Reconcile the visible total only; local sensor history remains separately stored. */
    private fun applyHealthConnectCheckpoint(date: String, aggregate: Int, liveDeltaDuringRead: Int) {
        val today = Util.todayDateString()
        if (date != today) return
        if (mCurrentDate != today) rollOverDayIfNeeded()
        if (mCurrentDate != today) return

        // Record provenance before persisting the visible total. If the service restarts before
        // a local sensor row exists, AppPreferences.steps must not be mistaken for Stepsy data.
        runCatching { Database.getInstance(this).markHealthConnectReadDate(date) }
            .onFailure { Log.w(TAG, "Could not mark today's Health Connect checkpoint as imported", it) }

        val previousSteps = mTodaysSteps
        // A successful checkpoint is authoritative. Local sensor deltas continue updating the
        // live counter between checkpoints, but must not be added here because Health Connect may
        // already contain the phone's independently recorded steps for the same interval.
        mTodaysSteps = HealthConnectSyncPolicy.totalFromAggregateAndLiveDelta(
            aggregateSteps = aggregate,
            liveDelta = liveDeltaDuringRead,
        )
        AppPreferences.healthConnectDate = date
        // Store only the fixed Health Connect checkpoint. The in-flight live delta remains local
        // and provisional until the next successful checkpoint reconciles it.
        AppPreferences.healthConnectSteps = aggregate.coerceAtLeast(0)

        val target = mCachedDailyTarget
        if (target > 0 && mTodaysSteps >= target && previousSteps < target && !goalReachedToday) {
            goalReachedToday = true
            GoalNotificationWorker.showDailyGoalNotification(this, target)
        } else {
            goalReachedToday = target > 0 && mTodaysSteps >= target
        }
        checkMilestones()
        handleStepUpdate(forceUpdate = true)
    }

    private fun updateAllWidgets() {
        WidgetManager.updateAllWidgets(
            context = applicationContext,
            steps = mTodaysSteps,
            immediate = true
        )
    }

    private fun sendUpdate() {
        sendBroadcast(Intent("com.nvllz.stepsy.STATE_UPDATE").setPackage(packageName))

        if (isCountingPaused) {
            if (TimedPauseManager.shouldResumeCounting(this)) {
                resumeCountingAutomatically()
                return
            }
            sendPauseNotification()
            sendBundleUpdate(true)
            return
        }

        val currentTime = System.currentTimeMillis()
        if (currentTime - lastNotificationUpdateTime >= notificationUpdateInterval) {
            postStepsNotification()
        }

        sendBundleUpdate(false)
    }

    private fun formatString(context: Context, @StringRes id: Int, vararg args: Any?): String =
        runCatching { context.getString(id).format(Locale.getDefault(), *args) }.getOrElse {
            val en = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
            ).getString(id)
            runCatching { en.format(Locale.getDefault(), *args) }.getOrDefault("")
        }

    private fun createStepsNotification(
        showProgressbar: Boolean = AppPreferences.dailyGoalNotificationProgressbar,
        dailyTarget: Int = AppPreferences.dailyGoalTarget
    ): NotificationCompat.Builder {

        val formattedSteps = Util.formatSteps(mTodaysSteps)
        val formattedTarget = Util.formatSteps(dailyTarget)
        val promoted = mCachedLive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

        val stepsPlural = resources.getQuantityString(R.plurals.steps_formatted, mTodaysSteps, formattedSteps)
        val stepsWord = resources.getQuantityString(R.plurals.steps_word, mTodaysSteps)
        val stepGoalPercentage = (mTodaysSteps.toFloat() / dailyTarget * 100).toInt()

        val notificationTextProgress = formatString(this, R.string.notification_step_goal_progress,
            Util.stepsToDistance(mTodaysSteps), distanceUnit(), Util.stepsToCalories(mTodaysSteps))

        val notificationTitleRaw = formatString(this, R.string.notification_step_count_raw,
            stepsPlural, Util.stepsToDistance(mTodaysSteps), distanceUnit())

        val liveDistanceText = String.format(Locale.getDefault(), "%.2f %s",
            Util.stepsToDistance(mTodaysSteps), distanceUnit())

        val notificationTitleProgress = formatString(this, R.string.notification_step_goal_progress_title,
            formattedSteps, formattedTarget, stepsWord, stepGoalPercentage)

        val pausePendingIntent = PendingIntent.getService(
            this, 1,
            Intent(this, MotionService::class.java).apply { action = ACTION_PAUSE_COUNTING },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationPendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, if (promoted) LIVE_UPDATE_CHANNEL_ID else STEP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(notificationPendingIntent)
            .setAutoCancel(false)
            .setGroup("com.nvllz.stepsy.STEP_GROUP")
            .addAction(R.drawable.ic_notification, getString(R.string.action_pause), pausePendingIntent)
            .apply {
                if (showProgressbar && dailyTarget > 0) {
                    val progress = stepGoalPercentage.coerceIn(0, 100)
                    if (progress < 100) {
                        setContentTitle(notificationTitleProgress)
                        setContentText(notificationTextProgress)
                        setProgress(100, progress, false)
                    } else {
                        setContentTitle(notificationTitleRaw)
                        setContentText(getString(R.string.notification_step_goal_completed))
                    }
                } else {
                    if (promoted) {
                        setContentTitle("$formattedSteps $stepsWord")
                        setContentText(liveDistanceText)
                    } else setContentText(notificationTitleRaw)
                }
            }

        if (promoted) {
            builder.setOngoing(true)
            runCatching {
                builder.setRequestPromotedOngoing(true)
                builder.setShortCriticalText(formattedSteps)
                if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
                    builder.addExtras(Bundle().apply {
                        if (Build.VERSION.SDK_INT >= SAMSUNG_CARD_LANE_SDK) {
                            putInt("android.ongoingActivityNoti.style", 1)
                            putString("android.ongoingActivityNoti.primaryInfo", "$formattedSteps $stepsWord")
                            putString("android.ongoingActivityNoti.secondaryInfo", liveDistanceText)
                        } else {
                            putBoolean("android.ongoingActivityNoti.automation", true)
                            putString("android.ongoingActivityNoti.automationPackage", packageName)
                        }
                    })
                }
            }
        }

        return builder
    }

    private fun sendBundleUpdate(paused: Boolean = false) {
        receiver?.let {
            val bundle = Bundle().apply {
                putInt(KEY_STEPS, mTodaysSteps)
                if (paused) putBoolean(KEY_IS_PAUSED, true)
            }
            it.send(0, bundle)
        }
    }

    private fun sendPauseNotification() {
        val pauseNotification = createPauseNotificationBuilder().build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(pauseNotificationId, pauseNotification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        } else {
            startForeground(pauseNotificationId, pauseNotification)
        }
    }

    fun isBatterySavingEnabled(context: Context): Boolean {
        val powerManager = context.getSystemService(POWER_SERVICE) as PowerManager
        return powerManager.isPowerSaveMode
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "Received start id $startId: $intent")
        handler.post { handleStartCommand(intent) }
        return START_STICKY
    }

    private fun toastOnMain(resId: Int) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleStartCommand(intent: Intent?) {
        intent?.let {
            when (it.action) {
                ACTION_HEALTH_CONNECT_SETTINGS_CHANGED -> {
                    refreshCachedSettings(force = true)
                    healthConnectCoordinator?.configure(
                        syncEnabled = AppPreferences.healthConnectEnabled,
                        mode = AppPreferences.healthConnectSyncMode,
                        intervalMinutes = AppPreferences.healthConnectSyncIntervalMinutes,
                        localDate = mCurrentDate,
                        localSensorSteps = mLocalSensorSteps,
                        syncNow = true,
                    )
                    if (::activityRecognitionManager.isInitialized) {
                        activityRecognitionManager.stop()
                        activityRecognitionManager.start()
                    }
                    return
                }
                ACTION_HEALTH_CONNECT_INTERVAL_CHANGED -> {
                    refreshCachedSettings(force = true)
                    healthConnectCoordinator?.configure(
                        syncEnabled = AppPreferences.healthConnectEnabled,
                        mode = AppPreferences.healthConnectSyncMode,
                        intervalMinutes = AppPreferences.healthConnectSyncIntervalMinutes,
                        localDate = mCurrentDate,
                        localSensorSteps = mLocalSensorSteps,
                        syncNow = false,
                    )
                    return
                }
                ACTION_FLUSH_HEALTH_CONNECT -> {
                    healthConnectCoordinator?.requestSyncNow(HealthConnectSyncTrigger.APP_OPEN)
                    return
                }
                ACTION_SUBSCRIBE -> receiver = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    it.getParcelableExtra(MainActivity.RECEIVER_TAG, ResultReceiver::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    it.getParcelableExtra(MainActivity.RECEIVER_TAG)
                }
                ACTION_PAUSE_COUNTING -> {
                    isCountingPaused = true

                    val isTimedPause = it.getBooleanExtra("TIMED_PAUSE", false)
                    if (isTimedPause) {
                        val endTime = it.getLongExtra("END_TIME", 0L)
                        val durationMinutes = it.getIntExtra("DURATION_MINUTES", 0)

                        if (endTime > System.currentTimeMillis()) {
                            TimedPauseManager.setPauseEndTime(this, endTime, durationMinutes)
                            startTimedPauseMonitoring()
                        } else {
                            stopTimedPauseMonitoring()
                            TimedPauseManager.clearPauseEndTime(this)
                        }
                    } else {
                        stopTimedPauseMonitoring()
                        TimedPauseManager.clearPauseEndTime(this)
                        if (!it.getBooleanExtra(EXTRA_SUPPRESS_TOAST, false)) {
                            toastOnMain(R.string.step_counting_paused)
                        }
                    }
                }
                ACTION_RESUME_COUNTING -> {
                    isCountingPaused = false
                    stopTimedPauseMonitoring()
                    TimedPauseManager.clearPauseEndTime(this)
                    if (!it.getBooleanExtra(EXTRA_SUPPRESS_TOAST, false)) {
                        toastOnMain(R.string.step_counting_resumed)
                    }
                }
                ACTION_TIMED_PAUSE_END -> {
                    resumeCountingAutomatically()
                    return
                }
                "UPDATE_NOTIFICATION" -> {
                    Util.refreshDayStartCache()
                    MidnightResetReceiver.scheduleNextMidnightAlarm(this@MotionService)
                    refreshCachedSettings(force = true)
                    mCachedShowProgressbar = intent.getBooleanExtra("show_progressbar", mCachedShowProgressbar)
                    mCachedDailyTarget = intent.getIntExtra("daily_target", mCachedDailyTarget)

                    if (intent.getBooleanExtra("clear_hourly", false)) {
                        mSlots.fill(0)
                        mSlotDirty = 0L
                        invalidateSlotWindow()
                        runCatching { Database.getInstance(this).clearAllHourly() }
                            .onFailure { Log.w(TAG, "Failed to clear hourly data", it) }
                    }

                    if (!isCountingPaused) {
                        val builder = createStepsNotification(mCachedShowProgressbar, mCachedDailyTarget)
                        startForeground(FOREGROUND_ID, builder.build())
                    }
                    return
                }
                ACTION_IMPORT_HOLD -> {
                    mImportHold = intent.getBooleanExtra(EXTRA_IMPORT_HOLD, false)
                    if (mImportHold) {
                        mSlotDirty = 0L
                        invalidateSlotWindow()
                    }
                    return
                }
            }

            AppPreferences.isPaused = isCountingPaused

            if (it.hasExtra("FORCE_UPDATE")) {
                mTodaysSteps = it.getIntExtra(KEY_STEPS, mTodaysSteps)
                val dateExtra = it.getStringExtra(KEY_DATE)
                if (!dateExtra.isNullOrEmpty()) mCurrentDate = dateExtra
                if (it.hasExtra(KEY_STEPS) || isCountingPaused) mLastSteps = -1
                if (it.hasExtra(KEY_STEPS)) {
                    mImportHold = false
                }
                AppPreferences.steps = mTodaysSteps
                AppPreferences.date = mCurrentDate
                if (it.hasExtra(KEY_STEPS)) {
                    // FORCE_UPDATE with a step value is used by backup import and debug data
                    // replacement. Its supplied value is Stepsy-owned input, not an HC aggregate.
                    mLocalSensorDate = mCurrentDate
                    mLocalSensorSteps = mTodaysSteps.coerceAtLeast(0)
                    persistLocalSensorCache(force = true)
                    seedSlots()
                    mLastNotifiedMilestone = AppPreferences.lastNotifiedMilestone
                    goalReachedToday = AppPreferences.dailyGoalNotification
                            && AppPreferences.dailyGoalTarget > 0
                            && mTodaysSteps >= AppPreferences.dailyGoalTarget
                }
                handleStepUpdate()
                recalcBaseTotal()
                checkMilestones()
            }

            if (it.hasExtra("MANUAL_STEP_COUNT_CHANGE")) {
                val newSteps = it.getIntExtra(KEY_STEPS, mTodaysSteps)
                val diff = newSteps - mTodaysSteps
                if (diff != 0) {
                    val minute = Util.dateAndMinuteFor(System.currentTimeMillis()).second
                    runCatching { Database.getInstance(this).addAdjust(mCurrentDate, minute, diff) }
                        .onFailure { Log.w(TAG, "Failed to record manual step adjustment", it) }
                    mLocalSensorDate = mCurrentDate
                    mLocalSensorSteps = (mLocalSensorSteps.toLong() + diff.toLong())
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                    persistLocalSensorCache(force = true)
                    if (diff > 0) healthConnectCoordinator?.onManualStepsAdded(mCurrentDate, diff)
                }
                mTodaysSteps = newSteps
                mLastSteps = -1
                AppPreferences.steps = mTodaysSteps
                checkMilestones()
                handleStepUpdate(manualStepCountChange = true)
            }

            sendUpdate()
        }
    }

    private fun startService() {
        mNotificationManager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
            ?: throw IllegalStateException("Could not get notification service")

        createStepNotificationChannel()
        createPauseNotificationChannel()

        if (isCountingPaused) {
            val pauseNotification = createPauseNotificationBuilder().build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(pauseNotificationId, pauseNotification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            } else {
                startForeground(pauseNotificationId, pauseNotification)
            }
        } else {
            val stepNotification = createStepsNotification(mCachedShowProgressbar, mCachedDailyTarget).build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(FOREGROUND_ID, stepNotification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            } else {
                startForeground(FOREGROUND_ID, stepNotification)
            }
        }
    }

    private fun createPauseNotificationBuilder(): NotificationCompat.Builder {
        val resumeIntent = Intent(this, MotionService::class.java).apply {
            action = ACTION_RESUME_COUNTING
        }

        val resumePendingIntent = PendingIntent.getService(
            this, 0, resumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notificationText = if (TimedPauseManager.isTimedPauseActive(this)) {
            TimedPauseManager.getRemainingTimeText(this) ?: getString(R.string.notification_step_counting_paused)
        } else {
            getString(R.string.notification_step_counting_paused)
        }

        return NotificationCompat.Builder(this, pauseChannelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentText(notificationText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notificationText))
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_notification, getString(R.string.action_resume), resumePendingIntent)
    }

    private fun createStepNotificationChannel() {
        if (mNotificationManager.getNotificationChannel(STEP_CHANNEL_ID) == null) {
            val stepNotificationChannel = NotificationChannel(
                STEP_CHANNEL_ID,
                getString(R.string.notification_category_steps_day),
                NotificationManager.IMPORTANCE_MIN
            )
            stepNotificationChannel.description = getString(R.string.notification_description_steps_day)
            mNotificationManager.createNotificationChannel(stepNotificationChannel)
        }
    }

    private fun createLiveUpdateNotificationChannel() {
        if (mNotificationManager.getNotificationChannel(LIVE_UPDATE_CHANNEL_ID) == null) {
            val liveUpdateNotificationChannel = NotificationChannel(
                LIVE_UPDATE_CHANNEL_ID,
                getString(R.string.notification_category_live_update),
                NotificationManager.IMPORTANCE_LOW
            )
            liveUpdateNotificationChannel.description = getString(R.string.notification_description_live_update)
            liveUpdateNotificationChannel.setShowBadge(false)
            mNotificationManager.createNotificationChannel(liveUpdateNotificationChannel)
        }
    }

    private fun createPauseNotificationChannel() {
        if (mNotificationManager.getNotificationChannel(pauseChannelId) == null) {
            val pauseNotificationChannel = NotificationChannel(
                pauseChannelId,
                getString(R.string.notification_category_counting_paused),
                NotificationManager.IMPORTANCE_DEFAULT
            )
            pauseNotificationChannel.description = getString(R.string.notification_description_paused)
            mNotificationManager.createNotificationChannel(pauseNotificationChannel)
        }
    }

    private fun startTimedPauseMonitoring() {
        stopTimedPauseMonitoring()

        val endTime = TimedPauseManager.getPauseEndTime(this)
        val now = System.currentTimeMillis()

        if (endTime <= now) {
            resumeCountingAutomatically()
            return
        }

        val pi = PendingIntent.getBroadcast(
            this, PAUSE_ALARM_REQ,
            Intent(this, TimedPauseReceiver::class.java)
                .setAction(ACTION_TIMED_PAUSE_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val am = getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endTime, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endTime, pi)
        }
    }

    private fun resumeCountingAutomatically() {
        TimedPauseManager.clearPauseEndTime(this@MotionService)
        isCountingPaused = false

        AppPreferences.isPaused = false

        mLastSteps = -1

        mNotificationManager.cancel(pauseNotificationId)

        sendUpdate()
        toastOnMain(R.string.step_counting_resumed_auto)

        stopTimedPauseMonitoring()
    }

    private fun stopTimedPauseMonitoring() {
        val pi = PendingIntent.getBroadcast(
            this, PAUSE_ALARM_REQ,
            Intent(this, TimedPauseReceiver::class.java)
                .setAction(ACTION_TIMED_PAUSE_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        getSystemService(AlarmManager::class.java).cancel(pi)
    }

    private fun checkForExistingTimedPause() {
        if (TimedPauseManager.isTimedPauseActive(this)) {
            isCountingPaused = true
            startTimedPauseMonitoring()
        } else if (TimedPauseManager.shouldResumeCounting(this)) {
            resumeCountingAutomatically()
        }
    }

    private fun recordSlot(eventTimestampNanos: Long, delta: Int) {
        val now = System.currentTimeMillis()
        val age = (SystemClock.elapsedRealtimeNanos() - eventTimestampNanos) / 1_000_000L
        val eventMs = if (age < 0 || age > MAX_EVENT_AGE_MS) now else now - age
        val slot = slotFor(eventMs)
        mSlots[slot] += delta
        mSlotDirty = mSlotDirty or (1L shl slot)
    }

    private fun slotFor(eventMs: Long): Int {
        if (mSlotWindowDate == mCurrentDate && eventMs >= mSlotWindowStart && eventMs < mSlotWindowEnd) {
            return mSlotWindowSlot
        }
        val start = Calendar.getInstance().apply {
            timeInMillis = eventMs
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val end = (start.clone() as Calendar).apply { add(Calendar.HOUR_OF_DAY, 1) }
        val (date, minute) = Util.dateAndMinuteFor(eventMs)
        mSlotWindowStart = start.timeInMillis
        mSlotWindowEnd = end.timeInMillis
        mSlotWindowDate = mCurrentDate
        mSlotWindowSlot = when {
            date == mCurrentDate -> (minute / Database.SLOT_MINUTES).coerceIn(0, Database.SLOT_COUNT - 1)
            date > mCurrentDate   -> Database.SLOT_COUNT - 1
            else                  -> 0
        }
        return mSlotWindowSlot
    }

    private fun invalidateSlotWindow() {
        mSlotWindowStart = 0L
        mSlotWindowEnd = 0L
        mSlotWindowSlot = -1
        mSlotWindowDate = ""
    }

    private fun flushSlots() {
        if (mSlotDirty == 0L || mCachedHourly != true) return
        val dirty = mSlotDirty
        runCatching { Database.getInstance(this).saveSlots(mCurrentDate, mSlots, dirty) }
            .onSuccess { mSlotDirty = mSlotDirty and dirty.inv() }
            .onFailure { Log.w(TAG, "Failed to save hourly slots", it) }
    }

    private fun seedSlots() {
        val loaded = runCatching { Database.getInstance(this).loadSlots(mCurrentDate) }
            .onFailure { Log.w(TAG, "Failed to load hourly slots", it) }
            .getOrDefault(IntArray(Database.SLOT_COUNT))
        loaded.copyInto(mSlots)
        mSlotDirty = 0L
        invalidateSlotWindow()
    }

    private fun recalcBaseTotal() {
        val tracked = mCurrentDate.ifEmpty { Util.todayDateString() }
        mBaseTotal = Database.getInstance(this).totalStepsExcluding(tracked)
        AppPreferences.baseTotalSteps = mBaseTotal
    }

    private fun checkMilestones() {
        val total = mBaseTotal + mTodaysSteps
        val crossed = Util.MILESTONES.lastOrNull { it > mLastNotifiedMilestone && it <= total } ?: return

        mLastNotifiedMilestone = crossed
        AppPreferences.lastNotifiedMilestone = crossed
        if (AppPreferences.milestoneNotificationsEnabled) {
            GoalNotificationWorker.showMilestoneNotification(this, crossed)
        }
    }

    override fun onDestroy() {
        isRunning = false
        stopTimedPauseMonitoring()
        MidnightResetReceiver.cancelMidnightAlarm(this)
        if (::handler.isInitialized) {
            // A shutdown must persist pending batches, not trigger a last-moment upload.
            handler.removeCallbacks(sensorIdleHealthConnectSync)
            val finished = CountDownLatch(1)
            if (handler.post {
                    healthConnectCoordinator?.close() // Persists pending batches; does not upload.
                    persistLocalSensorCache(force = true)
                    if (!mImportHold && mCurrentDate.isNotEmpty()) {
                        runCatching {
                            Database.getInstance(this@MotionService).addLocalSensorEntry(mCurrentDate, mLocalSensorSteps)
                            flushSlots()
                        }.onFailure { Log.w(TAG, "Could not persist local sensor history on shutdown", it) }
                    }
                    finished.countDown()
                }
            ) {
                runCatching { finished.await(2, TimeUnit.SECONDS) }
            } else {
                healthConnectCoordinator?.close()
            }
        } else {
            healthConnectCoordinator?.close()
        }
        if (::mListener.isInitialized) mSensorManager?.unregisterListener(mListener)
        if (::activityRecognitionManager.isInitialized) activityRecognitionManager.stop()
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
        if (::serviceThread.isInitialized) serviceThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private val TAG = MotionService::class.java.simpleName
        internal const val ACTION_SUBSCRIBE = "ACTION_SUBSCRIBE"
        internal const val KEY_STEPS = "STEPS"
        internal const val KEY_DATE = "DATE"
        internal const val KEY_IS_PAUSED = "IS_PAUSED"
        internal const val ACTION_PAUSE_COUNTING = "com.nvllz.stepsy.action.PAUSE_COUNTING"
        internal const val ACTION_RESUME_COUNTING = "com.nvllz.stepsy.action.RESUME_COUNTING"
        internal const val ACTION_TIMED_PAUSE_END = "com.nvllz.stepsy.action.TIMED_PAUSE_END"
        internal const val EXTRA_SUPPRESS_TOAST = "SUPPRESS_TOAST"
        internal const val ACTION_IMPORT_HOLD = "com.nvllz.stepsy.action.IMPORT_HOLD"
        internal const val EXTRA_IMPORT_HOLD = "IMPORT_HOLD"
        internal const val ACTION_HEALTH_CONNECT_SETTINGS_CHANGED = "com.nvllz.stepsy.action.HEALTH_CONNECT_SETTINGS_CHANGED"
        internal const val ACTION_HEALTH_CONNECT_INTERVAL_CHANGED = "com.nvllz.stepsy.action.HEALTH_CONNECT_INTERVAL_CHANGED"
        internal const val ACTION_FLUSH_HEALTH_CONNECT = "com.nvllz.stepsy.action.FLUSH_HEALTH_CONNECT"
        @Volatile internal var isRunning = false
        private const val PAUSE_ALARM_REQ = 4201
        private const val FOREGROUND_ID = 3843
        private const val MAX_EVENT_AGE_MS = 12L * 60L * 60L * 1000L
        internal const val STEP_CHANNEL_ID = "com.nvllz.stepsy.STEP_CHANNEL_ID"
        internal const val LIVE_UPDATE_CHANNEL_ID = "com.nvllz.stepsy.LIVE_UPDATE_CHANNEL_ID"
        private const val SAMSUNG_CARD_LANE_SDK = 37
    }
}