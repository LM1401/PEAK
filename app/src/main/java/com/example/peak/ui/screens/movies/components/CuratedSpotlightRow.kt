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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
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
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.CuratedSpotlightItem
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val SPOTLIGHT_CARD_SHAPE = RoundedCornerShape(MoviesConstants.SPOTLIGHT_CARD_CORNER_RADIUS)
private val SPOTLIGHT_BADGE_SHAPE = RoundedCornerShape(4.dp)
private val SPOTLIGHT_CARD_BG = Color(0xFF040B16)

/**
 * Director & Curated Spotlights Carousel (300.dp x 135.dp, 21:9 wide editorial cards).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun CuratedSpotlightRow(
    spotlights: List<CuratedSpotlightItem>,
    onSpotlightClick: (CuratedSpotlightItem) -> Unit,
    modifier: Modifier = Modifier,
    rowId: String = "movies_curated_spotlights",
    onSpotlightFocused: ((String, CuratedSpotlightItem) -> Unit)? = null,
    navFocusRequester: FocusRequester? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    if (spotlights.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId) {
        FocusRequester().also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnSpotlightClick by rememberUpdatedState(onSpotlightClick)
    val currentOnSpotlightFocused by rememberUpdatedState(onSpotlightFocused)

    val horizontalBringIntoViewSpec = rememberMoviesRowBringIntoViewSpec(startPadding)
    val resolvedEndPadding = endPadding ?: rememberMoviesRowEndPadding(
        cardWidth = MoviesConstants.SPOTLIGHT_CARD_WIDTH,
        startPadding = startPadding
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        Text(
            text = "Director & Curated Spotlights",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(
                start = startPadding,
                bottom = 12.dp
            )
        )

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
                                .filter { it in spotlights.indices }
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
                    top = 4.dp,
                    bottom = 4.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(MoviesConstants.PHASE2_CARD_SPACING)
            ) {
                itemsIndexed(
                    items = spotlights,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "curated_spotlight_card" }
                ) { index, spotlightItem ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }
                    }

                    CuratedSpotlightCard(
                        item = spotlightItem,
                        focusRequester = cardRequester,
                        modifier = Modifier
                            .dpadRightWrapAround(
                                isLastItem = index == spotlights.lastIndex && spotlights.size > 1,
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
                            currentOnSpotlightFocused?.invoke(rowId, focusedItem)
                        },
                        onClick = { clickedItem ->
                            currentOnSpotlightClick(clickedItem)
                        }
                    )
                }
            }
        }
    }
}

/**
 * 21:9 Wide Editorial Spotlight Card (300.dp x 135.dp) with wide backdrop,
 * cached dark left-to-right gradient scrim, category badge pill, bold title,
 * movie count, and #00D2FF cyan focus ring/glow.
 */
@Composable
fun CuratedSpotlightCard(
    item: CuratedSpotlightItem,
    onFocus: (CuratedSpotlightItem) -> Unit,
    onClick: (CuratedSpotlightItem) -> Unit,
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
        label = "CuratedSpotlightScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "CuratedSpotlightZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val cardWidthPx = remember(density) { with(density) { MoviesConstants.SPOTLIGHT_CARD_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val cardHeightPx = remember(density) { with(density) { MoviesConstants.SPOTLIGHT_CARD_HEIGHT.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER

    val backdropRequest = remember(item.id, item.backdropUrl, cardWidthPx, cardHeightPx) {
        val url = item.backdropUrl
        if (url.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("spotlight_${item.id}_${url.hashCode()}_${cardWidthPx}x${cardHeightPx}")
                .diskCacheKey(url)
                .size(cardWidthPx, cardHeightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .width(MoviesConstants.SPOTLIGHT_CARD_WIDTH)
            .height(MoviesConstants.SPOTLIGHT_CARD_HEIGHT)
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
            .moviesCardFocusChrome(
                shape = SPOTLIGHT_CARD_SHAPE,
                glowBlurRadiusPx = glowBlurRadiusPx,
                showGlow = showGlow,
                borderStroke = borderStroke
            )
            .background(SPOTLIGHT_CARD_BG, SPOTLIGHT_CARD_SHAPE)
            .graphicsLayer {
                shape = SPOTLIGHT_CARD_SHAPE
                clip = true
            }
    ) {
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
                imageLoader = imageLoader,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Cached dark left-to-right gradient scrim
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val leftScrim = Brush.horizontalGradient(
                        0.0f to SPOTLIGHT_CARD_BG.copy(alpha = 0.96f),
                        0.46f to SPOTLIGHT_CARD_BG.copy(alpha = 0.80f),
                        0.78f to SPOTLIGHT_CARD_BG.copy(alpha = 0.35f),
                        1.0f to SPOTLIGHT_CARD_BG.copy(alpha = 0.14f),
                        startX = 0f,
                        endX = size.width
                    )
                    onDrawBehind {
                        drawRect(brush = leftScrim)
                    }
                }
        )

        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.72f)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier
                    .background(
                        color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.12f),
                        shape = SPOTLIGHT_BADGE_SHAPE
                    )
                    .border(
                        width = 1.dp,
                        color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.20f),
                        shape = SPOTLIGHT_BADGE_SHAPE
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = item.badge,
                    color = if (isFocused) MOVIES_FOCUSED_CYAN else Color.White.copy(alpha = 0.90f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp,
                    maxLines = 1
                )
            }

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 17.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = item.movieCountLabel,
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
