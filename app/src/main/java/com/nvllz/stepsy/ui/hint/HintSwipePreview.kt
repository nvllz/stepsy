package com.nvllz.stepsy.ui.hint

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

private enum class PreviewTransition { RANGE, DAY }

private data class PreviewMove(
    val transition: PreviewTransition,
    val target: Int,
    val holdMs: Int,
)

private val PREVIEW_MOVES = listOf(
    PreviewMove(PreviewTransition.RANGE, 1, DELAY_LONG),
    PreviewMove(PreviewTransition.RANGE, 0, DELAY_LONG),
    PreviewMove(PreviewTransition.DAY, 1, DELAY_SHORT),
    PreviewMove(PreviewTransition.DAY, 2, DELAY_LONG),
    PreviewMove(PreviewTransition.DAY, 1, DELAY_MEDIUM),
    PreviewMove(PreviewTransition.DAY, 0, DELAY_SHORT),
)

@Composable
fun HintSwipePreview(
    todayLabel: String,
    past7Label: String,
    yesterdayLabel: String,
    twoDaysAgoLabel: String,
    modifier: Modifier = Modifier,
) {
    val rangePos = remember { Animatable(0f) }
    var dayIndex by remember { mutableIntStateOf(0) }
    val handleX = remember { Animatable(1f) }
    val handleAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        var rangeTarget = 0
        var currentDay = 0
        while (true) {
            for (move in PREVIEW_MOVES) {
                delay(move.holdMs.toLong())
                val fingerMovesLeft = when (move.transition) {
                    PreviewTransition.RANGE -> move.target > rangeTarget
                    PreviewTransition.DAY -> move.target < currentDay
                }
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
                when (move.transition) {
                    PreviewTransition.RANGE -> {
                        rangeTarget = move.target
                        coroutineScope {
                            launch {
                                handleAlpha.animateTo(0f, tween(FADE_MS, easing = FastOutSlowInEasing))
                            }
                            rangePos.animateTo(
                                move.target.toFloat(),
                                tween(PAGE_MS, easing = FastOutSlowInEasing),
                            )
                        }
                    }
                    PreviewTransition.DAY -> {
                        currentDay = move.target
                        dayIndex = currentDay
                        handleAlpha.animateTo(0f, tween(FADE_MS, easing = FastOutSlowInEasing))
                    }
                }
            }
        }
    }
    PreviewSurface(modifier) {
        val pageWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val dayLabel = when (dayIndex) {
            0 -> todayLabel
            1 -> yesterdayLabel
            else -> twoDaysAgoLabel
        }
        PreviewPage(
            past7Label,
            countDigits = 5,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = (1f - rangePos.value) * pageWidthPx },
        )
        PreviewPage(
            dayLabel,
            countDigits = when (dayIndex) {
                0 -> 5
                1 -> 4
                else -> 3
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = -rangePos.value * pageWidthPx },
        )
        PreviewSwipeHandle(handleX, handleAlpha)
    }
}
