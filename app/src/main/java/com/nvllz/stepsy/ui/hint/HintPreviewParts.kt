package com.nvllz.stepsy.ui.hint

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nvllz.stepsy.ui.theme.StepsyTheme
import kotlin.random.Random

internal const val SWIPE_MS = 200
internal const val SWIPE_JITTER_MS = 25
internal const val PAGE_MS = 300
internal const val FADE_MS = 200
internal const val DELAY_SHORT = 380
internal const val DELAY_MEDIUM = 750
internal const val DELAY_LONG = 1200
internal const val HANDLE_EDGE_JITTER = 0.14f
internal const val PREVIEW_SCALE = 0.8f

internal val PreviewLabelSize = (12f * PREVIEW_SCALE).sp
internal val PreviewLabelTracking = (2f * PREVIEW_SCALE).sp
internal val PreviewGap = 10.dp * PREVIEW_SCALE
internal val PreviewStepsGap = 6.dp * PREVIEW_SCALE
private val PreviewCountDigitWidth = 18.dp * PREVIEW_SCALE
internal val PreviewCountHeight = 40.dp * PREVIEW_SCALE
private val PreviewCountRadius = 10.dp * PREVIEW_SCALE
private val PreviewStepsWidth = 28.dp * PREVIEW_SCALE
private val PreviewStepsHeight = 12.dp * PREVIEW_SCALE
private val PreviewStepsRadius = 6.dp * PREVIEW_SCALE
private val PreviewPad = 16.dp
private val PreviewHandleSize = 28.dp

internal fun Random.edgeX(rightSide: Boolean): Float {
    val jitter = nextFloat() * HANDLE_EDGE_JITTER
    return if (rightSide) 1f - jitter else jitter
}

@Composable
internal fun PreviewSurface(
    modifier: Modifier,
    height: Dp = 104.dp,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val c = StepsyTheme.colors
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(c.card)
            .then(
                when {
                    c.outlined -> Modifier.border(1.dp, c.cardOutline, shape)
                    c.flat -> Modifier
                    else -> Modifier.border(1.dp, c.accent.copy(alpha = 0.22f), shape)
                }
            )
            .clearAndSetSemantics {},
        content = content,
    )
}

@Composable
internal fun BoxWithConstraintsScope.PreviewSwipeHandle(
    handleX: Animatable<Float, AnimationVector1D>,
    handleAlpha: Animatable<Float, AnimationVector1D>,
) {
    val density = LocalDensity.current
    val pageWidthPx = with(density) { maxWidth.toPx() }
    val handleSizePx = with(density) { PreviewHandleSize.toPx() }
    val padPx = with(density) { PreviewPad.toPx() }
    val travelPx = (pageWidthPx - handleSizePx - 2 * padPx).coerceAtLeast(0f)
    Box(
        Modifier
            .align(AbsoluteAlignment.BottomLeft)
            .absolutePadding(left = PreviewPad, bottom = 8.dp)
            .graphicsLayer {
                val a = handleAlpha.value
                translationX = travelPx * handleX.value
                alpha = a
                val s = 0.75f + 0.25f * a
                scaleX = s
                scaleY = s
            }
            .size(PreviewHandleSize)
            .clip(CircleShape)
            .background(StepsyTheme.colors.accent.copy(alpha = 0.22f)),
    )
}

@Composable
internal fun PreviewPage(label: String, countDigits: Int, modifier: Modifier = Modifier) {
    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label.uppercase(),
            fontSize = PreviewLabelSize,
            letterSpacing = PreviewLabelTracking,
            fontWeight = FontWeight.SemiBold,
            color = StepsyTheme.colors.accent,
            maxLines = 1,
        )
        Spacer(Modifier.height(PreviewGap))
        Box(
            Modifier
                .width(PreviewCountDigitWidth * countDigits)
                .height(PreviewCountHeight)
                .clip(RoundedCornerShape(PreviewCountRadius))
                .background(StepsyTheme.colors.accent.copy(alpha = 0.20f)),
        )
        Spacer(Modifier.height(PreviewStepsGap))
        Box(
            Modifier
                .width(PreviewStepsWidth)
                .height(PreviewStepsHeight)
                .clip(RoundedCornerShape(PreviewStepsRadius))
                .background(StepsyTheme.colors.accent.copy(alpha = 0.16f)),
        )
    }
}
