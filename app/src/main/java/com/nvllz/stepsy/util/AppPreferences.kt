package com.nvllz.stepsy.util

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.nvllz.stepsy.ui.theme.TintMode
import com.nvllz.stepsy.util.Util.UnitSystem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.Calendar
import com.nvllz.stepsy.BuildConfig
import com.nvllz.stepsy.service.HealthConnectSyncMode
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_preferences")

object AppPreferences {
    const val DEFAULT_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES = 15
    const val MIN_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES = 1
    const val MAX_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES = 1_440

    object PreferenceKeys {
        val STEPS                                = intPreferencesKey("STEPS")
        val DATE                                 = stringPreferencesKey("DATE")
        val THEME                                = stringPreferencesKey("theme")
        val ACCENT_COLOR                         = stringPreferencesKey("accent_color")
        val TINT_BACKGROUND                      = booleanPreferencesKey("tint_background")
        val TINT_MODE                            = stringPreferencesKey("tint_mode")
        val HEIGHT                               = stringPreferencesKey("height")
        val WEIGHT                               = stringPreferencesKey("weight")
        val STEP_LENGTH                          = floatPreferencesKey("step_length")
        val UNIT_SYSTEM                          = stringPreferencesKey("unit_system")
        val DATE_FORMAT                          = stringPreferencesKey("date_format")
        val FIRST_DAY_OF_WEEK                    = stringPreferencesKey("first_day_of_week")
        val DAY_START_HOUR                       = intPreferencesKey("day_start_hour")
        val DAY_START_PREV_HOUR                  = intPreferencesKey("day_start_prev_hour")
        val DAY_START_SWITCH_MS                  = longPreferencesKey("day_start_switch_ms")
        val APP_VERSION_CODE                     = intPreferencesKey("app_version_code")
        val VEHICLE_FILTER_ENABLED               = booleanPreferencesKey("vehicle_filter_enabled")
        val HOURLY_BREAKDOWN                     = booleanPreferencesKey("hourly_breakdown")
        val BACKUP_LOCATION_URI                  = stringPreferencesKey("backup_location_uri")
        val BACKUP_FREQUENCY                     = stringPreferencesKey("backup_frequency")
        val BACKUP_RETENTION_COUNT               = intPreferencesKey("backup_retention")
        val DAILY_GOAL_NOTIFICATION              = booleanPreferencesKey("daily_goal_notification")
        val DAILY_GOAL_TARGET                    = intPreferencesKey("daily_goal_target")
        val DAILY_GOAL_NOTIFICATION_PROGRESSBAR  = booleanPreferencesKey("daily_goal_notification_progressbar")
        val LIVE_NOTIFICATION                    = booleanPreferencesKey("live_notification")
        val ENCOURAGING_NOTIFICATIONS            = booleanPreferencesKey("encouraging_notifications")
        val ENCOURAGING_THRESHOLDS               = stringSetPreferencesKey("encouraging_thresholds")
        val ENCOURAGING_STATE                    = stringPreferencesKey("encouraging_state")
        val BASE_TOTAL_STEPS                     = longPreferencesKey("base_total_steps")
        val LAST_NOTIFIED_MILESTONE              = longPreferencesKey("last_notified_milestone")
        val MILESTONE_NOTIFICATIONS_ENABLED      = booleanPreferencesKey("milestone_notifications_enabled")
        val IS_PAUSED                            = booleanPreferencesKey("is_paused")
        val LAST_SEEN_ANNOUNCEMENT_VERSION       = intPreferencesKey("last_seen_announcement_version")
        val STAR_PROMPT_HANDLED                  = booleanPreferencesKey("star_prompt_handled")
        val LAST_PROMPT_SHOWN_MS                 = longPreferencesKey("last_prompt_shown_ms")
        val HINTS_SEEN                           = stringSetPreferencesKey("hints_seen")
        val HINTS_DISABLED                       = booleanPreferencesKey("hints_disabled")
        val ONBOARDING_COMPLETED                 = booleanPreferencesKey("onboarding_completed")
        val SETUP_CARD_DISMISSED                 = stringSetPreferencesKey("setup_card_dismissed")
        val HEALTH_CONNECT_ENABLED               = booleanPreferencesKey("health_connect_enabled")
        val HEALTH_CONNECT_GLOBAL_SYNC_ENABLED   = booleanPreferencesKey("health_connect_global_sync_enabled")
        val HEALTH_CONNECT_SYNC_MODE             = stringPreferencesKey("health_connect_sync_mode")
        val STEP_DATA_SOURCE                     = stringPreferencesKey("step_data_source")
        val HEALTH_CONNECT_WAS_CONNECTED         = booleanPreferencesKey("health_connect_was_connected")
        val HEALTH_CONNECT_STEPS                 = intPreferencesKey("health_connect_steps")
        val HEALTH_CONNECT_DATE                  = stringPreferencesKey("health_connect_date")
        val HEALTH_CONNECT_READ_ENABLED          = booleanPreferencesKey("health_connect_read_enabled")
        val HEALTH_CONNECT_WRITE_ENABLED         = booleanPreferencesKey("health_connect_write_enabled")
        val HEALTH_CONNECT_SYNC_INTERVAL_MINUTES = intPreferencesKey("health_connect_sync_interval_minutes")
        // Retained only as a legacy key; manual additions now follow WRITE_ENABLED.
        val HEALTH_CONNECT_MANUAL_SYNC_ENABLED   = booleanPreferencesKey("health_connect_manual_sync_enabled")
        val HEALTH_CONNECT_OLD_DATA_UPLOADED     = booleanPreferencesKey("health_connect_old_data_uploaded")
        val HEALTH_CONNECT_HISTORY_SYNC_REQUESTED = booleanPreferencesKey("health_connect_history_sync_requested")
        val HEALTH_CONNECT_HISTORY_SYNC_STATUS = stringPreferencesKey("health_connect_history_sync_status")
        val HEALTH_CONNECT_HISTORY_SYNC_ERROR = stringPreferencesKey("health_connect_history_sync_error")
        val BUILT_IN_SENSOR_STEPS                = intPreferencesKey("built_in_sensor_steps")
        val BUILT_IN_SENSOR_DATE                 = stringPreferencesKey("built_in_sensor_date")
    }

    val EXPORT_EXCLUDED_KEYS: Set<String> = setOf(
        "STEPS", "DATE", "base_total_steps", "last_notified_milestone",
        "encouraging_state", "is_paused", "app_version_code", "onboarding_completed",
        "setup_card_dismissed", "last_seen_announcement_version", "star_prompt_handled",
        "last_prompt_shown_ms", "hints_seen", "hints_disabled",
        "backup_location_uri", "backup_frequency", "backup_retention",
        "day_start_prev_hour", "day_start_switch_ms",
        "health_connect_enabled", "health_connect_global_sync_enabled", "health_connect_sync_mode",
        "step_data_source", "health_connect_was_connected", "health_connect_steps", "health_connect_date",
        "health_connect_read_enabled", "health_connect_write_enabled", "health_connect_sync_interval_minutes",
        "health_connect_manual_sync_enabled", "health_connect_old_data_uploaded",
        "health_connect_history_sync_requested", "health_connect_history_sync_status",
        "health_connect_history_sync_error",
        "built_in_sensor_steps", "built_in_sensor_date",
    )

    lateinit var dataStore: DataStore<Preferences>
        private set

    fun init(context: Context) {
        if (!::dataStore.isInitialized) {
            dataStore = context.appDataStore
        }
        runBlocking {
            settleOnboardingState(context)
            updateAppVersion()
            stepDataStoreMigration(context)
        }
    }

    private fun updateAppVersion() {
        val currentVersionCode = BuildConfig.VERSION_CODE
        runBlocking {
            if (dataStore.data.first()[PreferenceKeys.APP_VERSION_CODE] != currentVersionCode) {
                dataStore.edit { it[PreferenceKeys.APP_VERSION_CODE] = currentVersionCode }
            }
        }
    }

    private suspend fun settleOnboardingState(context: Context) {
        val prefs = dataStore.data.first()
        if (prefs[PreferenceKeys.ONBOARDING_COMPLETED] != null) return
        val upgrade = prefs[PreferenceKeys.APP_VERSION_CODE] != null ||
            prefs[PreferenceKeys.STEPS] != null ||
            legacyPreferences(context).contains("STEPS")
        dataStore.edit {
            it[PreferenceKeys.ONBOARDING_COMPLETED] = upgrade
            if (upgrade) it[PreferenceKeys.SETUP_CARD_DISMISSED] = setOf("battery", "notifications")
        }
    }

    fun stepsFlow(): Flow<Int> = dataStore.data.map { it[PreferenceKeys.STEPS] ?: 0 }

    var steps: Int
        get() = runBlocking { stepsFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.STEPS] = value } }

    fun isPausedFlow(): Flow<Boolean> = dataStore.data.map { it[PreferenceKeys.IS_PAUSED] ?: false }

    var isPaused: Boolean
        get() = runBlocking { isPausedFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.IS_PAUSED] = value } }

    /**
     * New installations keep Health Connect fully opt-in. Existing installations retain the
     * prior explicit read/write opt-in so rebasing does not unexpectedly disable their setup.
     */
    fun healthConnectEnabledFlow(): Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] ?: run {
            val legacyRead = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            val legacyWrite = prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false
            legacyRead || legacyWrite
        }
    }

    var healthConnectEnabled: Boolean
        get() = runBlocking { healthConnectEnabledFlow().first() }
        set(value) = runBlocking {
            dataStore.edit {
                it[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] = value
                it[PreferenceKeys.HEALTH_CONNECT_ENABLED] = value
            }
        }

    internal fun healthConnectSyncModeFlow(): Flow<HealthConnectSyncMode> = dataStore.data.map { prefs ->
        prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE]?.let(HealthConnectSyncMode::fromKey) ?: run {
            val legacyRead = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            val legacyWrite = prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false
            when {
                legacyRead && legacyWrite -> HealthConnectSyncMode.READ_AND_WRITE
                legacyRead -> HealthConnectSyncMode.READ_ONLY
                legacyWrite -> HealthConnectSyncMode.WRITE_ONLY
                else -> HealthConnectSyncMode.READ_AND_WRITE
            }
        }
    }

    internal var healthConnectSyncMode: HealthConnectSyncMode
        get() = runBlocking { healthConnectSyncModeFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { prefs ->
                prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE] = value.key
                // Keep the former preferences coherent for older app code during this transition.
                prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED] = value.readsAggregates
                prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] = value.writesSteps
            }
        }

    fun healthConnectReadEnabledFlow(): Flow<Boolean> = dataStore.data.map { prefs ->
        val enabled = prefs[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] ?: run {
            val legacyRead = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            legacyRead || (prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false)
        }
        val mode = prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE]?.let(HealthConnectSyncMode::fromKey) ?: run {
            val read = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            val write = prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false
            when { read && write -> HealthConnectSyncMode.READ_AND_WRITE; read -> HealthConnectSyncMode.READ_ONLY; write -> HealthConnectSyncMode.WRITE_ONLY; else -> HealthConnectSyncMode.READ_AND_WRITE }
        }
        enabled && mode.readsAggregates
    }

    var healthConnectReadEnabled: Boolean
        get() = runBlocking { healthConnectReadEnabledFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { prefs ->
                val currentWrite = prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false
                val mode = when { value && currentWrite -> HealthConnectSyncMode.READ_AND_WRITE; value -> HealthConnectSyncMode.READ_ONLY; currentWrite -> HealthConnectSyncMode.WRITE_ONLY; else -> HealthConnectSyncMode.READ_AND_WRITE }
                prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE] = mode.key
                prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED] = value
                prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] = currentWrite
                prefs[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] = value || currentWrite
            }
        }

    fun healthConnectWriteEnabledFlow(): Flow<Boolean> = dataStore.data.map { prefs ->
        val enabled = prefs[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] ?: run {
            val legacyRead = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            legacyRead || (prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false)
        }
        val mode = prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE]?.let(HealthConnectSyncMode::fromKey) ?: run {
            val read = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                    StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
            val write = prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] ?: false
            when { read && write -> HealthConnectSyncMode.READ_AND_WRITE; read -> HealthConnectSyncMode.READ_ONLY; write -> HealthConnectSyncMode.WRITE_ONLY; else -> HealthConnectSyncMode.READ_AND_WRITE }
        }
        enabled && mode.writesSteps
    }

    var healthConnectWriteEnabled: Boolean
        get() = runBlocking { healthConnectWriteEnabledFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { prefs ->
                val currentRead = prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED]
                    ?: ((prefs[PreferenceKeys.HEALTH_CONNECT_ENABLED] ?: false) &&
                        StepDataSource.fromKey(prefs[PreferenceKeys.STEP_DATA_SOURCE]) == StepDataSource.HEALTH_CONNECT)
                val mode = when { currentRead && value -> HealthConnectSyncMode.READ_AND_WRITE; currentRead -> HealthConnectSyncMode.READ_ONLY; value -> HealthConnectSyncMode.WRITE_ONLY; else -> HealthConnectSyncMode.READ_AND_WRITE }
                prefs[PreferenceKeys.HEALTH_CONNECT_SYNC_MODE] = mode.key
                prefs[PreferenceKeys.HEALTH_CONNECT_READ_ENABLED] = currentRead
                prefs[PreferenceKeys.HEALTH_CONNECT_WRITE_ENABLED] = value
                prefs[PreferenceKeys.HEALTH_CONNECT_GLOBAL_SYNC_ENABLED] = currentRead || value
            }
        }

    fun healthConnectSyncIntervalMinutesFlow(): Flow<Int> = dataStore.data.map {
        (it[PreferenceKeys.HEALTH_CONNECT_SYNC_INTERVAL_MINUTES] ?: DEFAULT_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES)
            .coerceIn(MIN_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES, MAX_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES)
    }
    var healthConnectSyncIntervalMinutes: Int
        get() = runBlocking { healthConnectSyncIntervalMinutesFlow().first() }
        set(value) = runBlocking {
            dataStore.edit {
                it[PreferenceKeys.HEALTH_CONNECT_SYNC_INTERVAL_MINUTES] = value.coerceIn(
                    MIN_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES,
                    MAX_HEALTH_CONNECT_SYNC_INTERVAL_MINUTES,
                )
            }
        }

    fun healthConnectOldDataUploadedFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.HEALTH_CONNECT_OLD_DATA_UPLOADED] ?: false
    }
    var healthConnectOldDataUploaded: Boolean
        get() = runBlocking { healthConnectOldDataUploadedFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_OLD_DATA_UPLOADED] = value } }

    fun healthConnectHistorySyncRequestedFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_REQUESTED] ?: false
    }
    var healthConnectHistorySyncRequested: Boolean
        get() = runBlocking { healthConnectHistorySyncRequestedFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_REQUESTED] = value }
        }

    fun healthConnectHistorySyncStatusFlow(): Flow<String> = dataStore.data.map {
        it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_STATUS] ?: "idle"
    }
    var healthConnectHistorySyncStatus: String
        get() = runBlocking { healthConnectHistorySyncStatusFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_STATUS] = value }
        }

    fun healthConnectHistorySyncErrorFlow(): Flow<String> = dataStore.data.map {
        it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_ERROR] ?: ""
    }
    var healthConnectHistorySyncError: String
        get() = runBlocking { healthConnectHistorySyncErrorFlow().first() }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_HISTORY_SYNC_ERROR] = value.take(6_000) }
        }

    // HEALTH_CONNECT_MANUAL_SYNC_ENABLED is retained as a legacy key for existing installs.
    // Manual additions now always follow HEALTH_CONNECT_WRITE_ENABLED.

    fun stepDataSourceFlow(): Flow<StepDataSource> =
        dataStore.data.map { StepDataSource.fromKey(it[PreferenceKeys.STEP_DATA_SOURCE]) }

    var stepDataSource: StepDataSource
        get() = runBlocking { stepDataSourceFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.STEP_DATA_SOURCE] = value.key } }

    val isHealthConnectSelected: Boolean
        get() = healthConnectReadEnabled

    var healthConnectWasConnected: Boolean
        get() = runBlocking {
            dataStore.data.map { it[PreferenceKeys.HEALTH_CONNECT_WAS_CONNECTED] ?: false }.first()
        }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_WAS_CONNECTED] = value }
        }

    var healthConnectSteps: Int
        get() = runBlocking {
            dataStore.data.map { it[PreferenceKeys.HEALTH_CONNECT_STEPS] ?: 0 }.first()
        }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_STEPS] = value.coerceAtLeast(0) }
        }

    var healthConnectDate: String
        get() = runBlocking {
            dataStore.data.map { it[PreferenceKeys.HEALTH_CONNECT_DATE] ?: "" }.first()
        }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.HEALTH_CONNECT_DATE] = value } }

    var builtInSensorSteps: Int
        get() = runBlocking {
            dataStore.data.map { it[PreferenceKeys.BUILT_IN_SENSOR_STEPS] ?: 0 }.first()
        }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.BUILT_IN_SENSOR_STEPS] = value.coerceAtLeast(0) }
        }

    var builtInSensorDate: String
        get() = runBlocking {
            dataStore.data.map { it[PreferenceKeys.BUILT_IN_SENSOR_DATE] ?: "" }.first()
        }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.BUILT_IN_SENSOR_DATE] = value } }

    fun dateFlow(): Flow<String> = dataStore.data.map { prefs ->
        val raw = prefs.asMap()
            .entries
            .firstOrNull { it.key.name == PreferenceKeys.DATE.name }
            ?.value
        when (raw) {
            is String -> raw
            is Long   -> SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(raw))
            else      -> ""
        }
    }

    var date: String
        get() = runBlocking { dateFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DATE] = value } }

    fun themeFlow(): Flow<String> = dataStore.data.map { it[PreferenceKeys.THEME] ?: "system" }

    var theme: String
        get() = runBlocking { themeFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.THEME] = value } }

    fun accentColorFlow(): Flow<String> =
        dataStore.data.map { it[PreferenceKeys.ACCENT_COLOR] ?: "default" }

    var accentColor: String
        get() = runBlocking { accentColorFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.ACCENT_COLOR] = value } }

    fun tintBackgroundFlow(): Flow<Boolean> =
        dataStore.data.map { it[PreferenceKeys.TINT_BACKGROUND] ?: false }

    var tintBackground: Boolean
        get() = runBlocking { tintBackgroundFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.TINT_BACKGROUND] = value } }

    fun tintModeFlow(): Flow<TintMode> =
        dataStore.data.map { TintMode.fromKey(it[PreferenceKeys.TINT_MODE]) }

    var tintMode: TintMode
        get() = runBlocking { tintModeFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.TINT_MODE] = value.key } }

    fun heightFlow(): Flow<Int> = dataStore.data.map { it[PreferenceKeys.HEIGHT]?.toIntOrNull() ?: 180 }

    var height: Int
        get() = runBlocking { heightFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.HEIGHT] = value.toString() } }

    fun weightFlow(): Flow<Float> = dataStore.data.map { it[PreferenceKeys.WEIGHT]?.toFloatOrNull() ?: 70f }

    var weight: Float
        get() = runBlocking { weightFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.WEIGHT] = value.toString() } }

    fun stepLengthFlow(): Flow<Float> = dataStore.data.map {
        val height = it[PreferenceKeys.HEIGHT]?.toIntOrNull() ?: 180
        val estimatedStepLength = Util.estimatedStepLengthCm(height)
        it[PreferenceKeys.STEP_LENGTH] ?: estimatedStepLength
    }

    var stepLength: Float
        get() = runBlocking { stepLengthFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.STEP_LENGTH] = value } }

    fun unitSystemFlow(): Flow<UnitSystem> = dataStore.data.map {
        when (it[PreferenceKeys.UNIT_SYSTEM]) {
            "imperial" -> UnitSystem.IMPERIAL
            else       -> UnitSystem.METRIC
        }
    }

    var unitSystem: UnitSystem
        get() = runBlocking { unitSystemFlow().first() }
        set(value) = runBlocking {
            dataStore.edit {
                it[PreferenceKeys.UNIT_SYSTEM] = if (value == UnitSystem.IMPERIAL) "imperial" else "metric"
            }
        }

    fun dateFormatStringFlow(): Flow<String> =
        dataStore.data.map { it[PreferenceKeys.DATE_FORMAT] ?: "yyyy-MM-dd" }

    var dateFormatString: String
        get() = runBlocking { dateFormatStringFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DATE_FORMAT] = value } }

    fun firstDayOfWeekFlow(): Flow<Int> = dataStore.data.map {
        it[PreferenceKeys.FIRST_DAY_OF_WEEK]?.toIntOrNull() ?: Calendar.MONDAY
    }

    var firstDayOfWeek: Int
        get() = runBlocking { firstDayOfWeekFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.FIRST_DAY_OF_WEEK] = value.toString() } }

    fun dayStartHourFlow(): Flow<Int> = dataStore.data.map { it[PreferenceKeys.DAY_START_HOUR] ?: 0 }

    var dayStartHour: Int
        get() = runBlocking { dayStartHourFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DAY_START_HOUR] = value } }

    suspend fun setDayStart(newHour: Int, nowMs: Long): Long {
        if (newHour !in Util.DAY_START_PRESETS) return 0L
        var writtenSwitchMs = 0L
        dataStore.edit { prefs ->
            val curHour = prefs[PreferenceKeys.DAY_START_HOUR] ?: 0
            val curPrev = prefs[PreferenceKeys.DAY_START_PREV_HOUR] ?: 0
            val curSwitch = prefs[PreferenceKeys.DAY_START_SWITCH_MS] ?: 0L
            val effective = if (nowMs >= curSwitch) curHour else curPrev
            if (newHour == effective) {
                prefs[PreferenceKeys.DAY_START_HOUR] = newHour
                prefs[PreferenceKeys.DAY_START_PREV_HOUR] = newHour
                prefs[PreferenceKeys.DAY_START_SWITCH_MS] = 0L
            } else {
                val switchMs = Util.earliestSwitchMs(effective, newHour, nowMs) ?: return@edit
                prefs[PreferenceKeys.DAY_START_HOUR] = newHour
                prefs[PreferenceKeys.DAY_START_PREV_HOUR] = effective
                prefs[PreferenceKeys.DAY_START_SWITCH_MS] = switchMs
                writtenSwitchMs = switchMs
            }
        }
        return writtenSwitchMs
    }

    fun backupLocationUriFlow(): Flow<String?> = dataStore.data.map { it[PreferenceKeys.BACKUP_LOCATION_URI] }

    var backupLocationUri: String?
        get() = runBlocking { backupLocationUriFlow().first() }
        set(value) = runBlocking {
            dataStore.edit {
                if (value != null) it[PreferenceKeys.BACKUP_LOCATION_URI] = value
                else it.remove(PreferenceKeys.BACKUP_LOCATION_URI)
            }
        }

    fun backupFrequencyFlow(): Flow<Int> = dataStore.data.map {
        it[PreferenceKeys.BACKUP_FREQUENCY]?.toIntOrNull() ?: 0
    }

    var backupFrequency: Int
        get() = runBlocking { backupFrequencyFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.BACKUP_FREQUENCY] = value.toString() } }

    fun backupRetentionFlow(): Flow<Int> = dataStore.data.map {
        it[PreferenceKeys.BACKUP_RETENTION_COUNT] ?: 5
    }

    var backupRetention: Int
        get() = runBlocking { backupRetentionFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.BACKUP_RETENTION_COUNT] = value } }

    fun dailyGoalNotificationFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.DAILY_GOAL_NOTIFICATION] == true
    }

    var dailyGoalNotification: Boolean
        get() = runBlocking { dailyGoalNotificationFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DAILY_GOAL_NOTIFICATION] = value } }

    fun dailyGoalTargetFlow(): Flow<Int> = dataStore.data.map {
        it[PreferenceKeys.DAILY_GOAL_TARGET] ?: 10000
    }

    var dailyGoalTarget: Int
        get() = runBlocking { dailyGoalTargetFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DAILY_GOAL_TARGET] = value } }

    fun dailyGoalNotificationProgressbarFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.DAILY_GOAL_NOTIFICATION_PROGRESSBAR] ?: true
    }

    var dailyGoalNotificationProgressbar: Boolean
        get() = runBlocking { dailyGoalNotificationProgressbarFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.DAILY_GOAL_NOTIFICATION_PROGRESSBAR] = value } }

    fun liveNotificationFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.LIVE_NOTIFICATION] ?: false
    }

    var liveNotification: Boolean
        get() = runBlocking { liveNotificationFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.LIVE_NOTIFICATION] = value } }

    fun encouragingNotificationsFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.ENCOURAGING_NOTIFICATIONS] ?: true
    }

    var encouragingNotifications: Boolean
        get() = runBlocking { encouragingNotificationsFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.ENCOURAGING_NOTIFICATIONS] = value } }

    val defaultEncouragingThresholds: Set<Int> = setOf(85)

    fun encouragingThresholdsFlow(): Flow<Set<Int>> = dataStore.data.map { prefs ->
        prefs[PreferenceKeys.ENCOURAGING_THRESHOLDS]
            ?.mapNotNull { it.toIntOrNull() }
            ?.filter { it in 1..99 }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: defaultEncouragingThresholds
    }

    var encouragingThresholds: Set<Int>
        get() = runBlocking { encouragingThresholdsFlow().first() }
        set(value) = runBlocking {
            dataStore.edit {
                it[PreferenceKeys.ENCOURAGING_THRESHOLDS] = value.map { n -> n.toString() }.toSet()
            }
        }

    var encouragingState: String
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.ENCOURAGING_STATE] ?: "" }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.ENCOURAGING_STATE] = value } }

    fun vehicleFilterEnabledFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.VEHICLE_FILTER_ENABLED] ?: true
    }

    var vehicleFilterEnabled: Boolean
        get() = runBlocking { vehicleFilterEnabledFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.VEHICLE_FILTER_ENABLED] = value } }

    fun hourlyBreakdownFlow(): Flow<Boolean> = dataStore.data.map {
        it[PreferenceKeys.HOURLY_BREAKDOWN] ?: true
    }

    var hourlyBreakdown: Boolean
        get() = runBlocking { hourlyBreakdownFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.HOURLY_BREAKDOWN] = value } }

    var baseTotalSteps: Long
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.BASE_TOTAL_STEPS] ?: 0L }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.BASE_TOTAL_STEPS] = value } }

    var lastNotifiedMilestone: Long
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.LAST_NOTIFIED_MILESTONE] ?: 0L }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.LAST_NOTIFIED_MILESTONE] = value } }

    var milestoneNotificationsEnabled: Boolean
        get() = runBlocking { dataStore.data.map {
            it[PreferenceKeys.MILESTONE_NOTIFICATIONS_ENABLED] ?: true
        }.first() }
        set(value) = runBlocking {
            dataStore.edit { it[PreferenceKeys.MILESTONE_NOTIFICATIONS_ENABLED] = value }
        }

    var lastSeenAnnouncementVersion: Int
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.LAST_SEEN_ANNOUNCEMENT_VERSION] ?: 0 }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.LAST_SEEN_ANNOUNCEMENT_VERSION] = value } }

    var starPromptHandled: Boolean
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.STAR_PROMPT_HANDLED] ?: false }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.STAR_PROMPT_HANDLED] = value } }

    var lastPromptShownMs: Long
        get() = runBlocking { dataStore.data.map { it[PreferenceKeys.LAST_PROMPT_SHOWN_MS] ?: 0L }.first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.LAST_PROMPT_SHOWN_MS] = value } }

    fun hintsSeenFlow(): Flow<Set<String>> =
        dataStore.data.map { it[PreferenceKeys.HINTS_SEEN] ?: emptySet() }

    fun hintsDisabledFlow(): Flow<Boolean> =
        dataStore.data.map { it[PreferenceKeys.HINTS_DISABLED] ?: false }

    var hintsDisabled: Boolean
        get() = runBlocking { hintsDisabledFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.HINTS_DISABLED] = value } }

    fun markHintSeen(id: String) {
        runBlocking {
            dataStore.edit { prefs ->
                prefs[PreferenceKeys.HINTS_SEEN] = (prefs[PreferenceKeys.HINTS_SEEN] ?: emptySet()) + id
            }
        }
    }

    fun onboardingCompletedFlow(): Flow<Boolean> =
        dataStore.data.map { it[PreferenceKeys.ONBOARDING_COMPLETED] ?: true }

    var onboardingCompleted: Boolean
        get() = runBlocking { onboardingCompletedFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.ONBOARDING_COMPLETED] = value } }

    fun setupCardDismissedFlow(): Flow<Set<String>> =
        dataStore.data.map { it[PreferenceKeys.SETUP_CARD_DISMISSED] ?: emptySet() }

    var setupCardDismissed: Set<String>
        get() = runBlocking { setupCardDismissedFlow().first() }
        set(value) = runBlocking { dataStore.edit { it[PreferenceKeys.SETUP_CARD_DISMISSED] = value } }

    private fun legacyPreferences(context: Context) =
        context.getSharedPreferences("${context.packageName}_preferences", Context.MODE_PRIVATE)

    @OptIn(DelicateCoroutinesApi::class)
    private fun stepDataStoreMigration(context: Context) {
        val sharedPrefs = legacyPreferences(context)
        if (!sharedPrefs.contains("STEPS")) return

        GlobalScope.launch(Dispatchers.IO) {
            val sharedPrefs2 = legacyPreferences(context)
            val sharedPrefsSteps = sharedPrefs2.getInt("STEPS", 0)
            val sharedPrefsDate  = sharedPrefs2.getString("DATE", "")

            val currentDataStoreSteps = dataStore.data.map { it[PreferenceKeys.STEPS] ?: 0 }.first()

            if (sharedPrefsSteps > currentDataStoreSteps) {
                dataStore.edit { it[PreferenceKeys.STEPS] = sharedPrefsSteps }
                dataStore.edit { it[PreferenceKeys.DATE]  = sharedPrefsDate as String }
                sharedPrefs2.edit().clear().apply()
            }
        }
    }
}