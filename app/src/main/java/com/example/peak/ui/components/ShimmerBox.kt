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

@Composable
fun rememberShimmerOffsetState(): State<Float> {
    val transition = rememberInfiniteTransition(label = "ShimmerTransition")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ShimmerTranslation"
    )
}

/**
 * A lightweight, reusable shimmer placeholder for Android TV.
 * Reads animation offset in the draw phase to avoid per-frame recompositions.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shimmerColor: Color = Color.White.copy(alpha = 0.1f),
    backgroundColor: Color = Color(0xFF1A1A1A),
    shimmerOffsetState: State<Float>? = null
) {
    val offsetState = shimmerOffsetState ?: rememberShimmerOffsetState()

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val colors = listOf(
                    backgroundColor,
                    shimmerColor,
                    backgroundColor,
                )
                onDrawBehind {
                    val translateAnim = offsetState.value
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = colors,
                            start = Offset.Zero,
                            end = Offset(x = translateAnim, y = translateAnim)
                        )
                    )
                }
            }
    )
}
