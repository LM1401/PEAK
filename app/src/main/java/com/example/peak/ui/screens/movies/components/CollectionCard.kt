package com.example.peak.ui.screens.movies.components

import android.os.Build
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.CollectionItem
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val COLLECTION_CARD_SHAPE = RoundedCornerShape(12.dp)
private val COLLECTION_FOCUSED_BORDER_COLOR = Color(0xFF00D2FF)
private val COLLECTION_FOCUSED_GLOW_COLOR = COLLECTION_FOCUSED_BORDER_COLOR.copy(alpha = 0.45f)
private val COLLECTION_FOCUSED_BORDER = BorderStroke(2.dp, COLLECTION_FOCUSED_BORDER_COLOR)
private val COLLECTION_UNFOCUSED_BORDER = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
private val COLLECTION_OVERLAY_COLOR = Color.Black.copy(alpha = 0.35f)
private val SELECT_KEY_CODES = intArrayOf(
    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
    AndroidKeyEvent.KEYCODE_ENTER,
    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
)

/**
 * Cinematic Brand Collection Discovery Tile (Phase 3 Target Design).
 * Uses deferred graphicsLayer scale, placement-phase z-index, DrawModifierNode focus border/glow,
 * cached shapes/brushes, and sized non-crossfaded Coil loading.
 */
@Composable
fun CollectionCard(
    item: CollectionItem,
    onClick: (CollectionItem) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onFocus: ((CollectionItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val imageLoader = remember { PeakImageLoader.getInstance(context) }
    val currentItem by rememberUpdatedState(item)
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnFocus by rememberUpdatedState(onFocus)

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val coroutineScope = rememberCoroutineScope()
    val pressInteraction = remember { PressInteraction.Press(Offset.Zero) }

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1.0f,
        label = "CollectionCardScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "CollectionCardZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val cardWidthPx = remember(density) { with(density) { MoviesConstants.COLLECTION_CARD_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val cardHeightPx = remember(density) { with(density) { MoviesConstants.COLLECTION_CARD_HEIGHT.roundToPx() }.coerceAtLeast(1) }
    val logoWidthPx = remember(density) { with(density) { 180.dp.roundToPx() }.coerceAtLeast(1) }
    val logoHeightPx = remember(density) { with(density) { 78.dp.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) COLLECTION_FOCUSED_BORDER else COLLECTION_UNFOCUSED_BORDER

    val backgroundBrush = remember(item.id, item.brandKey) {
        getBrandGradient(item.id, item.brandKey)
    }
    val backdropRequest = remember(item.id, item.backdropUrl, cardWidthPx, cardHeightPx) {
        item.backdropUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("collection_bg_${item.id}_${cardWidthPx}x${cardHeightPx}")
                .diskCacheKey(url)
                .size(cardWidthPx, cardHeightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }
    val logoRequest = remember(item.id, item.logoUrl, logoWidthPx, logoHeightPx) {
        item.logoUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("collection_logo_${item.id}_${logoWidthPx}x${logoHeightPx}")
                .diskCacheKey(url)
                .size(logoWidthPx, logoHeightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .width(MoviesConstants.COLLECTION_CARD_WIDTH)
            .height(MoviesConstants.COLLECTION_CARD_HEIGHT)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (!state.isFocused && isPressed) {
                    coroutineScope.launch {
                        interactionSource.emit(PressInteraction.Release(pressInteraction))
                    }
                }
                if (state.isFocused) {
                    currentOnFocus?.invoke(currentItem)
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
                        currentOnClick(currentItem)
                    }
                }
                true
            }
            .focusable(interactionSource = interactionSource)
            .semantics(mergeDescendants = true) {
                onClick {
                    currentOnClick(currentItem)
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
                    CollectionCardGlowElement(
                        shape = COLLECTION_CARD_SHAPE,
                        glowBlurRadiusPx = glowBlurRadiusPx,
                        color = COLLECTION_FOCUSED_GLOW_COLOR,
                        enabled = showGlow
                    )
                } else {
                    Modifier
                }
            )
            .then(
                CollectionCardBorderElement(
                    shape = COLLECTION_CARD_SHAPE,
                    borderStroke = borderStroke,
                    enabled = true
                )
            )
            .background(backgroundBrush, COLLECTION_CARD_SHAPE)
            .graphicsLayer {
                shape = COLLECTION_CARD_SHAPE
                clip = true
            },
        contentAlignment = Alignment.Center
    ) {
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(COLLECTION_OVERLAY_COLOR)
            )
        }

        if (logoRequest != null) {
            AsyncImage(
                model = logoRequest,
                imageLoader = imageLoader,
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .fillMaxSize()
            )
        } else {
            BrandLogoPresentation(item = item)
        }
    }
}

private class CollectionOutlineCache {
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

private data class CollectionCardGlowElement(
    val shape: Shape,
    val glowBlurRadiusPx: Float,
    val color: Color,
    val enabled: Boolean
) : ModifierNodeElement<CollectionCardGlowNode>() {
    override fun create() = CollectionCardGlowNode(shape, glowBlurRadiusPx, color, enabled)

    override fun update(node: CollectionCardGlowNode) {
        node.update(shape, glowBlurRadiusPx, color, enabled)
    }
}

private class CollectionCardGlowNode(
    private var shape: Shape,
    private var glowBlurRadiusPx: Float,
    private var color: Color,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val paint = Paint()
    private val outlineCache = CollectionOutlineCache()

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

private data class CollectionCardBorderElement(
    val shape: Shape,
    val borderStroke: BorderStroke,
    val enabled: Boolean
) : ModifierNodeElement<CollectionCardBorderNode>() {
    override fun create() = CollectionCardBorderNode(shape, borderStroke, enabled)

    override fun update(node: CollectionCardBorderNode) {
        node.update(shape, borderStroke, enabled)
    }
}

private class CollectionCardBorderNode(
    private var shape: Shape,
    private var borderStroke: BorderStroke,
    private var enabled: Boolean
) : DrawModifierNode, Modifier.Node() {
    private val outlineCache = CollectionOutlineCache()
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

/**
 * Brand-specific custom gradient backgrounds matching the target reference artwork.
 */
private fun getBrandGradient(id: String, brandKey: String): Brush {
    val normalized = (id + "_" + brandKey).lowercase()
    return when {
        normalized.contains("disney") -> Brush.linearGradient(
            colors = listOf(Color(0xFF0A235C), Color(0xFF1B4E9B), Color(0xFF09193D))
        )
        normalized.contains("pixar") -> Brush.linearGradient(
            colors = listOf(Color(0xFF08182B), Color(0xFF0F3A66), Color(0xFF040E1B))
        )
        normalized.contains("marvel") -> Brush.linearGradient(
            colors = listOf(Color(0xFF70080E), Color(0xFFAC181E), Color(0xFF330004))
        )
        normalized.contains("star_wars") || normalized.contains("lucasfilm") -> Brush.linearGradient(
            colors = listOf(Color(0xFF040810), Color(0xFF0E1E30), Color(0xFF020408))
        )
        normalized.contains("nat_geo") || normalized.contains("national") -> Brush.linearGradient(
            colors = listOf(Color(0xFF1C1A14), Color(0xFF332D08), Color(0xFF0F0E0B))
        )
        normalized.contains("universal") -> Brush.linearGradient(
            colors = listOf(Color(0xFF081830), Color(0xFF113259), Color(0xFF030C1A))
        )
        else -> Brush.linearGradient(
            colors = listOf(Color(0xFF0E1C30), Color(0xFF081220))
        )
    }
}

/**
 * High-fidelity brand logo typography presentation matching the target reference.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BrandLogoPresentation(item: CollectionItem) {
    val key = (item.id + "_" + item.brandKey).lowercase()
    when {
        key.contains("disney") -> {
            Text(
                text = "Disney",
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif,
                letterSpacing = 1.sp
            )
        }
        key.contains("pixar") -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "P I X A R",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
            }
        }
        key.contains("marvel") -> {
            Box(
                modifier = Modifier
                    .background(Color(0xFFE50914), RoundedCornerShape(2.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "MARVEL",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp
                )
            }
        }
        key.contains("star_wars") || key.contains("lucasfilm") -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(1.5.dp)
                        .background(Color.White)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "STAR WARS",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width(100.dp)
                        .height(1.5.dp)
                        .background(Color.White)
                )
            }
        }
        key.contains("nat_geo") || key.contains("national") -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(26.dp)
                        .border(3.dp, Color(0xFFFFCC00), RoundedCornerShape(1.dp))
                )
                Column {
                    Text(
                        text = "NATIONAL",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "GEOGRAPHIC",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
        key.contains("universal") -> {
            Text(
                text = "UNIVERSAL",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.Serif,
                letterSpacing = 3.sp
            )
        }
        else -> {
            Text(
                text = item.name.uppercase(),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
        }
    }
}
