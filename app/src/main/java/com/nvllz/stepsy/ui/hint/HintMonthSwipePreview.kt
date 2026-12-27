package com.nvllz.stepsy.ui.hint

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nvllz.stepsy.R
import com.nvllz.stepsy.ui.theme.StepsyTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

private const val TOUCH_MIN_MS = 110
private const val TOUCH_MAX_MS = 170
private const val HIGHLIGHT_IN_MS = 95
private const val HIGHLIGHT_HOLD_MS = 55
private const val HIGHLIGHT_OUT_MS = 120
private const val SLIDE_MS = 360
private const val EXIT_SLIDE_MS = 230

private val SlideEasing = CubicBezierEasing(0.2f, 0.8f, 0.3f, 1f)
private val ExitSlideEasing = CubicBezierEasing(0.35f, 0f, 0.15f, 1f)

private val HeaderBoxSize = 48.dp * PREVIEW_SCALE
private val HeaderIconSize = 24.dp * PREVIEW_SCALE
private val HeaderTitleSize = (16f * PREVIEW_SCALE).sp
private val HeaderTitlePadH = 12.dp * PREVIEW_SCALE
private val HeaderTitlePadV = 6.dp * PREVIEW_SCALE
private val HeaderPadH = 16.dp * PREVIEW_SCALE

private data class MonthPreviewMove(val target: Int, val waitBeforeMs: Int)

private val MONTH_PREVIEW_MOVES = listOf(
    MonthPreviewMove(1, DELAY_LONG),
    MonthPreviewMove(2, 0),
    MonthPreviewMove(1, DELAY_LONG),
    MonthPreviewMove(0, DELAY_MEDIUM),
)

@Composable
fun HintMonthSwipePreview(
    currentMonthLabel: String,
    previousMonthLabel: String,
    twoMonthsAgoLabel: String,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(currentMonthLabel, previousMonthLabel, twoMonthsAgoLabel)
    var monthPage by remember { mutableIntStateOf(0) }
    var tapPosition by remember { mutableFloatStateOf(0.5f) }
    var tapVertical by remember { mutableFloatStateOf(0f) }
    val headerOffset = remember { Animatable(0f) }
    val heroOffset = remember { Animatable(-1f) }
    val highlight = remember { Animatable(0f) }
    val tapAlpha = remember { Animatable(0f) }
    val handleX = remember { Animatable(1f) }
    val handleAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        var current = 0
        while (true) {
            delay(DELAY_LONG.toLong())
            tapPosition = 0.06f + Random.nextFloat() * 0.88f
            tapVertical = -0.55f + Random.nextFloat() * 1.1f
            tapAlpha.snapTo(0f)
            highlight.snapTo(0f)
            val touchMs = Random.nextInt(TOUCH_MIN_MS, TOUCH_MAX_MS + 1)
            val touchInMs = (touchMs * 0.4f).toInt()
            val touchHoldMs = (touchMs * 0.2f).toInt()
            val touchOutMs = touchMs - touchInMs - touchHoldMs
            coroutineScope {
                launch {
                    tapAlpha.animateTo(1f, tween(touchInMs, easing = FastOutSlowInEasing))
                    delay(touchHoldMs.toLong())
                    tapAlpha.animateTo(0f, tween(touchOutMs, easing = FastOutSlowInEasing))
                }
                launch {
                    highlight.animateTo(1f, tween(HIGHLIGHT_IN_MS, easing = FastOutSlowInEasing))
                    delay(HIGHLIGHT_HOLD_MS.toLong())
                    highlight.animateTo(0f, tween(HIGHLIGHT_OUT_MS, easing = FastOutSlowInEasing))
                }
            }
            headerOffset.animateTo(1f, tween(SLIDE_MS, easing = SlideEasing))
            heroOffset.animateTo(0f, tween(SLIDE_MS, easing = SlideEasing))
            for (move in MONTH_PREVIEW_MOVES) {
                if (move.waitBeforeMs > 0) delay(move.waitBeforeMs.toLong())
                val fingerMovesLeft = move.target < current
                val startX = Random.edgeX(rightSide = fingerMovesLeft)
                val endX = Random.edgeX(rightSide = !fingerMovesLeft)
                val gestureMs = SWIPE_MS + Random.nextInt(-SWIPE_JITTER_MS, SWIPE_JITTER_MS + 1)
                handleX.snapTo(startX)
                coroutineScope {
                    launch {
                        handleAlpha.animateTo(1f, tween(FADE_MS, easing = FastOutSlowInEasing))
                    }
                    handleX.animateTo(endX, tween(gestureMs, easing = FastOutSlowInEasing))
                }
                current = move.target
                monthPage = current
                coroutineScope {
                    launch {
                        handleAlpha.animateTo(0f, tween(FADE_MS, easing = FastOutSlowInEasing))
                    }
                    delay(PAGE_MS.toLong())
                }
            }
            delay(DELAY_LONG.toLong())
            heroOffset.animateTo(-1f, tween(EXIT_SLIDE_MS, easing = ExitSlideEasing))
            headerOffset.animateTo(0f, tween(EXIT_SLIDE_MS, easing = ExitSlideEasing))
        }
    }
    PreviewSurface(modifier) {
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
        AnimatedContent(
            targetState = monthPage,
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, (heroOffset.value * heightPx).roundToInt()) },
            contentAlignment = Alignment.Center,
            transitionSpec = {
                val dir = if (targetState > initialState) -1 else 1
                slideInHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { dir * it }
                    .togetherWith(
                        slideOutHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { -dir * it },
                    ) using SizeTransform(clip = false)
            },
            label = "hintMonthPage",
        ) { page ->
            PreviewPage(labels[page], countDigits = 6, modifier = Modifier.fillMaxSize())
        }
        PreviewMonthHeader(
            title = labels[0],
            tapPosition = tapPosition,
            tapVertical = tapVertical,
            highlight = { highlight.value },
            tapAlpha = { tapAlpha.value },
            modifier = Modifier
                .align(Alignment.Center)
                .offset { IntOffset(0, (headerOffset.value * heightPx).roundToInt()) },
        )
        PreviewSwipeHandle(handleX, handleAlpha)
    }
}

@Composable
private fun PreviewMonthHeader(
    title: String,
    tapPosition: Float,
    tapVertical: Float,
    highlight: () -> Float,
    tapAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    var labelSize by remember { mutableStateOf(IntSize.Zero) }
    val pillColor = StepsyTheme.colors.accent
    val iconTint = MaterialTheme.colorScheme.onSurface
    Row(
        modifier.fillMaxWidth().height(HeaderBoxSize).padding(horizontal = HeaderPadH),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(HeaderBoxSize), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                null,
                Modifier.size(HeaderIconSize).rotate(180f),
                tint = iconTint,
            )
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .onSizeChanged { labelSize = it }
                    .drawBehind {
                        val h = highlight().coerceIn(0f, 1f)
                        if (h > 0f) {
                            drawRoundRect(
                                color = pillColor.copy(alpha = 0.08f * h),
                                cornerRadius = CornerRadius(size.height / 2f),
                            )
                        }
                    }
                    .padding(horizontal = HeaderTitlePadH, vertical = HeaderTitlePadV),
            ) {
                Text(
                    title,
                    fontSize = HeaderTitleSize,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        translationX = (tapPosition - 0.5f) * labelSize.width
                        translationY = tapVertical * labelSize.height
                        val a = tapAlpha()
                        alpha = a
                        val s = 0.7f + 0.3f * a
                        scaleX = s
                        scaleY = s
                    }
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(StepsyTheme.colors.accent.copy(alpha = 0.22f)),
            )
        }
        Box(Modifier.size(HeaderBoxSize), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                null,
                Modifier.size(HeaderIconSize).graphicsLayer(alpha = 0.2f),
                tint = iconTint,
            )
        }
    }
}
