package com.nvllz.stepsy.ui

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nvllz.stepsy.ui.components.LocalToast
import com.nvllz.stepsy.ui.components.ToastHost
import com.nvllz.stepsy.ui.components.rememberToastState
import com.nvllz.stepsy.ui.theme.StepsyTheme
import com.nvllz.stepsy.util.AppPreferences
import com.nvllz.stepsy.util.Util

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        Util.applyTheme(AppPreferences.theme)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val ctx = LocalContext.current
            val themeFlow = remember { AppPreferences.themeFlow() }
            val storedTheme by themeFlow
                .collectAsStateWithLifecycle(initialValue = remember { AppPreferences.theme })
            val accentFlow = remember { AppPreferences.accentColorFlow() }
            val accentColor by accentFlow
                .collectAsStateWithLifecycle(initialValue = remember { AppPreferences.accentColor })
            val tintFlow = remember { AppPreferences.tintBackgroundFlow() }
            val tintBackground by tintFlow
                .collectAsStateWithLifecycle(initialValue = remember { AppPreferences.tintBackground })
            val tintModeFlow = remember { AppPreferences.tintModeFlow() }
            val tintMode by tintModeFlow
                .collectAsStateWithLifecycle(initialValue = remember { AppPreferences.tintMode })
            val systemDark = (ctx.applicationContext.resources.configuration.uiMode and
                    Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val uiModeOverride = when (storedTheme) {
                "light" -> Configuration.UI_MODE_NIGHT_NO
                "dark" -> Configuration.UI_MODE_NIGHT_YES
                else -> if (systemDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            StepsyTheme(
                uiModeOverride = uiModeOverride,
                accentKey = accentColor,
                tintBackground = tintBackground,
                tintMode = tintMode,
            ) {
                val toast = rememberToastState()
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalToast provides toast) {
                        SettingsScreen(onBack = { onBackPressedDispatcher.onBackPressed() })
                    }
                    ToastHost(
                        state = toast,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                    )
                }
            }
        }
    }
}

