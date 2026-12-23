package com.example.peak.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

private const val BAKED_GRADIENT_WIDTH = 320
private const val MIN_BAKED_GRADIENT_HEIGHT = 90
private const val MAX_BAKED_GRADIENT_HEIGHT = 360
private const val REFERENCE_RADIAL_RADIUS_PX = 1500f

private var cachedOverlayWidthPx: Int = -1
private var cachedOverlayHeightPx: Int = -1
private var cachedOverlayBitmap: ImageBitmap? = null

private fun obtainBakedGradientsBitmap(
    targetWidthPx: Int,
    targetHeightPx: Int,
    density: Density,
    layoutDirection: LayoutDirection
): ImageBitmap {
    val existing = cachedOverlayBitmap
    if (existing != null &&
        cachedOverlayWidthPx == targetWidthPx &&
        cachedOverlayHeightPx == targetHeightPx
    ) {
        return existing
    }

    val aspect = targetWidthPx.toFloat() / targetHeightPx.toFloat().coerceAtLeast(1f)
    val bakedWidthInt = BAKED_GRADIENT_WIDTH
    val bakedHeightInt = (bakedWidthInt / aspect).roundToInt()
        .coerceIn(MIN_BAKED_GRADIENT_HEIGHT, MAX_BAKED_GRADIENT_HEIGHT)
    val bakedWidth = bakedWidthInt.toFloat()
    val bakedHeight = bakedHeightInt.toFloat()

    val navyDark = Color(0xFF040B16)
    val navyMedium = Color(0xFF061124)
    val navyLight = Color(0xFF0A1C36)

    // 1. Left Sidebar & Hero Content Readability Fade
    val horizontalBrush = Brush.horizontalGradient(
        0.0f to navyDark.copy(alpha = 0.95f),
        0.2f to navyDark.copy(alpha = 0.85f),
        0.4f to navyDark.copy(alpha = 0.50f),
        0.7f to Color.Transparent,
        startX = 0f,
        endX = bakedWidth
    )

    // 2. Vertical Blend (Hero to Rows)
    val verticalBrush = Brush.verticalGradient(
        0.0f to navyDark.copy(alpha = 0.30f),
        0.4f to Color.Transparent,
        0.6f to navyMedium.copy(alpha = 0.40f),
        1.0f to navyDark.copy(alpha = 0.90f),
        startY = 0f,
        endY = bakedHeight
    )

    // 3. Ambient Blue Vignette (Bottom-Right lighting), scaled proportionally to baked space
    val scaledRadialRadius = (
        REFERENCE_RADIAL_RADIUS_PX * (bakedWidth / targetWidthPx.toFloat().coerceAtLeast(1f))
        ).coerceAtLeast(1f)
    val radialBrush = Brush.radialGradient(
        colors = listOf(
            Color.Transparent,
            navyLight.copy(alpha = 0.15f)
        ),
        center = Offset(bakedWidth, bakedHeight),
        radius = scaledRadialRadius
    )

    val bitmap = ImageBitmap(
        width = bakedWidthInt,
        height = bakedHeightInt,
        config = ImageBitmapConfig.Argb8888
    )
    val canvas = Canvas(bitmap)
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = layoutDirection,
        canvas = canvas,
        size = Size(bakedWidth, bakedHeight)
    ) {
        drawRect(brush = horizontalBrush)
        drawRect(brush = verticalBrush)
        drawRect(brush = radialBrush)
    }

    cachedOverlayWidthPx = targetWidthPx
    cachedOverlayHeightPx = targetHeightPx
    cachedOverlayBitmap = bitmap
    return bitmap
}

/**
 * Optimized cinematic gradients for Netflix TV 2024 style.
 * Pre-bakes the 3-layer vignette once into a cached low-resolution ARGB_8888 ImageBitmap
 * and draws it with bilinear hardware filtering to eliminate 3x 1080p shader overdraw on TV GPUs.
 */
@Composable
fun HomeGradientsOverlay(
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val dstWidth = size.width.roundToInt()
                val dstHeight = size.height.roundToInt()
                if (dstWidth <= 0 || dstHeight <= 0) {
                    onDrawBehind { }
                } else {
                    val bakedBitmap = obtainBakedGradientsBitmap(
                        targetWidthPx = dstWidth,
                        targetHeightPx = dstHeight,
                        density = this,
                        layoutDirection = layoutDirection
                    )
                    val dstSize = IntSize(dstWidth, dstHeight)
                    onDrawBehind {
                        drawImage(
                            image = bakedBitmap,
                            dstSize = dstSize,
                            filterQuality = FilterQuality.Low
                        )
                    }
                }
            }
    )
}
