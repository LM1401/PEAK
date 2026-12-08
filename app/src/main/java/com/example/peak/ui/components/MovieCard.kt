package com.example.peak.ui.components

import android.os.Build
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.drawscope.inset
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.Movie
import com.example.peak.ui.components.sidebar.BookmarkIcon
import com.example.peak.ui.image.PeakImageLoader
import kotlinx.coroutines.launch

private val CARD_SHAPE = RoundedCornerShape(12.dp)
private val DETAIL_CARD_SHAPE = RoundedCornerShape(8.dp)
private val CARD_CONTAINER_COLOR = Color(0xFF1A1A1A)
private val FOCUSED_BORDER_COLOR = Color.White.copy(alpha = 0.8f)
private val FOCUSED_BORDER_STROKE = BorderStroke(2.dp, FOCUSED_BORDER_COLOR)
private val FOCUSED_GLOW_COLOR = Color.Black.copy(alpha = 0.5f)
private val SELECT_KEY_CODES = intArrayOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
)

/**
 * Large, cinematic Movie Card for the Home Screen.
 * Optimized for performance: asynchronous loading with stable placeholders and robust fallbacks.
 */
@Composable
fun MovieCard(
    movie: Movie,
    onFocus: (Movie?) -> Unit,
    onClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    progress: Float? = null
) {
    val context = LocalContext.current
    val imageLoader = remember { PeakImageLoader.getInstance(context) }

    // LOCAL INTERACTION STATE: Zero-latency focus tracking via InteractionSource
    val interactionSource = remember { MutableInteractionSource() }
    val isLocalFocused by interactionSource.collectIsFocusedAsState()

    // GPU-ACCELERATED SCALE: Subtle pop-out effect (read in graphicsLayer draw phase)
    val scaleState = animateFloatAsState(
        targetValue = if (isLocalFocused) 1.02f else 1f,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "movie_card_scale"
    )

    PeakFocusCard(
        onClick = { onClick(movie) },
        shape = CARD_SHAPE,
        containerColor = CARD_CONTAINER_COLOR,
        focusedBorderStroke = FOCUSED_BORDER_STROKE,
        focusedGlowColor = FOCUSED_GLOW_COLOR,
        focusedGlowElevation = 20.dp,
        interactionSource = interactionSource,
        modifier = modifier
            .onFocusChanged { state ->
                if (state.isFocused) {
                    onFocus(movie)
                }
            }
            .graphicsLayer {
                val scale = scaleState.value
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin.Center
                clip = false
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val posterKey = remember(movie.movieId, movie.mediaType) { "${movie.mediaType.name}_${movie.movieId}" }
            val cardBackdropKey = remember(posterKey) { "${posterKey}_card_backdrop" }
            var isImageError by remember(movie.movieId, movie.mediaType, movie.imageUrl) { mutableStateOf(false) }
            var isPosterLoaded by remember(movie.movieId, movie.mediaType, movie.imageUrl) { mutableStateOf(false) }

            if (movie.imageUrl.isBlank() || isImageError) {
                // Visual fallback for missing, invalid or failed image requests
                CardFallbackContent(movie = movie)
            } else {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1A1A1A))) {
                    if (!isPosterLoaded) {
                        ShimmerBox()
                    }
                }

                val posterRequest = remember<ImageRequest>(
                    movie.movieId,
                    movie.mediaType,
                    movie.imageUrl
                ) {
                    ImageRequest.Builder(context)
                        .data(movie.imageUrl)
                        .memoryCacheKey(posterKey)
                        .diskCacheKey(posterKey)
                        .size(290, 400)
                        .crossfade(false)
                        .allowHardware(true)
                        .build()
                }

                // Base Layer: Poster
                AsyncImage(
                    model = posterRequest,
                    imageLoader = imageLoader,
                    contentDescription = movie.name,
                    contentScale = ContentScale.Crop,
                    onSuccess = { isPosterLoaded = true },
                    onError = { isImageError = true },
                    modifier = Modifier.fillMaxSize()
                )

                val cardBackdropRequest = remember<ImageRequest?>(
                    movie.movieId,
                    movie.mediaType,
                    movie.backdropUrl
                ) {
                    if (movie.backdropUrl.isBlank()) {
                        null
                    } else {
                        ImageRequest.Builder(context)
                            .data(movie.backdropUrl)
                            .memoryCacheKey(cardBackdropKey)
                            .diskCacheKey(cardBackdropKey)
                            .size(640, 400)
                            .crossfade(false)
                            .allowHardware(true)
                            .build()
                    }
                }

                // Top Layer: Backdrop (only when focused)
                val showCardBackdrop = isLocalFocused && cardBackdropRequest != null

                androidx.compose.animation.AnimatedVisibility(
                    visible = showCardBackdrop,
                    enter = androidx.compose.animation.fadeIn(animationSpec = tween(120, easing = FastOutSlowInEasing)),
                    exit = androidx.compose.animation.fadeOut(animationSpec = tween(80, easing = FastOutSlowInEasing)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    AsyncImage(
                        model = cardBackdropRequest,
                        imageLoader = imageLoader,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // 3. PROGRESS BAR OVERLAY (At the very bottom)
            if (progress != null && progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Gray.copy(alpha = 0.5f))
                        .align(Alignment.BottomStart)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Color.Red)
                    )
                }
            }
        }
    }
}

/**
 * Compact, stable Movie Card for the Detail Screen.
 */
@Composable
fun DetailMovieCard(
    movie: Movie, 
    onMovieFocused: (Movie?) -> Unit,
    onMovieClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    focusedBorderColor: Color = Color.White
) {
    val context = LocalContext.current
    var isImageError by remember(movie.movieId, movie.mediaType, movie.imageUrl) { mutableStateOf(false) }
    var isPosterLoaded by remember(movie.movieId, movie.mediaType, movie.imageUrl) { mutableStateOf(false) }

    val interactionSource = remember { MutableInteractionSource() }
    val isLocalFocused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isLocalFocused) 1.04f else 1f,
        label = "detail_card_scale"
    )
    val focusedBorderStroke = remember(focusedBorderColor) {
        BorderStroke(2.dp, focusedBorderColor)
    }

    val imageRequest = remember(movie.movieId, movie.mediaType, movie.imageUrl) {
        val cacheKey = "${movie.mediaType.name}_${movie.movieId}"
        ImageRequest.Builder(context)
            .data(movie.imageUrl)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }

    PeakFocusCard(
        onClick = { onMovieClick(movie) },
        shape = DETAIL_CARD_SHAPE,
        containerColor = CARD_CONTAINER_COLOR,
        focusedBorderStroke = focusedBorderStroke,
        focusedGlowColor = focusedBorderColor.copy(alpha = 0.3f),
        focusedGlowElevation = 8.dp,
        interactionSource = interactionSource,
        modifier = modifier
            .width(120.dp)
            .height(168.dp)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    onMovieFocused(movie)
                }
            }
            .graphicsLayer {
                val scale = scaleState.value
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin.Center
                clip = false
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (movie.imageUrl.isBlank() || isImageError) {
                CardFallbackContent(movie = movie)
            } else {
                Box(modifier = Modifier.fillMaxSize().background(CARD_CONTAINER_COLOR)) {
                    if (!isPosterLoaded) {
                        ShimmerBox()
                    }
                }

                AsyncImage(
                    model = imageRequest,
                    imageLoader = PeakImageLoader.getInstance(context),
                    contentDescription = movie.name,
                    contentScale = ContentScale.Crop,
                    onSuccess = { isPosterLoaded = true },
                    onError = { isImageError = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/**
 * Clean PEAK visual fallback for cards missing poster artwork.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CardFallbackContent(movie: Movie) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF1E293B), Color(0xFF0F172A))
                )
            )
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = BookmarkIcon,
                contentDescription = null,
                tint = Color(0xFF00D2FF).copy(alpha = 0.8f),
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = movie.name,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (movie.year.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = movie.year,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}

/**
 * Skeleton placeholder for the Home Screen Movie Rows.
 * Normalised to 220dp to match the StableMovieCardWrapper footprint.
 */
@Composable
fun SkeletonMovieCard(
    shimmerOffsetState: State<Float>? = null
) {
    Surface(
        onClick = { /* Do nothing while loading */ },
        modifier = Modifier
            .width(145.dp)
            .height(220.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF2A2A2A),
            focusedContainerColor = Color(0xFF3A3A3A)
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
    ) {
        ShimmerBox(shimmerOffsetState = shimmerOffsetState)
    }
}

/**
 * PEAK-scoped focusable card container replacing tv-material3 Card.
 * Defers z-index animation reads to layout placement and draws glow/border via DrawModifierNodes
 * with cached outlines, avoiding per-frame z-index recompositions on focus changes.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PeakFocusCard(
    onClick: () -> Unit,
    shape: Shape,
    containerColor: Color,
    focusedBorderStroke: BorderStroke,
    focusedGlowColor: Color,
    focusedGlowElevation: Dp,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit
) {
    val focused by interactionSource.collectIsFocusedAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val zIndexState = animateFloatAsState(
        targetValue = if (focused) 0.5f else 0f,
        label = "peak_card_z_index"
    )
    val glowBlurRadiusPx = with(LocalDensity.current) { focusedGlowElevation.toPx() }
    val showBorder = focused || pressed
    val showGlow = focused && !pressed && glowBlurRadiusPx > 0f
    val coroutineScope = rememberCoroutineScope()
    val pressInteraction = remember { PressInteraction.Press(Offset.Zero) }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            modifier = modifier
                .onFocusChanged {
                    if (!it.isFocused && pressed) {
                        coroutineScope.launch {
                            interactionSource.emit(PressInteraction.Release(pressInteraction))
                        }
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
                            onClick()
                        }
                    }
                    true
                }
                .focusable(interactionSource = interactionSource)
                .semantics(mergeDescendants = true) {
                    onClick {
                        onClick()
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
                .then(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        CardGlowElement(shape, glowBlurRadiusPx, focusedGlowColor, showGlow)
                    } else {
                        Modifier
                    }
                )
                .then(CardBorderElement(shape, focusedBorderStroke, showBorder))
                .background(containerColor, shape)
                .graphicsLayer {
                    this.shape = shape
                    clip = true
                },
            propagateMinConstraints = true
        ) {
            Box(
                modifier = Modifier.graphicsLayer { alpha = 1f },
                propagateMinConstraints = true,
                content = content
            )
        }
    }
}

private class OutlineCache {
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

private data class CardGlowElement(
    val shape: Shape,
    val glowBlurRadiusPx: Float,
    val color: Color,
    val enabled: Boolean
) : ModifierNodeElement<CardGlowNode>() {
    override fun create() = CardGlowNode(shape, glowBlurRadiusPx, color, enabled)

    override fun update(node: CardGlowNode) {
        node.update(shape, glowBlurRadiusPx, color, enabled)
    }
}

private class CardGlowNode(
    private var shape: Shape,
    private var glowBlurRadiusPx: Float,
    private var color: Color,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val paint = Paint()
    private val outlineCache = OutlineCache()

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

private data class CardBorderElement(
    val shape: Shape,
    val borderStroke: BorderStroke,
    val enabled: Boolean
) : ModifierNodeElement<CardBorderNode>() {
    override fun create() = CardBorderNode(shape, borderStroke, enabled)

    override fun update(node: CardBorderNode) {
        node.update(shape, borderStroke, enabled)
    }
}

private class CardBorderNode(
    private var shape: Shape,
    private var borderStroke: BorderStroke,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val outlineCache = OutlineCache()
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
