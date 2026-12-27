package com.nvllz.stepsy.ui.hint

import android.content.Context
import com.nvllz.stepsy.util.AppPreferences

object HintManager {

    private const val DAY_MS = 24L * 60 * 60 * 1000

    const val HERO_SWIPE = "hero_swipe"
    const val HERO_SWIPE_MIN_AGE_MS = 7L * DAY_MS
    const val CALENDAR_MONTH = "calendar_month"
    const val STEP_COUNT = "step_count"

    fun shouldShow(
        context: Context,
        id: String,
        seen: Set<String>,
        disabled: Boolean,
        minInstallAgeMs: Long = 0L,
    ): Boolean {
        if (disabled || id in seen) return false
        if (minInstallAgeMs <= 0L) return true
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            System.currentTimeMillis() - info.firstInstallTime >= minInstallAgeMs
        } catch (_: Exception) {
            false
        }
    }

    fun markSeen(id: String) = AppPreferences.markHintSeen(id)

    fun hideAll() {
        AppPreferences.hintsDisabled = true
    }
}
