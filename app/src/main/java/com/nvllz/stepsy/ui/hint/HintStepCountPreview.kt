package com.nvllz.stepsy.ui.hint

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nvllz.stepsy.ui.components.HeroBar
import com.nvllz.stepsy.ui.components.NumberTextField
import com.nvllz.stepsy.ui.components.StepsyDialogCard
import com.nvllz.stepsy.ui.components.StepsyDialogCardPadding
import com.nvllz.stepsy.ui.theme.Chivo
import com.nvllz.stepsy.ui.theme.StepsyTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private const val STEP_HERO_SCALE = 0.8f
private const val STEP_TOUCH_MIN_MS = 240
private const val STEP_TOUCH_MAX_MS = 320
private const val STEP_DIALOG_IN_MS = 260
private const val STEP_DIALOG_OUT_MS = 320
private const val STEP_DIALOG_HOLD_MS = 2400
private const val STEP_DIALOG_SCALE = 0.68f
private const val STEP_START_DELAY_MS = DELAY_LONG
private const val STEP_DAY_DELAY_MS = DELAY_MEDIUM
private const val STEP_SWIPE_DELAY_MS = 420
private val StepLabelSize = (12f * STEP_HERO_SCALE).sp
private val StepLabelLineHeight = (24f * STEP_HERO_SCALE).sp
private val StepLabelTracking = (2f * STEP_HERO_SCALE).sp
private val StepHeaderHeight = 30.dp * STEP_HERO_SCALE
private val StepHeaderBottomPad = 6.dp * STEP_HERO_SCALE
private val StepCountSize = (56f * STEP_HERO_SCALE).sp
private val StepCountLineHeight = (60f * STEP_HERO_SCALE).sp
private val StepStepsOffset = (-2).dp * STEP_HERO_SCALE
private val StepBarTopPad = 18.dp * STEP_HERO_SCALE
private val StepBarBottomPad = 8.dp * STEP_HERO_SCALE
private val StepBarHeight = 20.dp * STEP_HERO_SCALE
private val StepTouchSize = 22.dp
private val StepPreviewHeight = 176.dp

private data class StepPreviewDay(
    val label: String,
    val stepsLabel: String,
    val countText: String,
    val dialogTitle: String,
    val barProgress: Float?,
)

@Composable
fun HintStepCountPreview(
    todayLabel: String,
    todayStepsLabel: String,
    todayCountText: String,
    todayDialogTitle: String,
    todayProgress: Float?,
    previousDayLabel: String,
    previousStepsLabel: String,
    previousCountText: String,
    previousDialogTitle: String,
    previousProgress: Float?,
    cancelLabel: String,
    okLabel: String,
    modifier: Modifier = Modifier,
) {
    val touchAlpha = remember { Animatable(0f) }
    val dialogIn = remember { Animatable(0f) }
    val dialogY = remember { Animatable(0f) }
    val handleX = remember { Animatable(1f) }
    val handleAlpha = remember { Animatable(0f) }
    var activeDay by remember { mutableIntStateOf(0) }
    var tapX by remember { mutableFloatStateOf(0.5f) }
    var tapY by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        suspend fun tapCount() {
            touchAlpha.snapTo(0f)
            tapX = 0.1f + Random.nextFloat() * 0.8f
            tapY = -0.3f + Random.nextFloat() * 0.6f
            val touchMs = Random.nextInt(STEP_TOUCH_MIN_MS, STEP_TOUCH_MAX_MS + 1)
            val touchInMs = (touchMs * 0.4f).toInt()
            val touchHoldMs = (touchMs * 0.2f).toInt()
            val touchOutMs = touchMs - touchInMs - touchHoldMs
            touchAlpha.animateTo(1f, tween(touchInMs, easing = FastOutSlowInEasing))
            delay(touchHoldMs.toLong())
            touchAlpha.animateTo(0f, tween(touchOutMs, easing = FastOutSlowInEasing))
            delay(70)
        }

        suspend fun showDialog() {
            dialogY.snapTo(0f)
            dialogIn.snapTo(0f)
            dialogIn.animateTo(1f, tween(STEP_DIALOG_IN_MS, easing = FastOutSlowInEasing))
            delay(STEP_DIALOG_HOLD_MS.toLong())
            dialogY.animateTo(1f, tween(STEP_DIALOG_OUT_MS, easing = FastOutSlowInEasing))
            dialogIn.snapTo(0f)
            dialogY.snapTo(0f)
        }

        suspend fun swipeDay(toPrevious: Boolean) {
            val fingerMovesLeft = !toPrevious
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
            activeDay = if (toPrevious) 1 else 0
            handleAlpha.animateTo(0f, tween(FADE_MS, easing = FastOutSlowInEasing))
        }

        while (true) {
            activeDay = 0
            touchAlpha.snapTo(0f)
            dialogIn.snapTo(0f)
            dialogY.snapTo(0f)
            delay(STEP_START_DELAY_MS.toLong())
            tapCount()
            showDialog()
            delay(STEP_SWIPE_DELAY_MS.toLong())
            swipeDay(toPrevious = true)
            delay(STEP_DAY_DELAY_MS.toLong())
            tapCount()
            showDialog()
            delay(STEP_SWIPE_DELAY_MS.toLong())
            swipeDay(toPrevious = false)
            delay(DELAY_SHORT.toLong())
        }
    }
    val todayDay = StepPreviewDay(
        todayLabel,
        todayStepsLabel,
        todayCountText,
        todayDialogTitle,
        todayProgress,
    )
    val previousDay = StepPreviewDay(
        previousDayLabel,
        previousStepsLabel,
        previousCountText,
        previousDialogTitle,
        previousProgress,
    )
    val active = if (activeDay == 0) todayDay else previousDay
    PreviewSurface(
        modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        },
        height = StepPreviewHeight,
    ) {
        val density = LocalDensity.current
        val heightPx = with(density) { maxHeight.toPx() }
        val dialogSlidePx = heightPx + with(density) { 120.dp.toPx() }
        val dialogBaseWidth = maxWidth + StepsyDialogCardPadding * 2f
        val dialogWidth = dialogBaseWidth * STEP_DIALOG_SCALE
        PreviewStepHero(
            day = active,
            tapX = tapX,
            tapY = tapY,
            touchAlpha = { touchAlpha.value },
            modifier = Modifier
                .align(Alignment.Center)
                .width(dialogWidth)
                .fillMaxHeight(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = (dialogIn.value * (1f - dialogY.value).coerceIn(0f, 1f))
                        .coerceIn(0f, 1f) * 0.32f
                }
                .background(Color.Black),
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .wrapContentSize(align = Alignment.Center, unbounded = true),
        ) {
            StepsyDialogCard(
                title = active.dialogTitle,
                onDismiss = {},
                confirmText = okLabel,
                onConfirm = {},
                dismissText = cancelLabel,
                modifier = Modifier
                    .requiredWidth(dialogBaseWidth)
                    .graphicsLayer {
                        val p = dialogIn.value
                        alpha = p
                        val scale = STEP_DIALOG_SCALE * (0.9f + 0.1f * p)
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - p) * 10.dp.toPx() - dialogY.value * dialogSlidePx
                    },
            ) {
                NumberTextField(
                    value = TextFieldValue(active.countText),
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PreviewSwipeHandle(handleX, handleAlpha)
    }
}

@Composable
private fun PreviewStepHero(
    day: StepPreviewDay,
    tapX: Float,
    tapY: Float,
    touchAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    var countSize by remember { mutableStateOf(IntSize.Zero) }
    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().height(StepHeaderHeight),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.label.uppercase(),
                modifier = Modifier.padding(bottom = StepHeaderBottomPad),
                fontSize = StepLabelSize,
                lineHeight = StepLabelLineHeight,
                letterSpacing = StepLabelTracking,
                fontWeight = FontWeight.SemiBold,
                color = StepsyTheme.colors.accent,
                maxLines = 1,
            )
        }
        Box(
            Modifier.onSizeChanged { countSize = it },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.countText,
                style = TextStyle(
                    fontSize = StepCountSize,
                    lineHeight = StepCountLineHeight,
                    fontWeight = FontWeight.Bold,
                    fontFamily = Chivo,
                    fontFeatureSettings = "tnum",
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                maxLines = 1,
            )
            Box(
                Modifier
                    .graphicsLayer {
                        translationX = (tapX - 0.5f) * countSize.width
                        translationY = tapY * countSize.height
                        val a = touchAlpha()
                        alpha = a
                        val s = 0.7f + 0.3f * a
                        scaleX = s
                        scaleY = s
                    }
                    .size(StepTouchSize)
                    .clip(CircleShape)
                    .background(StepsyTheme.colors.accent.copy(alpha = 0.22f)),
            )
        }
        Text(
            day.stepsLabel.uppercase(),
            modifier = Modifier.offset(y = StepStepsOffset),
            fontSize = StepLabelSize,
            lineHeight = StepLabelLineHeight,
            letterSpacing = StepLabelTracking,
            fontWeight = FontWeight.SemiBold,
            color = StepsyTheme.colors.accent,
            maxLines = 1,
        )
        val barProgress = day.barProgress
        if (barProgress != null) {
            val target = barProgress.coerceIn(0f, 10f)
            val barAnim = remember { Animatable(target) }
            val barShown = barAnim.asState()
            LaunchedEffect(target) {
                barAnim.animateTo(
                    target,
                    spring(dampingRatio = 1f, stiffness = Spring.StiffnessLow),
                )
            }
            HeroBar(
                shown = barShown,
                modifier = Modifier.padding(top = StepBarTopPad, bottom = StepBarBottomPad),
                height = StepBarHeight,
            )
        }
    }
}
