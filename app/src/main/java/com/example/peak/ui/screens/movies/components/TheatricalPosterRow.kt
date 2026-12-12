package com.example.peak.ui.screens.movies.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import com.example.peak.domain.model.Movie
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.launch

private val POSTER_CARD_SHAPE = RoundedCornerShape(MoviesConstants.THEATRICAL_POSTER_CORNER_RADIUS)
private val POSTER_CARD_BG = Color(0xFF0A1424)
private val POSTER_FALLBACK_VIGNETTE = Brush.verticalGradient(
    0.0f to Color.Transparent,
    0.65f to Color.Transparent,
    1.0f to Color.Black.copy(alpha = 0.85f)
)

/**
 * Theatrical 2:3 Vertical Poster Carousel ("In Cinemas Now").
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TheatricalPosterRow(
    rowId: String,
    title: String,
    movies: List<Movie>,
    onMovieFocused: (String, Movie) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    navFocusRequester: FocusRequester? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    if (movies.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId) {
        FocusRequester().also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnMovieFocused by rememberUpdatedState(onMovieFocused)
    val currentOnMovieSelected by rememberUpdatedState(onMovieSelected)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)

    val horizontalBringIntoViewSpec = rememberMoviesRowBringIntoViewSpec(startPadding)
    val resolvedEndPadding = endPadding ?: rememberMoviesRowEndPadding(
        cardWidth = MoviesConstants.THEATRICAL_POSTER_WIDTH,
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
                text = title,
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
                                .filter { it in movies.indices }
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
                    items = movies,
                    key = { _, movie -> "${rowId}_${movie.movieId}" },
                    contentType = { _, _ -> "theatrical_poster_card" }
                ) { index, movie ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }
                    }

                    TheatricalPosterCard(
                        movie = movie,
                        focusRequester = cardRequester,
                        modifier = Modifier
                            .dpadRightWrapAround(
                                isLastItem = index == movies.lastIndex && movies.size > 1,
                                listState = listState,
                                firstItemFocusRequester = firstItemRequester,
                                coroutineScope = coroutineScope
                            )
                            .focusProperties {
                                if (index == 0 && navFocusRequester != null) {
                                    left = navFocusRequester
                                }
                            },
                        onFocus = { focusedMovie ->
                            lastFocusedIndex.intValue = index
                            focusMemoryManager?.saveFocus(rowId, index.toString())
                            currentOnMovieFocused(rowId, focusedMovie)
                        },
                        onClick = { clickedMovie ->
                            currentOnMovieSelected(clickedMovie)
                            currentOnMovieClick(clickedMovie)
                        }
                    )
                }
            }
        }
    }
}

/**
 * 2:3 Vertical Theatrical Poster Card (135.dp x 202.dp) with 12.dp rounded corners,
 * 1.04f focus lift, and #00D2FF cyan focus ring + DrawModifierNode glow.
 */
@Composable
fun TheatricalPosterCard(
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
        targetValue = if (isFocused) 1.04f else 1.0f,
        label = "TheatricalPosterScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "TheatricalPosterZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val posterWidthPx = remember(density) { with(density) { MoviesConstants.THEATRICAL_POSTER_WIDTH.roundToPx() }.coerceAtLeast(1) }
    val posterHeightPx = remember(density) { with(density) { MoviesConstants.THEATRICAL_POSTER_HEIGHT.roundToPx() }.coerceAtLeast(1) }

    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER

    val posterKey = remember(movie.movieId, movie.mediaType) {
        "${movie.mediaType.name}_${movie.movieId}"
    }
    val posterRequest = remember(movie.movieId, movie.mediaType, movie.imageUrl, posterWidthPx, posterHeightPx) {
        ImageRequest.Builder(context)
            .data(movie.imageUrl)
            .memoryCacheKey("${posterKey}_theatrical_${posterWidthPx}x${posterHeightPx}")
            .diskCacheKey(posterKey)
            .size(posterWidthPx, posterHeightPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
    }
    var isImageError by remember(movie.imageUrl, movie.movieId) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .width(MoviesConstants.THEATRICAL_POSTER_WIDTH)
            .height(MoviesConstants.THEATRICAL_POSTER_HEIGHT)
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
                if (native.keyCode !in MOVIES_SELECT_KEY_CODES) return@onKeyEvent false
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
            .moviesCardFocusChrome(
                shape = POSTER_CARD_SHAPE,
                glowBlurRadiusPx = glowBlurRadiusPx,
                showGlow = showGlow,
                borderStroke = borderStroke
            )
            .background(POSTER_CARD_BG, POSTER_CARD_SHAPE)
            .graphicsLayer {
                shape = POSTER_CARD_SHAPE
                clip = true
            }
    ) {
        if (movie.imageUrl.isNotBlank() && !isImageError) {
            AsyncImage(
                model = posterRequest,
                imageLoader = imageLoader,
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                onError = { isImageError = true },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(POSTER_FALLBACK_VIGNETTE)
                    .padding(12.dp),
                contentAlignment = Alignment.BottomStart
            ) {
                Text(
                    text = movie.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
