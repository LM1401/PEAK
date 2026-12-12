package com.example.peak.ui.screens.movies.components

import android.os.Build
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.peak.ui.screens.home.HomeConstants
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal val MOVIES_FOCUSED_CYAN = Color(0xFF00D2FF)
internal val MOVIES_FOCUSED_GLOW = MOVIES_FOCUSED_CYAN.copy(alpha = 0.45f)
internal val MOVIES_FOCUSED_BORDER = BorderStroke(2.dp, MOVIES_FOCUSED_CYAN)
internal val MOVIES_UNFOCUSED_BORDER = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
internal val MOVIES_SELECT_KEY_CODES = intArrayOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberMoviesRowBringIntoViewSpec(startPadding: Dp): BringIntoViewSpec {
    val density = LocalDensity.current
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(density, defaultBringIntoViewSpec, isRtl, startPadding) {
        val startPx = with(density) { startPadding.roundToPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> =
                defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val childSize = kotlin.math.abs(size)
                return if (isRtl) {
                    val childSmallerThanParent = childSize <= containerSize
                    val initialTarget = containerSize - startPx.toFloat()
                    val targetForTrailingEdge =
                        if (childSmallerThanParent && initialTarget < childSize) childSize else initialTarget
                    (offset + size) - targetForTrailingEdge
                } else {
                    val target = startPx.toFloat()
                    val space = containerSize - target
                    val leading = if (childSize <= containerSize && space < childSize) containerSize - childSize else target
                    offset - leading
                }
            }
        }
    }
}

@Composable
internal fun rememberMoviesRowEndPadding(cardWidth: Dp, startPadding: Dp): Dp {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    return remember(screenWidthDp, cardWidth, startPadding) {
        (screenWidthDp - HomeConstants.HOME_SIDEBAR_WIDTH - cardWidth - startPadding)
            .coerceAtLeast(MoviesConstants.CONTENT_END_PADDING)
    }
}

internal fun Modifier.dpadRightWrapAround(
    isLastItem: Boolean,
    listState: LazyListState,
    firstItemFocusRequester: FocusRequester,
    coroutineScope: CoroutineScope
): Modifier {
    if (!isLastItem) return this
    return this.onKeyEvent { keyEvent ->
        if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionRight) {
            coroutineScope.launch {
                listState.scrollToItem(0)
                withFrameNanos { }
                withFrameNanos { }
                runCatching { firstItemFocusRequester.requestFocus() }
            }
            true
        } else {
            false
        }
    }
}

internal fun Modifier.moviesCardFocusChrome(
    shape: Shape,
    glowBlurRadiusPx: Float,
    showGlow: Boolean,
    borderStroke: BorderStroke
): Modifier = this
    .then(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            MoviesCardGlowElement(
                shape = shape,
                glowBlurRadiusPx = glowBlurRadiusPx,
                color = MOVIES_FOCUSED_GLOW,
                enabled = showGlow
            )
        } else {
            Modifier
        }
    )
    .then(
        MoviesCardBorderElement(
            shape = shape,
            borderStroke = borderStroke,
            enabled = true
        )
    )

private class MoviesOutlineCache {
    private var outline: Outline? = null
    private var shape: Shape? = null
    private var size = Size.Unspecified
    private var layoutDirection: LayoutDirection? = null
    private var density: Density? = null

    fun get(shape: Shape, size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cached = outline
        if (cached != null && shape == this.shape && size == this.size &&
            layoutDirection == this.layoutDirection && density == this.density
        ) {
            return cached
        }
        this.shape = shape
        this.size = size
        this.layoutDirection = layoutDirection
        this.density = density
        return shape.createOutline(size, layoutDirection, density).also { outline = it }
    }
}

private data class MoviesCardGlowElement(
    val shape: Shape,
    val glowBlurRadiusPx: Float,
    val color: Color,
    val enabled: Boolean
) : ModifierNodeElement<MoviesCardGlowNode>() {
    override fun create() = MoviesCardGlowNode(shape, glowBlurRadiusPx, color, enabled)

    override fun update(node: MoviesCardGlowNode) {
        node.update(shape, glowBlurRadiusPx, color, enabled)
    }
}

private class MoviesCardGlowNode(
    private var shape: Shape,
    private var glowBlurRadiusPx: Float,
    private var color: Color,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val paint = Paint()
    private val outlineCache = MoviesOutlineCache()

    init {
        applyShadowLayer()
    }

    fun update(shape: Shape, glowBlurRadiusPx: Float, color: Color, enabled: Boolean) {
        val changed = this.shape != shape ||
            this.glowBlurRadiusPx != glowBlurRadiusPx ||
            this.color != color ||
            this.enabled != enabled
        this.shape = shape
        this.glowBlurRadiusPx = glowBlurRadiusPx
        this.color = color
        this.enabled = enabled
        if (changed) {
            applyShadowLayer()
            invalidateDraw()
        }
    }

    private fun applyShadowLayer() {
        val frameworkPaint = paint.asFrameworkPaint()
        if (enabled && glowBlurRadiusPx > 0f) {
            frameworkPaint.color = color.copy(alpha = 0f).toArgb()
            frameworkPaint.setShadowLayer(glowBlurRadiusPx, 0f, 0f, color.toArgb())
        } else {
            frameworkPaint.clearShadowLayer()
        }
    }

    override fun ContentDrawScope.draw() {
        if (enabled && glowBlurRadiusPx > 0f) {
            drawIntoCanvas { canvas ->
                when (val outline = outlineCache.get(shape, size, layoutDirection, this)) {
                    is Outline.Rectangle -> canvas.drawRect(outline.rect, paint)
                    is Outline.Rounded -> canvas.drawRoundRect(
                        left = 0f,
                        top = 0f,
                        right = size.width,
                        bottom = size.height,
                        radiusX = outline.roundRect.topLeftCornerRadius.x,
                        radiusY = outline.roundRect.topLeftCornerRadius.y,
                        paint = paint
                    )
                    is Outline.Generic -> canvas.drawPath(outline.path, paint)
                }
            }
        }
        drawContent()
    }
}

private data class MoviesCardBorderElement(
    val shape: Shape,
    val borderStroke: BorderStroke,
    val enabled: Boolean
) : ModifierNodeElement<MoviesCardBorderNode>() {
    override fun create() = MoviesCardBorderNode(shape, borderStroke, enabled)

    override fun update(node: MoviesCardBorderNode) {
        node.update(shape, borderStroke, enabled)
    }
}

private class MoviesCardBorderNode(
    private var shape: Shape,
    private var borderStroke: BorderStroke,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val outlineCache = MoviesOutlineCache()
    private var stroke: Stroke? = null

    fun update(shape: Shape, borderStroke: BorderStroke, enabled: Boolean) {
        val changed = this.shape != shape ||
            this.borderStroke != borderStroke ||
            this.enabled != enabled
        this.shape = shape
        this.borderStroke = borderStroke
        this.enabled = enabled
        if (changed) {
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (!enabled) return
        val strokeWidthPx = borderStroke.width.toPx()
        val outlineStroke = stroke?.takeIf { it.width == strokeWidthPx }
            ?: Stroke(width = strokeWidthPx, cap = StrokeCap.Round).also { stroke = it }
        drawOutline(
            outline = outlineCache.get(shape, size, layoutDirection, this),
            brush = borderStroke.brush,
            alpha = 1f,
            style = outlineStroke
        )
    }
}
