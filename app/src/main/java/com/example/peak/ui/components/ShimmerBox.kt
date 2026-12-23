package com.example.peak.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform

private const val SHIMMER_ANIMATION_RANGE = 1000f

@Composable
fun rememberShimmerOffsetState(): State<Float> {
    val transition = rememberInfiniteTransition(label = "ShimmerTransition")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = SHIMMER_ANIMATION_RANGE,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ShimmerTranslation"
    )
}

/**
 * A lightweight, reusable shimmer placeholder for Android TV.
 * Caches a single LinearGradient shader in drawWithCache and translates the canvas
 * in the draw phase to avoid per-frame Brush allocations and recompositions.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shimmerColor: Color = Color.White.copy(alpha = 0.1f),
    backgroundColor: Color = Color(0xFF1A1A1A),
    shimmerOffsetState: State<Float>? = null,
    enabled: Boolean = true
) {
    val offsetState = if (enabled) {
        shimmerOffsetState ?: rememberShimmerOffsetState()
    } else {
        null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                if (offsetState == null) {
                    onDrawBehind {
                        drawRect(color = backgroundColor)
                    }
                } else {
                    val bandWidth = size.width.coerceAtLeast(1f)
                    val bandHeight = size.height.coerceAtLeast(1f)
                    val shimmerBrush = Brush.linearGradient(
                        colors = listOf(
                            backgroundColor,
                            shimmerColor,
                            backgroundColor,
                        ),
                        start = Offset.Zero,
                        end = Offset(x = bandWidth, y = bandHeight)
                    )
                    onDrawBehind {
                        val progress = (offsetState.value / SHIMMER_ANIMATION_RANGE).coerceIn(0f, 1f)
                        val dx = (progress * 2f - 1f) * bandWidth
                        val dy = (progress * 2f - 1f) * bandHeight
                        withTransform({ translate(left = dx, top = dy) }) {
                            drawRect(
                                brush = shimmerBrush,
                                topLeft = Offset(x = -dx, y = -dy),
                                size = size
                            )
                        }
                    }
                }
            }
    )
}
