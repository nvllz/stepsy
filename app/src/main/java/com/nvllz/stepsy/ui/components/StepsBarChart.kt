package com.nvllz.stepsy.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nvllz.stepsy.ui.theme.Chivo
import com.nvllz.stepsy.ui.theme.StepsyTheme
import com.nvllz.stepsy.util.Util
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun StepsBarChart(
    values: List<Int>, labels: List<String>, goal: Int, selectedIndex: Int?, boldIndex: Int? = null,
    onBarClick: (Int) -> Unit,
    revealInstant: Boolean = false,
    onReveal: () -> Unit = {},
    valueLabel: (Int) -> String = Util::formatSteps,
    showValues: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val n = values.size
    val appear = remember { Animatable(if (revealInstant) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (appear.value < 1f) appear.animateTo(1f, tween(900, easing = LinearEasing))
        onReveal()
    }
    val onClick by rememberUpdatedState(onBarClick)

    val targetMax = maxOf(values.maxOrNull() ?: 0, 1).toFloat().coerceAtLeast(goal * 1.1f) * 1.05f
    val animated = values.map { animateFloatAsState(it / targetMax, spring(0.6f, Spring.StiffnessLow), label = "bar").value }
    val goalFraction by animateFloatAsState(
        if (goal > 0) goal / targetMax else 0f,
        spring(0.6f, Spring.StiffnessLow),
        label = "goal",
    )

    val onSurface = MaterialTheme.colorScheme.onSurface
    val accent = StepsyTheme.colors.accent
    val accentSoft = StepsyTheme.colors.accentSoft
    val accentDeep = StepsyTheme.colors.accentDeep
    val goalColor = StepsyTheme.colors.goal
    val pillBase = StepsyTheme.colors.background
    val pillOverlay = StepsyTheme.colors.card
    val colors = values.mapIndexed { i, v ->
        val met = goal > 0 && v >= goal
        val dim = if (selectedIndex != null && selectedIndex != i) 0.5f else 1f
        val base = if (met) goalColor else accent.copy(alpha = 0.35f)
        animateColorAsState(base.copy(alpha = base.alpha * dim), tween(350), label = "c").value
    }

    val measurer = rememberTextMeasurer()
    val axisGray = Color(0xFF888888)
    val small = TextStyle(color = axisGray, fontSize = 11.sp, fontFamily = Chivo)
    val label = small.copy(fontSize = 12.sp)
    val stagger = if (n > 1) minOf(0.07f, 0.5f / (n - 1)) else 0f
    fun growth(i: Int) = EaseOutBack.transform(((appear.value - i * stagger) / (1f - stagger * (n - 1))).coerceIn(0f, 1f))

    Canvas(
        modifier.pointerInput(n) {
            detectTapGestures { o -> onClick((o.x / (size.width / n)).toInt().coerceIn(0, n - 1)) }
        },
    ) {
        val base = size.height - 24.dp.toPx()
        val top = 24.dp.toPx()
        val slot = size.width / n
        val barW = slot * 0.62f
        val widestLabel = (labels.maxOfOrNull { measurer.measure(it, label).size.width } ?: 0).toFloat()
        val labelStride = ceil((widestLabel + 4.dp.toPx()) / slot).toInt().coerceAtLeast(1)
        val labelMask = BooleanArray(n)
        if (n == 1) {
            labelMask[0] = true
        } else if (n > 1) {
            val intervals = ((n - 1) / labelStride).coerceAtLeast(1)
            for (k in 0..intervals) {
                labelMask[(k * (n - 1).toFloat() / intervals).roundToInt()] = true
            }
        }
        val maxIdx = values.indices.maxByOrNull { values[it] } ?: -1
        val wideValues = showValues && maxIdx >= 0 &&
            measurer.measure(valueLabel(values[maxIdx]), small).size.width <= slot - 6.dp.toPx()

        fun drawPill(layout: TextLayoutResult, x: Float, y: Float) {
            val topLeft = Offset(x - 3.dp.toPx(), y)
            val pillSize = Size(layout.size.width + 6.dp.toPx(), layout.size.height.toFloat())
            val corner = CornerRadius(layout.size.height / 2f)
            drawRoundRect(pillBase, topLeft = topLeft, size = pillSize, cornerRadius = corner)
            drawRoundRect(pillOverlay, topLeft = topLeft, size = pillSize, cornerRadius = corner)
            drawText(layout, topLeft = Offset(x, y))
        }

        if (goal > 0) {
            val y = base - goalFraction * (base - top)
            drawLine(accent.copy(alpha = 0.5f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 12f)))
        }
        animated.forEachIndexed { i, a ->
            val g = growth(i)
            val h = (a * (base - top) * g).coerceIn(0f, base - top)
            val left = i * slot + (slot - barW) / 2
            val bold = boldIndex == i
            val metBrush = if (goal > 0 && values[i] >= goal) Brush.verticalGradient(
                listOf(accentSoft, goalColor, accentDeep),
                startY = base - h, endY = base,
            ) else null
            if (metBrush != null) {
                drawRoundRect(metBrush, Offset(left, base - h), Size(barW, h),
                    CornerRadius(minOf(barW / 2, 8.dp.toPx(), h / 2)), alpha = colors[i].alpha)
            } else {
                drawRoundRect(colors[i], Offset(left, base - h), Size(barW, h), CornerRadius(minOf(barW / 2, 8.dp.toPx(), h / 2)))
            }
            labels.getOrNull(i)?.takeIf { labelMask[i] }?.let {
                val st = if (bold) label.copy(fontWeight = FontWeight.SemiBold, color = onSurface) else label
                val l = measurer.measure(it, st)
                drawText(l, topLeft = Offset(i * slot + (slot - l.size.width) / 2, base + 4.dp.toPx()))
            }
            if (showValues && values[i] > 0 && g > 0.98f && (wideValues || i == maxIdx || i == boldIndex || i == selectedIndex)) {
                val st = if (bold) small.copy(fontWeight = FontWeight.SemiBold, color = onSurface) else small
                val l = measurer.measure(valueLabel(values[i]), st)
                drawPill(l, i * slot + (slot - l.size.width) / 2, base - h - l.size.height - 2.dp.toPx())
            }
        }
    }
}
