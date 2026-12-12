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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.Movie
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.DoubleFeatureItem
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val DOUBLE_FEATURE_CARD_SHAPE = RoundedCornerShape(MoviesConstants.DOUBLE_FEATURE_CARD_CORNER_RADIUS)
private val DOUBLE_FEATURE_POSTER_SHAPE = RoundedCornerShape(7.dp)
private val DOUBLE_FEATURE_PILL_SHAPE = RoundedCornerShape(4.dp)
private val DOUBLE_FEATURE_CARD_BG = Color(0xFF0A1424)

/**
 * Dual-poster Double Features Carousel (280.dp x 150.dp cards).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DoubleFeatureRow(
    doubleFeatures: List<DoubleFeatureItem>,
    onDoubleFeatureClick: (DoubleFeatureItem) -> Unit,
    modifier: Modifier = Modifier,
    rowId: String = "movies_double_features",
    onDoubleFeatureFocused: ((String, DoubleFeatureItem) -> Unit)? = null,
    navFocusRequester: FocusRequester? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    if (doubleFeatures.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId) {
        FocusRequester().also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnDoubleFeatureClick by rememberUpdatedState(onDoubleFeatureClick)
    val currentOnDoubleFeatureFocused by rememberUpdatedState(onDoubleFeatureFocused)

    val horizontalBringIntoViewSpec = rememberMoviesRowBringIntoViewSpec(startPadding)
    val resolvedEndPadding = endPadding ?: rememberMoviesRowEndPadding(
        cardWidth = MoviesConstants.DOUBLE_FEATURE_CARD_WIDTH,
        startPadding = startPadding
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        Text(
            text = "Double Features",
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
                                .filter { it in doubleFeatures.indices }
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
                    items = doubleFeatures,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "double_feature_card" }
                ) { index, doubleFeatureItem ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }
                    }

                    DoubleFeatureCard(
                        item = doubleFeatureItem,
                        focusRequester = cardRequester,
                        modifier = Modifier
                            .dpadRightWrapAround(
                                isLastItem = index == doubleFeatures.lastIndex && doubleFeatures.size > 1,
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
                            currentOnDoubleFeatureFocused?.invoke(rowId, focusedItem)
                        },
                        onClick = { clickedItem ->
                            currentOnDoubleFeatureClick(clickedItem)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Dual-poster Double Feature Pairing Card (280.dp x 150.dp).
 * Renders two side-by-side 2:3 movie posters joined by a centered "AND" badge
 * beneath a "DOUBLE FEATURE" pill, with pairing title underneath.
 */
@Composable
fun DoubleFeatureCard(
    item: DoubleFeatureItem,
    onFocus: (DoubleFeatureItem) -> Unit,
    onClick: (DoubleFeatureItem) -> Unit,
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
        label = "DoubleFeatureScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "DoubleFeatureZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val miniPosterWidthDp = 58.dp
    val miniPosterHeightDp = 87.dp
    val miniPosterWidthPx = remember(density) { with(density) { miniPosterWidthDp.roundToPx() }.coerceAtLeast(1) }
    val miniPosterHeightPx = remember(density) { with(density) { miniPosterHeightDp.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER

    val firstPosterRequest = remember(item.firstMovie.movieId, item.firstMovie.imageUrl, miniPosterWidthPx, miniPosterHeightPx) {
        buildMiniPosterRequest(context, item.firstMovie, miniPosterWidthPx, miniPosterHeightPx)
    }
    val secondPosterRequest = remember(item.secondMovie.movieId, item.secondMovie.imageUrl, miniPosterWidthPx, miniPosterHeightPx) {
        buildMiniPosterRequest(context, item.secondMovie, miniPosterWidthPx, miniPosterHeightPx)
    }

    Box(
        modifier = modifier
            .width(MoviesConstants.DOUBLE_FEATURE_CARD_WIDTH)
            .height(MoviesConstants.DOUBLE_FEATURE_CARD_HEIGHT)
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
                shape = DOUBLE_FEATURE_CARD_SHAPE,
                glowBlurRadiusPx = glowBlurRadiusPx,
                showGlow = showGlow,
                borderStroke = borderStroke
            )
            .background(DOUBLE_FEATURE_CARD_BG, DOUBLE_FEATURE_CARD_SHAPE)
            .graphicsLayer {
                shape = DOUBLE_FEATURE_CARD_SHAPE
                clip = true
            }
    ) {
        // Cached ambient gradient background
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val ambient = Brush.verticalGradient(
                        0.0f to Color(0xFF101D33),
                        1.0f to Color(0xFF040B16),
                        startY = 0f,
                        endY = size.height
                    )
                    onDrawBehind {
                        drawRect(brush = ambient)
                    }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                AsyncImage(
                    model = firstPosterRequest,
                    imageLoader = imageLoader,
                    contentDescription = item.firstMovie.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(miniPosterWidthDp)
                        .height(miniPosterHeightDp)
                        .clip(DOUBLE_FEATURE_POSTER_SHAPE)
                        .border(1.dp, Color.White.copy(alpha = 0.16f), DOUBLE_FEATURE_POSTER_SHAPE)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.10f),
                                shape = DOUBLE_FEATURE_PILL_SHAPE
                            )
                            .border(
                                width = 1.dp,
                                color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.18f),
                                shape = DOUBLE_FEATURE_PILL_SHAPE
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.tag,
                            color = if (isFocused) MOVIES_FOCUSED_CYAN else Color.White.copy(alpha = 0.85f),
                            fontSize = 7.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(Color(0xFF040B16), CircleShape)
                            .border(
                                width = 1.dp,
                                color = if (isFocused) MOVIES_FOCUSED_CYAN.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.28f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "AND",
                            color = if (isFocused) MOVIES_FOCUSED_CYAN else Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                    }
                }

                AsyncImage(
                    model = secondPosterRequest,
                    imageLoader = imageLoader,
                    contentDescription = item.secondMovie.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(miniPosterWidthDp)
                        .height(miniPosterHeightDp)
                        .clip(DOUBLE_FEATURE_POSTER_SHAPE)
                        .border(1.dp, Color.White.copy(alpha = 0.16f), DOUBLE_FEATURE_POSTER_SHAPE)
                )
            }

            Spacer(modifier = Modifier.height(5.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.headline,
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = item.subtitle,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun buildMiniPosterRequest(
    context: android.content.Context,
    movie: Movie,
    widthPx: Int,
    heightPx: Int
): ImageRequest {
    val key = "${movie.mediaType.name}_${movie.movieId}"
    return ImageRequest.Builder(context)
        .data(movie.imageUrl)
        .memoryCacheKey("${key}_df_${widthPx}x${heightPx}")
        .diskCacheKey(key)
        .size(widthPx, heightPx)
        .crossfade(false)
        .allowHardware(true)
        .build()
}
