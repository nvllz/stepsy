package com.nvllz.stepsy.ui.theme

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsControllerCompat
import com.nvllz.stepsy.R

@Immutable
data class StepsyColors(
    val accent: Color, val accentBright: Color, val accentSoft: Color, val accentDeep: Color,
    val dynamicAccent: Color, val onAccent: Color, val muted: Color, val card: Color,
    val cardOutline: Color, val controlOutline: Color, val dialogOutline: Color, val pillOutline: Color,
    val flat: Boolean, val outlined: Boolean,
    val background: Color, val dialogSurface: Color, val special: Color, val onSpecial: Color,
    val goal: Color,
)

private val LocalColors = staticCompositionLocalOf<StepsyColors> { error("StepsyTheme missing") }
private val LocalStepsyDark = staticCompositionLocalOf { false }

object StepsyTheme {
    val colors: StepsyColors @Composable get() = LocalColors.current
    val dark: Boolean @Composable get() = LocalStepsyDark.current
}

val Chivo = FontFamily(
    Font(R.font.chivo_extralight, FontWeight.Light),
    Font(R.font.chivo_light, FontWeight.Normal),
    Font(R.font.chivo_regular, FontWeight.SemiBold),
    Font(R.font.chivo_medium, FontWeight.Bold),
)

private fun TextStyle.c() = copy(fontFamily = Chivo)

private fun accentTone(accent: Color, lightness: Float, saturationScale: Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(accent.toArgb(), hsl)
    hsl[1] = (hsl[1] * saturationScale).coerceIn(0f, 1f)
    hsl[2] = lightness.coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}

@Composable
fun StepsyTheme(
    uiModeOverride: Int? = null,
    drawBackground: Boolean = true,
    accentOverride: Color? = null,
    accentKey: String = AccentColor.DEFAULT.key,
    tintBackground: Boolean = false,
    tintMode: TintMode = TintMode.FILLED,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val themedContext = if (uiModeOverride != null) {
        val cfg = Configuration(configuration).apply {
            val mask = Configuration.UI_MODE_NIGHT_MASK.inv()
            uiMode = (uiMode and mask) or uiModeOverride
        }
        context.createConfigurationContext(cfg)
    } else {
        null
    }
    val dark = if (themedContext != null) {
        themedContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    } else {
        (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    @Composable
    fun palette(id: Int): Color = if (themedContext != null) {
        Color(ContextCompat.getColor(themedContext, id))
    } else {
        colorResource(id)
    }
    val accentOption = AccentColor.fromKey(accentKey)
    val dynamicAccent = palette(R.color.colorAccentDynamic)
    val accent = accentOverride ?: when (accentOption) {
        AccentColor.DYNAMIC -> dynamicAccent
        AccentColor.DEFAULT -> palette(R.color.colorAccent)
        else -> if (dark) accentOption.dark else accentOption.light
    }
    val accentBright = lerp(accent, Color.White, 0.10f)
    val accentHsl = FloatArray(3)
    ColorUtils.colorToHSL(accent.toArgb(), accentHsl)
    val accentLightness = accentHsl[2]
    val accentDeep = accentTone(
        accent,
        lightness = if (dark) (accentLightness - 0.21f).coerceAtLeast(0.46f)
        else (accentLightness - 0.15f).coerceAtLeast(0.24f),
        saturationScale = if (dark) 0.68f else 1.05f,
    )
    val accentSoft = accentTone(
        accent,
        lightness = if (dark) (accentLightness + 0.09f).coerceAtMost(0.92f)
        else (accentLightness + 0.24f).coerceAtMost(0.74f),
        saturationScale = if (dark) 0.76f else 0.86f,
    )
    val special = palette(R.color.colorSpecial)
    val background = if (tintBackground) {
        if (dark) lerp(accent, Color.Black, 0.80f) else lerp(accent, Color.White, 0.90f)
    } else {
        palette(R.color.colorBackground)
    }
    val surface = if (tintBackground) background else palette(R.color.colorSurface)
    val onSurface = palette(R.color.colorOnSurface)
    val primary = palette(R.color.colorPrimary)
    val flat = tintMode != TintMode.FILLED
    val outlined = tintMode == TintMode.OUTLINED
    val outlineBase = lerp(onSurface, accent, 0.25f)
    val dialog = if (flat) {
        background
    } else if (tintBackground) {
        if (dark) lerp(accent, Color.Black, 0.76f) else lerp(accent, Color.White, 0.86f)
    } else {
        palette(R.color.colorDialogSurface)
    }
    val onAccentThreshold = if (dark) 0.18f else 0.34f
    val colors = StepsyColors(
        accent = accent,
        accentBright = accentBright,
        accentSoft = accentSoft,
        accentDeep = accentDeep,
        dynamicAccent = dynamicAccent,
        onAccent = if (accentBright.luminance() > onAccentThreshold) Color(0xFF121212) else Color.White,
        muted = accent.copy(alpha = if (dark) 0.12f else 0.08f),
        card = if (flat) Color.Transparent else if (dark) Color.White.copy(alpha = 0.03f) else Color.Black.copy(alpha = 0.05f),
        cardOutline = if (outlined) outlineBase.copy(alpha = if (dark) 0.14f else 0.12f) else Color.Transparent,
        controlOutline = if (outlined) outlineBase.copy(alpha = if (dark) 0.27f else 0.22f) else Color.Transparent,
        dialogOutline = if (tintMode == TintMode.FILLED) onSurface.copy(alpha = 0.11f)
            else outlineBase.copy(alpha = if (dark) 0.34f else 0.28f),
        pillOutline = when (tintMode) {
            TintMode.FILLED -> Color.Transparent
            TintMode.OUTLINED -> outlineBase.copy(alpha = if (dark) 0.34f else 0.28f)
            TintMode.MINIMAL -> outlineBase.copy(alpha = if (dark) 0.18f else 0.14f)
        },
        flat = flat,
        outlined = outlined,
        background = background,
        dialogSurface = dialog,
        special = special,
        onSpecial = if (special.luminance() > 0.18f) Color(0xFF121212) else Color.White,
        goal = accent,
    )
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = primary, onPrimary = palette(R.color.colorOnPrimary),
        background = colors.background, onBackground = onSurface,
        surface = surface, onSurface = onSurface, onSurfaceVariant = accent,
        surfaceContainer = dialog, surfaceContainerHigh = dialog, outline = accent,
    )
    val t = Typography()
    val typography = t.copy(
        displayLarge = t.displayLarge.c(), displayMedium = t.displayMedium.c(), displaySmall = t.displaySmall.c(),
        headlineLarge = t.headlineLarge.c(), headlineMedium = t.headlineMedium.c(), headlineSmall = t.headlineSmall.c(),
        titleLarge = t.titleLarge.c(), titleMedium = t.titleMedium.c(), titleSmall = t.titleSmall.c(),
        bodyLarge = t.bodyLarge.c(), bodyMedium = t.bodyMedium.c(), bodySmall = t.bodySmall.c(),
        labelLarge = t.labelLarge.c(), labelMedium = t.labelMedium.c(), labelSmall = t.labelSmall.c(),
    )
    CompositionLocalProvider(LocalColors provides colors, LocalStepsyDark provides dark) {
        val view = LocalView.current
        if (drawBackground) {
            DisposableEffect(dark) {
                (view.context as? Activity)?.window?.let { window ->
                    val controller = WindowInsetsControllerCompat(window, view)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                onDispose { }
            }
        }
        MaterialTheme(colorScheme = scheme, typography = typography) {
            if (drawBackground) {
                Surface(color = colors.background, contentColor = onSurface, content = content)
            } else {
                CompositionLocalProvider(LocalContentColor provides onSurface, content = content)
            }
        }
    }
}