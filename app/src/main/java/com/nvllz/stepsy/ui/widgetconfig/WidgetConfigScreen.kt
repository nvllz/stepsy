package com.nvllz.stepsy.ui.widgetconfig

import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.FilterChipLabel
import com.nvllz.stepsy.ui.components.PillSelector
import com.nvllz.stepsy.ui.components.PrimaryButton
import com.nvllz.stepsy.ui.components.SettingDivider
import com.nvllz.stepsy.ui.components.SettingGroup
import com.nvllz.stepsy.ui.components.SettingRow
import com.nvllz.stepsy.ui.components.SwitchSetting
import com.nvllz.stepsy.ui.theme.StepsyTheme
import java.text.NumberFormat
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.random.nextInt
import kotlinx.coroutines.launch

@Composable
fun WidgetConfigScreen(
    type: WidgetConfigType,
    appWidgetId: Int,
    initial: WidgetConfigValues,
    onSave: (WidgetConfigValues) -> Unit,
    modifier: Modifier = Modifier,
) {
    var opacityPercent by rememberSaveable(appWidgetId) { mutableStateOf(initial.opacity.toFloat()) }
    var textScalePercent by rememberSaveable(appWidgetId) { mutableStateOf(initial.textScale.toFloat()) }
    var dynamicColors by rememberSaveable(appWidgetId) { mutableStateOf(initial.useDynamicColors) }
    var themeMode by rememberSaveable(appWidgetId) { mutableStateOf(initial.themeMode) }
    var stepCountFormat by rememberSaveable(appWidgetId) { mutableStateOf(initial.stepCountFormat) }
    var showSteps by rememberSaveable(appWidgetId) { mutableStateOf(initial.showSteps) }
    var showDistance by rememberSaveable(appWidgetId) { mutableStateOf(initial.showDistance) }
    var showPercent by rememberSaveable(appWidgetId) { mutableStateOf(initial.showPercent) }
    var reachedColor by rememberSaveable(appWidgetId) { mutableStateOf(initial.reachedColor) }
    var inverseBackdrop by rememberSaveable(appWidgetId) { mutableStateOf(false) }
    var previewSteps by rememberSaveable(appWidgetId) { mutableStateOf(SAMPLE_STEPS) }

    val previewValues = WidgetConfigValues(
        opacity = opacityPercent.toInt(),
        useDynamicColors = dynamicColors,
        textScale = textScalePercent.toInt(),
        themeMode = themeMode,
        stepCountFormat = stepCountFormat,
        showSteps = showSteps,
        showDistance = showDistance,
        showPercent = showPercent,
        reachedColor = reachedColor,
    )
    val defaultReachedSwatch = rememberWidgetPalette(
        mode = themeMode,
        useDynamicColors = dynamicColors,
        opacityPercent = 100f,
    ).primary

    val scroll = rememberScrollState()

    val percentFormat = remember {
        NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 }
    }

    Column(
        modifier
            .fillMaxSize()
            .background(StepsyTheme.colors.background)
            .safeDrawingPadding(),
    ) {
        val backdropLabel = stringResource(R.string.widget_pref_invert_bg)
        val shuffleLabel = stringResource(R.string.widget_pref_shuffle_preview)
        val darkChrome = (LocalConfiguration.current.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        Box(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp).clip(RoundedCornerShape(24.dp))) {
            WidgetPreview(type, previewValues, inverseBackdrop, steps = previewSteps)

            val targetIcon = if (inverseBackdrop == darkChrome) {
                R.drawable.ic_theme_dark
            } else {
                R.drawable.ic_theme_light
            }
            Column(
                Modifier.align(Alignment.TopEnd).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PreviewActionButton(targetIcon, backdropLabel) {
                    inverseBackdrop = !inverseBackdrop
                }
                PreviewActionButton(R.drawable.ic_shuffle, shuffleLabel) {
                    previewSteps = Random.nextInt(100..16000)
                }
            }
        }

        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                val dynamicColorsAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                if (dynamicColorsAvailable) {
                    SettingGroup(Modifier.padding(top = 16.dp)) {
                        SwitchSetting(
                            title = stringResource(R.string.widget_pref_dynamic_colors),
                            checked = dynamicColors,
                            onCheckedChange = { dynamicColors = it },
                        )
                    }
                }

                SettingGroup(
                    Modifier.padding(
                        top = if (dynamicColorsAvailable) 12.dp else 16.dp,
                        bottom = 16.dp,
                    ),
                ) {
                    SettingRow(
                        title = stringResource(R.string.theme),
                        summary = stringResource(
                            when (themeMode) {
                                WidgetThemeMode.SYSTEM -> R.string.preference_system
                                WidgetThemeMode.LIGHT -> R.string.theme_light
                                WidgetThemeMode.DARK -> R.string.theme_dark
                            },
                        ),
                        icon = R.drawable.ic_theme,
                        onClick = null,
                        trailing = {},
                    )
                    PillSelector(
                        options = listOf(
                            WidgetThemeMode.SYSTEM to stringResource(R.string.preference_system),
                            WidgetThemeMode.LIGHT to stringResource(R.string.theme_light),
                            WidgetThemeMode.DARK to stringResource(R.string.theme_dark),
                        ),
                        selected = themeMode,
                        onSelect = { themeMode = it },
                        iconOf = { value ->
                            when (value) {
                                WidgetThemeMode.SYSTEM -> R.drawable.ic_theme
                                WidgetThemeMode.LIGHT -> R.drawable.ic_theme_light
                                WidgetThemeMode.DARK -> R.drawable.ic_theme_dark
                            }
                        },
                        chipPadding = PaddingValues(horizontal = 28.dp, vertical = 7.dp),
                        modifier = Modifier.padding(start = 56.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
                    )
                    SettingDivider()
                    val formatSampleContext = LocalContext.current
                    SettingRow(
                        title = stringResource(R.string.widget_pref_step_count_format),
                        summary = stepCountFormat.label(),
                        icon = R.drawable.ic_steps,
                        onClick = null,
                        trailing = {},
                    )
                    PillSelector(
                        options = WidgetStepCountFormat.entries.map {
                            it to it.format(formatSampleContext, SAMPLE_STEPS)
                        },
                        selected = stepCountFormat,
                        onSelect = { stepCountFormat = it },
                        modifier = Modifier.padding(start = 56.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
                    )
                    if (type != WidgetConfigType.PLAIN) {
                        SettingDivider()
                        SettingRow(
                            title = stringResource(R.string.widget_pref_content_title),
                            icon = R.drawable.ic_content,
                            onClick = null,
                            trailing = {},
                        )
                        ContentChips(
                            primaryLabel = stringResource(R.string.widget_pref_content_steps),
                            primaryOn = showSteps,
                            onPrimaryToggle = { showSteps = it },
                            secondaryLabel = stringResource(
                                if (type == WidgetConfigType.RING) {
                                    R.string.widget_pref_content_percent
                                } else {
                                    R.string.widget_pref_content_distance
                                }
                            ),
                            secondaryOn = if (type == WidgetConfigType.RING) showPercent else showDistance,
                            onSecondaryToggle = { on ->
                                if (type == WidgetConfigType.RING) showPercent = on else showDistance = on
                            },
                        )
                    }
                    SettingDivider()
                    SliderRow(
                        label = stringResource(R.string.widget_pref_text_scale),
                        value = textScalePercent,
                        onValueChange = { textScalePercent = it },
                        valueRange = type.textScaleFrom..type.textScaleTo,
                        steps = textScaleSteps(type),
                        valueLabel = percentFormat.format(textScalePercent.roundToInt() / 100.0),
                    )
                    SettingDivider()
                    SliderRow(
                        label = stringResource(R.string.widget_pref_bg_opacity),
                        value = opacityPercent,
                        onValueChange = { opacityPercent = it },
                        valueRange = 0f..100f,
                        steps = 0,
                        valueLabel = percentFormat.format(opacityPercent.roundToInt() / 100.0),
                    )
                }

                if (type == WidgetConfigType.RING) {
                    SettingGroup(Modifier.padding(bottom = 16.dp)) {
                        SettingRow(
                            title = stringResource(R.string.widget_pref_ring_reached_color),
                            icon = R.drawable.ic_target,
                            onClick = null,
                            trailing = {},
                        )
                        ColorSwatchPicker(
                            options = WidgetReachedColor.entries,
                            selected = reachedColor,
                            themeMode = themeMode,
                            defaultColor = defaultReachedSwatch,
                            onSelect = { reachedColor = it },
                        )
                    }
                }
            }
        }

        PrimaryButton(
            text = stringResource(R.string.widget_pref_btn_save),
            onClick = {
                onSave(
                    WidgetConfigValues(
                        opacity = opacityPercent.toInt(),
                        useDynamicColors = dynamicColors,
                        textScale = textScalePercent.toInt(),
                        themeMode = themeMode,
                        stepCountFormat = stepCountFormat,
                        showSteps = showSteps,
                        showDistance = showDistance,
                        showPercent = showPercent,
                        reachedColor = reachedColor,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 12.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PreviewActionButton(icon: Int, label: String, onClick: () -> Unit) {
    val tip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = tip,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .border(1.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                .combinedClickable(
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = { scope.launch { tip.show() } },
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(StepsyTheme.colors.background),
            )
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun WidgetStepCountFormat.label(): String = stringResource(
    when (this) {
        WidgetStepCountFormat.PLAIN -> R.string.widget_step_count_format_plain
        WidgetStepCountFormat.DELIMITED -> R.string.widget_step_count_format_delimited
        WidgetStepCountFormat.SHORT -> R.string.widget_step_count_format_short
    },
)

private fun textScaleSteps(type: WidgetConfigType): Int =
    ((type.textScaleTo - type.textScaleFrom) / WidgetConfigType.TEXT_SCALE_STEP - 1)
        .roundToInt()
        .coerceAtLeast(0)

@Composable
private fun SliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: String,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 13.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                valueLabel,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
        val track = MaterialTheme.colorScheme.onSurface
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = track,
                activeTrackColor = track,
                inactiveTrackColor = track.copy(alpha = 0.12f),
                activeTickColor = track.copy(alpha = 0.30f),
                inactiveTickColor = track.copy(alpha = 0.12f),
            ),
        )
    }
}

@Composable
private fun ContentChips(
    primaryLabel: String,
    primaryOn: Boolean,
    onPrimaryToggle: (Boolean) -> Unit,
    secondaryLabel: String,
    secondaryOn: Boolean,
    onSecondaryToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        ContentChip(primaryLabel, primaryOn, onPrimaryToggle)
        ContentChip(secondaryLabel, secondaryOn, onSecondaryToggle)
    }
}

@Composable
private fun ContentChip(label: String, on: Boolean, onToggle: (Boolean) -> Unit) {
    FilterChipLabel(
        label = label,
        on = on,
        modifier = Modifier.semantics {
            role = Role.Checkbox
            toggleableState = if (on) ToggleableState.On else ToggleableState.Off
        },
        onClick = { onToggle(!on) },
    )
}

@Composable
private fun ColorSwatchPicker(
    options: List<WidgetReachedColor>,
    selected: WidgetReachedColor,
    themeMode: WidgetThemeMode,
    defaultColor: Color,
    onSelect: (WidgetReachedColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState())
            .padding(start = 56.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { value ->
            val swatchColor = value.colorRes?.let { rememberWidgetColor(it, themeMode) } ?: defaultColor
            val active = value == selected
            Box(
                Modifier
                    .size(48.dp)
                    .selectable(
                        selected = active,
                        role = Role.RadioButton,
                        onClick = { onSelect(value) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (active) 2.dp else 1.dp,
                            color = if (active) ink else ink.copy(alpha = 0.16f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = if (swatchColor.luminance() > 0.2f) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
