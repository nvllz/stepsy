package com.nvllz.stepsy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.nvllz.stepsy.ui.theme.StepsyTheme

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = StepsyTheme.colors
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = modifier.fillMaxWidth().clip(shape)
            .background(c.card)
            .then(if (c.outlined) Modifier.border(1.dp, c.cardOutline, shape) else Modifier)
            .padding(12.dp),
        content = content,
    )
}
