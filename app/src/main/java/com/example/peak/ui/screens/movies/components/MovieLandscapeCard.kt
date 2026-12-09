package com.example.peak.ui.screens.movies.components

import android.os.Build
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.Movie
import com.example.peak.ui.image.AutoTrimTransparentBordersTransformation
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val LANDSCAPE_CARD_SHAPE = RoundedCornerShape(MoviesConstants.LANDSCAPE_CARD_CORNER_RADIUS)
private val LANDSCAPE_CARD_BG = Color(0xFF141E30)
private val LANDSCAPE_FOCUSED_BORDER_COLOR = Color(0xFF00D2FF)
private val LANDSCAPE_FOCUSED_GLOW_COLOR = LANDSCAPE_FOCUSED_BORDER_COLOR.copy(alpha = 0.45f)
private val LANDSCAPE_FOCUSED_BORDER = BorderStroke(2.dp, LANDSCAPE_FOCUSED_BORDER_COLOR)
private val LANDSCAPE_UNFOCUSED_BORDER = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
private val LANDSCAPE_LOGO_TRANSFORMATION = AutoTrimTransparentBordersTransformation()
private val LANDSCAPE_VIGNETTE_BRUSH = Brush.verticalGradient(
    colors = listOf(
        Color.Transparent,
        Color.Black.copy(alpha = 0.3f),
        Color.Black.copy(alpha = 0.85f)
    ),
    startY = 40f
)
private val SELECT_KEY_CODES = intArrayOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
)

/**
 * Compact 16:9 Landscape Movie Card for Movies Screen (Phase 4 Target Design).
 * Uses deferred graphicsLayer scale, placement-phase z-index, DrawModifierNode focus border/glow,
 * cached shapes/brushes, and sized non-crossfaded single-artwork Coil loading.
 */
@Composable
fun MovieLandscapeCard(
    movie: Movie,
    onFocus: (Movie) -> Unit,
    onClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val context = LocalContext.current
    val imageLoader = remember { PeakImageLoader.getInstance(context) }
    val currentMovie by rememberUpdatedState(movie)
    val currentOnFocus by rememberUpdatedState(onFocus)
    val currentOnClick by rememberUpdatedState(onClick)

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val coroutineScope = rememberCoroutineScope()
    val pressInteraction = remember { PressInteraction.Press(Offset.Zero) }

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "MovieLandscapeCardScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "MovieLandscapeCardZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val cardWidthPx = remember(density) { with(density) { MoviesConstants.LANDSCAPE_CARD_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val cardHeightPx = remember(density) { with(density) { MoviesConstants.LANDSCAPE_CARD_HEIGHT.roundToPx() }.coerceAtLeast(1) }
    val logoWidthPx = remember(density) { with(density) { 160.dp.roundToPx() }.coerceAtLeast(1) }
    val logoHeightPx = remember(density) { with(density) { 28.dp.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) LANDSCAPE_FOCUSED_BORDER else LANDSCAPE_UNFOCUSED_BORDER

    val posterKey = remember(movie.movieId, movie.mediaType) {
        "${movie.mediaType.name}_${movie.movieId}"
    }
    val artworkUrl = movie.backdropUrl.ifBlank { movie.imageUrl }
    val artworkCacheKey = if (movie.backdropUrl.isNotBlank()) "${posterKey}_backdrop" else posterKey
    val artworkRequest = remember(movie.movieId, movie.mediaType, artworkUrl, cardWidthPx, cardHeightPx) {
        ImageRequest.Builder(context)
            .data(artworkUrl)
            .memoryCacheKey("${artworkCacheKey}_${cardWidthPx}x${cardHeightPx}")
            .diskCacheKey(artworkCacheKey)
            .size(cardWidthPx, cardHeightPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }
    val logoRequest = remember(movie.movieId, movie.mediaType, movie.titleLogoUrl, logoWidthPx, logoHeightPx) {
        val logoUrl = movie.titleLogoUrl
        if (logoUrl.isNullOrBlank()) {
            null
        } else {
            val baseKey = PeakImageLoader.getLogoMemoryCacheKey(logoUrl, LANDSCAPE_LOGO_TRANSFORMATION.cacheKey)
            ImageRequest.Builder(context)
                .data(logoUrl)
                .memoryCacheKey("${baseKey}_${logoWidthPx}x${logoHeightPx}")
                .diskCacheKey(logoUrl)
                .size(logoWidthPx, logoHeightPx)
                .transformations(LANDSCAPE_LOGO_TRANSFORMATION)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .width(MoviesConstants.LANDSCAPE_CARD_WIDTH)
            .height(MoviesConstants.LANDSCAPE_CARD_HEIGHT)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (!state.isFocused && isPressed) {
                    coroutineScope.launch {
                        interactionSource.emit(PressInteraction.Release(pressInteraction))
                    }
                }
                if (state.isFocused) {
                    currentOnFocus(currentMovie)
                }
            }
            .onKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.keyCode !in SELECT_KEY_CODES) return@onKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> if (native.repeatCount == 0) {
                        coroutineScope.launch { interactionSource.emit(pressInteraction) }
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        coroutineScope.launch {
                            interactionSource.emit(PressInteraction.Release(pressInteraction))
                        }
                        currentOnClick(currentMovie)
                    }
                }
                true
            }
            .focusable(interactionSource = interactionSource)
            .semantics(mergeDescendants = true) {
                onClick {
                    currentOnClick(currentMovie)
                    true
                }
                onLongClick { false }
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.place(0, 0, zIndex = zIndexState.value)
                }
            }
            .graphicsLayer {
                val scale = scaleState.value
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin.Center
                clip = false
            }
            .then(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    LandscapeCardGlowElement(
                        shape = LANDSCAPE_CARD_SHAPE,
                        glowBlurRadiusPx = glowBlurRadiusPx,
                        color = LANDSCAPE_FOCUSED_GLOW_COLOR,
                        enabled = showGlow
                    )
                } else {
                    Modifier
                }
            )
            .then(
                LandscapeCardBorderElement(
                    shape = LANDSCAPE_CARD_SHAPE,
                    borderStroke = borderStroke,
                    enabled = true
                )
            )
            .background(LANDSCAPE_CARD_BG, LANDSCAPE_CARD_SHAPE)
            .graphicsLayer {
                shape = LANDSCAPE_CARD_SHAPE
                clip = true
            }
    ) {
        // 1. SINGLE LANDSCAPE ARTWORK (backdropUrl preferred, imageUrl fallback)
        AsyncImage(
            model = artworkRequest,
            imageLoader = imageLoader,
            contentDescription = movie.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // 2. CACHED BOTTOM GRADIENT OVERLAY
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LANDSCAPE_VIGNETTE_BRUSH)
        )

        // 3. TITLE / TITLE LOGO OVERLAY
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.BottomStart
        ) {
            var isLogoError by remember(logoRequest) { mutableStateOf(false) }

            if (logoRequest != null && !isLogoError) {
                AsyncImage(
                    model = logoRequest,
                    imageLoader = imageLoader,
                    contentDescription = movie.name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    onError = { isLogoError = true },
                    modifier = Modifier
                        .height(28.dp)
                        .fillMaxWidth(0.85f)
                )
            } else {
                Text(
                    text = movie.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 12.sp
                )
            }
        }
    }
}

private class LandscapeOutlineCache {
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

private data class LandscapeCardGlowElement(
    val shape: Shape,
    val glowBlurRadiusPx: Float,
    val color: Color,
    val enabled: Boolean
) : ModifierNodeElement<LandscapeCardGlowNode>() {
    override fun create() = LandscapeCardGlowNode(shape, glowBlurRadiusPx, color, enabled)

    override fun update(node: LandscapeCardGlowNode) {
        node.update(shape, glowBlurRadiusPx, color, enabled)
    }
}

private class LandscapeCardGlowNode(
    private var shape: Shape,
    private var glowBlurRadiusPx: Float,
    private var color: Color,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val paint = Paint()
    private val outlineCache = LandscapeOutlineCache()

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

private data class LandscapeCardBorderElement(
    val shape: Shape,
    val borderStroke: BorderStroke,
    val enabled: Boolean
) : ModifierNodeElement<LandscapeCardBorderNode>() {
    override fun create() = LandscapeCardBorderNode(shape, borderStroke, enabled)

    override fun update(node: LandscapeCardBorderNode) {
        node.update(shape, borderStroke, enabled)
    }
}

private class LandscapeCardBorderNode(
    private var shape: Shape,
    private var borderStroke: BorderStroke,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val outlineCache = LandscapeOutlineCache()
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
