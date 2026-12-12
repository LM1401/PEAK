package com.example.peak.ui.screens.movies.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.FranchiseCollectionItem
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val FRANCHISE_CARD_SHAPE = RoundedCornerShape(MoviesConstants.FRANCHISE_CARD_CORNER_RADIUS)
private val FRANCHISE_PILL_SHAPE = RoundedCornerShape(6.dp)
private val FRANCHISE_CARD_BG = Color(0xFF0A1424)
private val FRANCHISE_FRONT_WIDTH = 148.dp
private val FRANCHISE_FRONT_HEIGHT = 216.dp
private val FRANCHISE_LAYER_WIDTH = 140.dp
private val FRANCHISE_LAYER_HEIGHT = 204.dp

/**
 * Collections & Franchises Carousel featuring layered 2:3 box-set cards.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun FranchiseCollectionRow(
    collections: List<FranchiseCollectionItem>,
    onCollectionClick: (FranchiseCollectionItem) -> Unit,
    modifier: Modifier = Modifier,
    rowId: String = "movies_franchises",
    onCollectionFocused: ((String, FranchiseCollectionItem) -> Unit)? = null,
    navFocusRequester: FocusRequester? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    if (collections.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId) {
        FocusRequester().also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnCollectionClick by rememberUpdatedState(onCollectionClick)
    val currentOnCollectionFocused by rememberUpdatedState(onCollectionFocused)

    val horizontalBringIntoViewSpec = rememberMoviesRowBringIntoViewSpec(startPadding)
    val resolvedEndPadding = endPadding ?: rememberMoviesRowEndPadding(
        cardWidth = MoviesConstants.FRANCHISE_CARD_WIDTH,
        startPadding = startPadding
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(
                start = startPadding,
                bottom = 12.dp
            )
        ) {
            Text(
                text = "Collections & Franchises",
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(24.dp)
            )
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusGroup()
                    .let { baseModifier ->
                        @Suppress("DEPRECATION")
                        baseModifier.focusRestorer {
                            val visibleIndices = listState.layoutInfo.visibleItemsInfo
                                .map { it.index }
                                .filter { it in collections.indices }
                            val preferredIndex = lastFocusedIndex.intValue
                            val targetIndex = when {
                                preferredIndex in visibleIndices -> preferredIndex
                                visibleIndices.isNotEmpty() -> visibleIndices.first()
                                else -> null
                            }
                            if (targetIndex != null) {
                                itemRequesters[targetIndex] ?: FocusRequester.Default
                            } else {
                                FocusRequester.Default
                            }
                        }
                    },
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = resolvedEndPadding,
                    top = 6.dp,
                    bottom = 6.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(MoviesConstants.PHASE2_CARD_SPACING)
            ) {
                itemsIndexed(
                    items = collections,
                    key = { _, item -> item.collectionId },
                    contentType = { _, _ -> "franchise_card" }
                ) { index, collectionItem ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }
                    }

                    FranchiseCollectionCard(
                        item = collectionItem,
                        focusRequester = cardRequester,
                        modifier = Modifier
                            .dpadRightWrapAround(
                                isLastItem = index == collections.lastIndex && collections.size > 1,
                                listState = listState,
                                firstItemFocusRequester = firstItemRequester,
                                coroutineScope = coroutineScope
                            )
                            .focusProperties {
                                if (index == 0 && navFocusRequester != null) {
                                    left = navFocusRequester
                                }
                            },
                        onFocus = { focusedItem ->
                            lastFocusedIndex.intValue = index
                            focusMemoryManager?.saveFocus(rowId, index.toString())
                            currentOnCollectionFocused?.invoke(rowId, focusedItem)
                        },
                        onClick = { clickedItem ->
                            currentOnCollectionClick(clickedItem)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Layered Box-Set Franchise Card (168.dp x 228.dp) with primary front 2:3 poster,
 * stacked secondary poster edges peeking to the top-right, top dark-glass pill,
 * bottom gradient scrim with collection title, and #00D2FF cyan focus ring/glow.
 */
@Composable
fun FranchiseCollectionCard(
    item: FranchiseCollectionItem,
    onFocus: (FranchiseCollectionItem) -> Unit,
    onClick: (FranchiseCollectionItem) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val context = LocalContext.current
    val imageLoader = remember { PeakImageLoader.getInstance(context) }
    val currentItem by rememberUpdatedState(item)
    val currentOnFocus by rememberUpdatedState(onFocus)
    val currentOnClick by rememberUpdatedState(onClick)

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val coroutineScope = rememberCoroutineScope()
    val pressInteraction = remember { PressInteraction.Press(Offset.Zero) }

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1.0f,
        label = "FranchiseScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "FranchiseZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val frontWidthPx = remember(density) { with(density) { FRANCHISE_FRONT_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val frontHeightPx = remember(density) { with(density) { FRANCHISE_FRONT_HEIGHT.roundToPx() }.coerceAtLeast(1) }
    val layerWidthPx = remember(density) { with(density) { FRANCHISE_LAYER_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val layerHeightPx = remember(density) { with(density) { FRANCHISE_LAYER_HEIGHT.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER

    val primaryUrl = item.posterUrls.getOrNull(0)?.takeIf { it.isNotBlank() } ?: item.backdropUrl
    val secondUrl = item.posterUrls.getOrNull(1)?.takeIf { it.isNotBlank() } ?: primaryUrl
    val thirdUrl = item.posterUrls.getOrNull(2)?.takeIf { it.isNotBlank() } ?: secondUrl

    val primaryRequest = remember(item.collectionId, primaryUrl, frontWidthPx, frontHeightPx) {
        buildFranchiseImageRequest(context, primaryUrl, "franchise_${item.collectionId}_0", frontWidthPx, frontHeightPx)
    }
    val secondRequest = remember(item.collectionId, secondUrl, layerWidthPx, layerHeightPx) {
        buildFranchiseImageRequest(context, secondUrl, "franchise_${item.collectionId}_1", layerWidthPx, layerHeightPx)
    }
    val thirdRequest = remember(item.collectionId, thirdUrl, layerWidthPx, layerHeightPx) {
        buildFranchiseImageRequest(context, thirdUrl, "franchise_${item.collectionId}_2", layerWidthPx, layerHeightPx)
    }

    Box(
        modifier = modifier
            .width(MoviesConstants.FRANCHISE_CARD_WIDTH)
            .height(MoviesConstants.FRANCHISE_CARD_HEIGHT)
            .focusRequester(focusRequester)
            .onFocusChanged { state ->
                if (!state.isFocused && isPressed) {
                    coroutineScope.launch {
                        interactionSource.emit(PressInteraction.Release(pressInteraction))
                    }
                }
                if (state.isFocused) {
                    currentOnFocus(currentItem)
                }
            }
            .onKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                if (native.keyCode !in MOVIES_SELECT_KEY_CODES) return@onKeyEvent false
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
    ) {
        // Back stacked layer (peeks top-right)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(FRANCHISE_LAYER_WIDTH)
                .height(FRANCHISE_LAYER_HEIGHT)
                .clip(FRANCHISE_CARD_SHAPE)
                .background(Color(0xFF0A1424))
                .border(
                    width = 1.dp,
                    color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.14f),
                    shape = FRANCHISE_CARD_SHAPE
                )
        ) {
            if (thirdRequest != null) {
                AsyncImage(
                    model = thirdRequest,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.42f }
                )
            }
        }

        // Middle stacked layer (peeks halfway between back and front)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 8.dp)
                .width(FRANCHISE_LAYER_WIDTH)
                .height(FRANCHISE_LAYER_HEIGHT)
                .clip(FRANCHISE_CARD_SHAPE)
                .background(Color(0xFF0C182B))
                .border(
                    width = 1.dp,
                    color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.18f),
                    shape = FRANCHISE_CARD_SHAPE
                )
        ) {
            if (secondRequest != null) {
                AsyncImage(
                    model = secondRequest,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = 0.65f }
                )
            }
        }

        // Primary front poster card with cyan focus ring & lightweight DrawModifierNode glow
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .width(FRANCHISE_FRONT_WIDTH)
                .height(FRANCHISE_FRONT_HEIGHT)
                .moviesCardFocusChrome(
                    shape = FRANCHISE_CARD_SHAPE,
                    glowBlurRadiusPx = glowBlurRadiusPx,
                    showGlow = showGlow,
                    borderStroke = borderStroke
                )
                .background(FRANCHISE_CARD_BG, FRANCHISE_CARD_SHAPE)
                .graphicsLayer {
                    shape = FRANCHISE_CARD_SHAPE
                    clip = true
                }
        ) {
            if (primaryRequest != null) {
                AsyncImage(
                    model = primaryRequest,
                    imageLoader = imageLoader,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Cached top & bottom dark gradient scrims
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val verticalScrim = Brush.verticalGradient(
                            0.0f to Color(0xCC040B16),
                            0.24f to Color.Transparent,
                            0.52f to Color.Transparent,
                            0.80f to Color(0xCC040B16),
                            1.0f to Color(0xFF040B16),
                            startY = 0f,
                            endY = size.height
                        )
                        onDrawBehind {
                            drawRect(brush = verticalScrim)
                        }
                    }
            )

            // Top dark-glass franchise pill
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .background(
                        color = if (isFocused) Color(0xD9040B16) else Color(0xB3040B16),
                        shape = FRANCHISE_PILL_SHAPE
                    )
                    .border(
                        width = 1.dp,
                        color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.70f) else Color.White.copy(alpha = 0.20f),
                        shape = FRANCHISE_PILL_SHAPE
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "FRANCHISE \u2022 ${item.filmCount} FILMS",
                    color = if (isFocused) MOVIES_FOCUSED_CYAN else Color.White.copy(alpha = 0.90f),
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Bottom collection title
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            )
        }
    }
}

private fun buildFranchiseImageRequest(
    context: android.content.Context,
    url: String,
    cacheKeyPrefix: String,
    widthPx: Int,
    heightPx: Int
): ImageRequest? {
    if (url.isBlank()) return null
    return ImageRequest.Builder(context)
        .data(url)
        .memoryCacheKey("${cacheKeyPrefix}_${url.hashCode()}_${widthPx}x${heightPx}")
        .diskCacheKey(url)
        .size(widthPx, heightPx)
        .crossfade(false)
        .allowHardware(true)
        .build()
}
