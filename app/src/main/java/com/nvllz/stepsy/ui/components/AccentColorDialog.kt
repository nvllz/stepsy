package com.nvllz.stepsy.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.theme.AccentColor
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Composable
fun AccentColorDialog(
    selectedKey: String,
    onSelect: (AccentColor) -> Unit,
    onDismiss: () -> Unit,
) {
    val selected = AccentColor.fromKey(selectedKey)
    StepsyDialog(
        title = stringResource(R.string.accent_color),
        onDismiss = onDismiss,
        dismissText = null,
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AccentColor.entries.chunked(4).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { option ->
                        AccentSwatch(
                            option = option,
                            selected = option == selected,
                            onClick = { onSelect(option) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AccentColorCircle(
    option: AccentColor,
    modifier: Modifier = Modifier,
    borderWidth: Dp = 1.dp,
    borderColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
) {
    val color = if (option.isDynamic) {
        StepsyTheme.colors.dynamicAccent
    } else if (StepsyTheme.dark) {
        option.dark
    } else {
        option.light
    }
    Box(
        modifier.clip(CircleShape)
            .background(color)
            .border(borderWidth, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (option.isDynamic) {
            val iconThreshold = if (StepsyTheme.dark) 0.18f else 0.34f
            Icon(
                painterResource(R.drawable.ic_palette),
                contentDescription = null,
                tint = if (color.luminance() > iconThreshold) Color(0xFF121212) else Color.White,
                modifier = Modifier.fillMaxSize(0.50f),
            )
        }
    }
}

@Composable
private fun AccentSwatch(
    option: AccentColor,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 3.dp else 1.dp,
        animationSpec = tween(160),
        label = "accentSwatchBorderWidth",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        },
        animationSpec = tween(160),
        label = "accentSwatchBorderColor",
    )
    Box(
        modifier.aspectRatio(1f)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
    ) {
        AccentColorCircle(
            option = option,
            modifier = Modifier.fillMaxSize(),
            borderWidth = borderWidth,
            borderColor = borderColor,
        )
    }
}
