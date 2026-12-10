package com.nvllz.stepsy.ui.widgetconfig

import android.content.Context
import androidx.annotation.ColorRes
import androidx.core.content.edit
import com.nvllz.stepsy.R
import com.nvllz.stepsy.util.Util

enum class WidgetThemeMode(val pref: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    companion object {
        fun fromPref(value: String?): WidgetThemeMode =
            entries.firstOrNull { it.pref == value } ?: SYSTEM
    }
}

enum class WidgetStepCountFormat(val pref: String) {
    PLAIN("plain"), DELIMITED("delimited"), SHORT("short");

    fun format(context: Context, steps: Int): String = when (this) {
        PLAIN     -> steps.toString()
        DELIMITED -> Util.formatSteps(steps)
        SHORT     -> Util.formatShortStepsDecimal(steps.toLong(), context)
    }

    companion object {
        fun fromPref(value: String?, default: WidgetStepCountFormat = PLAIN): WidgetStepCountFormat =
            entries.firstOrNull { it.pref == value } ?: default
    }
}

enum class WidgetReachedColor(val pref: String, @ColorRes val colorRes: Int?) {
    DEFAULT("default", null),
    GREEN("green", R.color.widgetReachedGreen),
    RED("red", R.color.widgetReachedRed),
    BLUE("blue", R.color.widgetReachedBlue),
    ORANGE("orange", R.color.widgetReachedOrange),
    PINK("pink", R.color.widgetReachedPink);

    companion object {
        fun fromPref(value: String?): WidgetReachedColor =
            entries.firstOrNull { it.pref == value } ?: DEFAULT
    }
}

data class WidgetConfigValues(
    val opacity: Int = 100,
    val useDynamicColors: Boolean = false,
    val textScale: Int = 100,
    val themeMode: WidgetThemeMode = WidgetThemeMode.SYSTEM,
    val stepCountFormat: WidgetStepCountFormat = WidgetStepCountFormat.PLAIN,
    val showSteps: Boolean = true,
    val showDistance: Boolean = true,
    val showPercent: Boolean = true,
    val reachedColor: WidgetReachedColor = WidgetReachedColor.DEFAULT,
)

class WidgetPrefs(context: Context, private val appWidgetId: Int) {

    private val prefs =
        context.getSharedPreferences("widget_prefs_$appWidgetId", Context.MODE_PRIVATE)

    fun load(
        defaultStepCountFormat: WidgetStepCountFormat = WidgetStepCountFormat.PLAIN,
    ): WidgetConfigValues = WidgetConfigValues(
        opacity = prefs.getInt(KEY_OPACITY, 100),
        useDynamicColors = prefs.getBoolean(KEY_DYNAMIC_COLORS, false),
        textScale = prefs.getInt(KEY_TEXT_SCALE, 100),
        themeMode = WidgetThemeMode.fromPref(prefs.getString(KEY_THEME_MODE, null)),
        stepCountFormat = WidgetStepCountFormat.fromPref(
            prefs.getString(KEY_STEP_COUNT_FORMAT, null),
            defaultStepCountFormat,
        ),
        showSteps = prefs.getBoolean(KEY_SHOW_STEPS, true),
        showDistance = prefs.getBoolean(KEY_SHOW_DISTANCE, true),
        showPercent = prefs.getBoolean(KEY_SHOW_PERCENT, true),
        reachedColor = WidgetReachedColor.fromPref(prefs.getString(KEY_REACHED_COLOR, null)),
    )

    fun save(values: WidgetConfigValues) {
        prefs.edit {
            putInt(KEY_OPACITY, values.opacity)
            putBoolean(KEY_DYNAMIC_COLORS, values.useDynamicColors)
            putInt(KEY_TEXT_SCALE, values.textScale)
            putString(KEY_THEME_MODE, values.themeMode.pref)
            putString(KEY_STEP_COUNT_FORMAT, values.stepCountFormat.pref)
            putBoolean(KEY_SHOW_STEPS, values.showSteps)
            putBoolean(KEY_SHOW_DISTANCE, values.showDistance)
            putBoolean(KEY_SHOW_PERCENT, values.showPercent)
            putString(KEY_REACHED_COLOR, values.reachedColor.pref)
        }
    }

    companion object {
        const val KEY_OPACITY = "opacity"
        const val KEY_DYNAMIC_COLORS = "use_dynamic_colors"
        const val KEY_TEXT_SCALE = "text_scale"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_STEP_COUNT_FORMAT = "step_count_format"
        const val KEY_SHOW_STEPS = "show_steps"
        const val KEY_SHOW_DISTANCE = "show_distance"
        const val KEY_SHOW_PERCENT = "show_percent"
        const val KEY_REACHED_COLOR = "reached_color"
    }
}
