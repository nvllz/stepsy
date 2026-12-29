package com.nvllz.stepsy.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    outlined: Boolean = false,
) {
    val c = StepsyTheme.colors
    val shape = CircleShape
    Button(
        onClick,
        modifier.heightIn(min = 48.dp)
            .then(if (outlined) Modifier.border(1.dp, c.dialogOutline, shape) else Modifier),
        shape = shape,
        elevation = null,
        colors = if (outlined) ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ) else ButtonDefaults.buttonColors(
            containerColor = c.muted,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) { Text(text, fontWeight = FontWeight.SemiBold) }
}
