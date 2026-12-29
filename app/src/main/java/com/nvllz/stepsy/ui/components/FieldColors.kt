package com.nvllz.stepsy.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Composable
fun fieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = if (StepsyTheme.colors.flat) Color.Transparent else StepsyTheme.colors.muted,
    unfocusedContainerColor = if (StepsyTheme.colors.flat) Color.Transparent else StepsyTheme.colors.muted,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    cursorColor = StepsyTheme.colors.accent,
)

@Composable
fun Modifier.fieldOutline(shape: Shape = RoundedCornerShape(16.dp)): Modifier {
    val c = StepsyTheme.colors
    return if (c.flat) border(1.dp, c.dialogOutline, shape) else this
}

@Composable
fun checkboxColors() = CheckboxDefaults.colors(
    checkedColor = StepsyTheme.colors.accentBright,
    checkmarkColor = StepsyTheme.colors.onAccent,
    uncheckedColor = StepsyTheme.colors.accent.copy(alpha = 0.6f),
    disabledCheckedColor = StepsyTheme.colors.accentBright.copy(alpha = 0.4f),
    disabledUncheckedColor = StepsyTheme.colors.accent.copy(alpha = 0.3f),
    disabledIndeterminateColor = StepsyTheme.colors.accentBright.copy(alpha = 0.4f),
)
