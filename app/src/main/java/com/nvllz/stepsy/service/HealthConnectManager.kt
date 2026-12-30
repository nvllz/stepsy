package com.nvllz.stepsy.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import android.provider.Settings

internal class HealthConnectManager(context: Context) : HealthConnectBackend {
    private val appContext = context.applicationContext

    override fun availability(): HealthConnectAvailability = runCatching {
        when (HealthConnectClient.getSdkStatus(appContext)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }
    }.getOrDefault(HealthConnectAvailability.UNAVAILABLE)

    private fun clientOrNull(): HealthConnectClient? =
        if (availability() == HealthConnectAvailability.AVAILABLE) {
            HealthConnectClient.getOrCreate(appContext)
        } else {
            null
        }

    override suspend fun hasReadStepsPermission(): Boolean {
        val client = runCatching { clientOrNull() }.getOrNull() ?: return false
        return runCatching {
            READ_STEPS_PERMISSION in client.permissionController.getGrantedPermissions()
        }.getOrDefault(false)
    }

    suspend fun connectionStatus(wasConnected: Boolean): HealthConnectConnectionStatus {
        val currentAvailability = availability()
        val permissionGranted = currentAvailability == HealthConnectAvailability.AVAILABLE &&
                hasReadStepsPermission()
        return resolveHealthConnectConnectionStatus(currentAvailability, permissionGranted, wasConnected)
    }

    /** Reads only the aggregate metric. Never reads or sums individual StepsRecord instances. */
    override suspend fun aggregateSteps(start: Instant, end: Instant): Long {
        val client = clientOrNull() ?: throw IllegalStateException("Health Connect is unavailable")
        if (READ_STEPS_PERMISSION !in client.permissionController.getGrantedPermissions()) {
            throw SecurityException("READ_STEPS permission has not been granted")
        }
        val response = client.aggregate(
            AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(start, end),
            ),
        )
        return (response[StepsRecord.COUNT_TOTAL] ?: 0L).coerceAtLeast(0L)
    }

    companion object {
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"
        val READ_STEPS_PERMISSION: String = HealthPermission.getReadPermission(StepsRecord::class)

        fun openHealthConnectSettings(context: Context) {
            val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
            runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure {
                    val fallback = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$PROVIDER_PACKAGE"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(fallback) }
                }
        }

        fun openProviderUpdate(context: Context) {
            val storeUri = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
            val marketIntent = Intent(Intent.ACTION_VIEW, storeUri).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("overlay", true)
                putExtra("callerId", context.packageName)
            }
            runCatching { context.startActivity(marketIntent) }.onFailure {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER_PACKAGE"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(webIntent) }
            }
        }
    }
}
