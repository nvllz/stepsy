package com.nvllz.stepsy.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.components.AccentColorCircle
import com.nvllz.stepsy.ui.components.AccentColorDialog
import com.nvllz.stepsy.ui.components.ChoiceDialog
import com.nvllz.stepsy.ui.components.ScreenHeader
import com.nvllz.stepsy.ui.components.SettingDivider
import com.nvllz.stepsy.ui.components.SettingGroup
import com.nvllz.stepsy.ui.components.SettingRow
import com.nvllz.stepsy.ui.components.SwitchSetting
import com.nvllz.stepsy.ui.theme.AccentColor
import com.nvllz.stepsy.ui.theme.StepsyTheme
import com.nvllz.stepsy.ui.theme.TintMode
import com.nvllz.stepsy.util.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Composable
fun AccentSettingsScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val storedAccent by prefsState({ AppPreferences.accentColorFlow() }, { AppPreferences.accentColor })
    val tintBackground by prefsState({ AppPreferences.tintBackgroundFlow() }, { AppPreferences.tintBackground })
    val tintMode by prefsState({ AppPreferences.tintModeFlow() }, { AppPreferences.tintMode })
    var showColorDialog by remember { mutableStateOf(false) }
    var showTintModeDialog by remember { mutableStateOf(false) }
    val selectedAccent = AccentColor.fromKey(storedAccent)
    val tintModeLabel = stringResource(
        when (tintMode) {
            TintMode.FILLED -> R.string.accent_tint_mode_filled
            TintMode.OUTLINED -> R.string.accent_tint_mode_outlined
            TintMode.MINIMAL -> R.string.accent_tint_mode_minimal
        },
    )

    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(StepsyTheme.colors.background).statusBarsPadding()) {
        ScreenHeader(stringResource(R.string.interface_title), onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            SettingGroup {
                SettingRow(
                    title = stringResource(R.string.accent_color),
                    iconContent = { AccentColorCircle(selectedAccent, Modifier.size(24.dp)) },
                    onClick = { showColorDialog = true },
                )

                SettingDivider()

                SwitchSetting(
                    title = stringResource(R.string.accent_tint_background_title),
                    icon = R.drawable.ic_theme_dark,
                    checked = tintBackground,
                    onCheckedChange = { on ->
                        scope.launch {
                            AppPreferences.dataStore.edit { prefs ->
                                prefs[AppPreferences.PreferenceKeys.TINT_BACKGROUND] = on
                            }
                        }
                    },
                )

                SettingDivider()

                SettingRow(
                    title = stringResource(R.string.accent_tint_mode_title),
                    summary = tintModeLabel,
                    icon = R.drawable.ic_theme,
                    onClick = { showTintModeDialog = true },
                )
            }
            Spacer(Modifier.navigationBarsPadding().height(24.dp))
        }
    }
    if (showColorDialog) {
        AccentColorDialog(
            selectedKey = storedAccent,
            onSelect = { option ->
                showColorDialog = false
                scope.launch {
                    AppPreferences.dataStore.edit { prefs ->
                        prefs[AppPreferences.PreferenceKeys.ACCENT_COLOR] = option.key
                    }
                }
            },
            onDismiss = { showColorDialog = false },
        )
    }
    if (showTintModeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.accent_tint_mode_title),
            options = listOf(
                TintMode.FILLED to stringResource(R.string.accent_tint_mode_filled),
                TintMode.OUTLINED to stringResource(R.string.accent_tint_mode_outlined),
                TintMode.MINIMAL to stringResource(R.string.accent_tint_mode_minimal),
            ),
            selected = tintMode,
            onSelect = { chosen ->
                showTintModeDialog = false
                scope.launch {
                    AppPreferences.dataStore.edit { prefs ->
                        prefs[AppPreferences.PreferenceKeys.TINT_MODE] = chosen.key
                    }
                }
            },
            onDismiss = { showTintModeDialog = false },
        )
    }
}

@Composable
private fun <T> prefsState(flow: () -> Flow<T>, initial: () -> T): State<T> {
    val remembered = remember { flow() }
    return remembered.collectAsStateWithLifecycle(initialValue = remember { initial() })
}
