package com.nvllz.stepsy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Immutable
data class HeroRamp(val laps: List<Color>, val peak: Color, val sheen: Color)

@Composable
fun heroRamp(): HeroRamp {
    val c = StepsyTheme.colors
    val dark = StepsyTheme.dark
    return HeroRamp(
        laps = List(5) { i -> lerp(c.accentDeep, c.accentSoft, i / 4f) },
        peak = lerp(c.accentSoft, Color.White, if (dark) 0.35f else 0.30f),
        sheen = c.accentSoft,
    )
}

@Composable
fun lapPalette(): List<Color> = heroRamp().laps

fun lapOf(palette: List<Color>, i: Int): Color = palette[Math.floorMod(i, palette.size)]
