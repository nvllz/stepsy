package com.nvllz.stepsy.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: Int? = null,
    outlined: Boolean = false,
) {
    val c = StepsyTheme.colors
    val shape = CircleShape
    Button(
        onClick,
        modifier.heightIn(min = 48.dp)
            .then(if (outlined) Modifier.border(1.dp, c.dialogOutline, shape) else Modifier),
        enabled = enabled,
        shape = shape,
        elevation = if (outlined) null else ButtonDefaults.buttonElevation(),
        colors = if (outlined) ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = c.accent,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = c.accent.copy(alpha = 0.38f),
        ) else ButtonDefaults.buttonColors(
            containerColor = c.accentBright,
            contentColor = c.onAccent,
        ),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    }
}
