package com.example.peak.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.tv.material3.Surface
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import com.example.peak.PeakDependencyProvider
import com.example.peak.domain.model.FocusState
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import com.example.peak.domain.model.Row
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.image.ImageWarmingManager
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.home.HomeConstants
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

internal data class FocusedLogoWarmTarget(
    val mediaType: MediaType,
    val mediaId: String,
    val logoUrl: String
)

internal fun Movie?.toFocusedLogoWarmTarget(): FocusedLogoWarmTarget? =
    this?.takeIf { it.isEnriched && !it.titleLogoUrl.isNullOrBlank() }?.let {
        FocusedLogoWarmTarget(
            mediaType = it.mediaType,
            mediaId = it.movieId,
            logoUrl = it.titleLogoUrl.orEmpty()
        )
    }

internal fun resolveFocusedMovie(
    rowMovies: List<Movie>,
    focusedMovieId: String?,
    focusedMediaType: MediaType?,
    focusedStateMovie: Movie?
): Movie? {
    val rowMovie = rowMovies.firstOrNull {
        it.movieId == focusedMovieId && it.mediaType == focusedMediaType
    }
    val stateMovie = focusedStateMovie?.takeIf {
        it.movieId == focusedMovieId && it.mediaType == focusedMediaType
    }

    return when {
        stateMovie?.isEnriched == true -> stateMovie
        rowMovie?.isEnriched == true -> rowMovie
        stateMovie != null -> stateMovie
        else -> rowMovie
    }
}

@OptIn(ExperimentalFoundationApi::class)
private object NoScrollBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * Reusable Movie Row component for TV browsing screens.
 * Optimized for GPU-accelerated expansion and synchronous focus warming.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MovieRow(
    row: Row,
    focusStateFlow: StateFlow<FocusState?>,
    onMovieFocused: (String, String, MediaType) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    progressMap: Map<String, Float>? = null,
    focusManager: FocusMemoryManager? = null,
    restorationMovieId: String? = null,
    restorationMediaType: MediaType? = null,
    onRestorationComplete: () -> Unit = {},
    isNearViewport: Boolean = true,
    onVerticalMove: ((String, Int) -> Unit)? = null,
    onHorizontalNavigate: (() -> Unit)? = null,
    prevRowId: String? = null,
    prevRowSize: Int = 0,
    nextRowId: String? = null,
    nextRowSize: Int = 0,
    focusRegistry: com.example.peak.ui.focus.MovieRowFocusManager? = null,
    navFocusRequester: FocusRequester? = null,
    listState: LazyListState = rememberLazyListState(),
    firstCardFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val imageLoader = remember(context) { PeakImageLoader.getInstance(context) }

    val isFocusedState = remember(row.id, focusStateFlow) {
        focusStateFlow.map { state -> state?.rowId == row.id }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val focusedRowOffsetPx = remember(density) { with(density) { 50.dp.toPx() } }
    
    // BACKWARD COMPATIBILITY: Internal map if no registry provided
    val localFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }

    fun getRequester(index: Int, movie: Movie): FocusRequester {
        return focusRegistry?.getCardRequester(row.id, index)
            ?: localFocusRequesters.getOrPut(movie.stableKey) { FocusRequester() }
    }

    // PRECISION RESTORATION: Explicitly targets the card FocusRequester after materialization
    LaunchedEffect(restorationMovieId, restorationMediaType, row.movies.size) {
        if (restorationMovieId != null && restorationMediaType != null) {
            val index = row.movies.indexOfFirst {
                it.movieId == restorationMovieId && it.mediaType == restorationMediaType
            }
            if (index != -1) {
                val isAlreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == index }
                if (!isAlreadyVisible) {
                    // 1. Force materialization only when offscreen
                    listState.scrollToItem(index, 0)
                }

                // 2. Focus immediately if already materialized, else retry over up to 4 frames
                val requester = getRequester(index, row.movies[index])
                var focused = if (isAlreadyVisible) {
                    try {
                        requester.requestFocus()
                        true
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    false
                }
                if (!focused) {
                    for (attempt in 0 until 4) {
                        withFrameNanos { }
                        focused = try {
                            requester.requestFocus()
                            true
                        } catch (_: Exception) {
                            false
                        }
                        if (focused) break
                    }
                }

                // 3. Signal completion to clear restoration state
                onRestorationComplete()
            }
        }
    }

    val repository = remember { PeakDependencyProvider.getMovieRepository(context) }
    val currentMovies by rememberUpdatedState(row.movies)

    // PREDICTIVE SCROLL PRE-DECODING (WARMING)
    // Optimized: Keyed by row.id to prevent restarts on progressive data arrivals.
    // Window reduced to 5 for lighter speculative workload.
    LaunchedEffect(isNearViewport, row.id) {
        if (!isNearViewport) return@LaunchedEffect

        var prevIndex = -1
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collectLatest { index ->
                if (index == prevIndex) return@collectLatest
                prevIndex = index
                val movies = currentMovies
                if (movies.isNotEmpty()) {
                    val windowSize = 5
                    val endIndex = (index + windowSize).coerceAtMost(movies.size)
                    val moviesToWarm = movies.subList(index, endIndex)

                    val prefetchWindowSize = 3
                    val prefetchEndIndex = (index + prefetchWindowSize).coerceAtMost(movies.size)
                    val moviesToPrefetch = movies.subList(index, prefetchEndIndex)

                    repository.prefetchMetadata(moviesToPrefetch)
                    ImageWarmingManager.warm(context, imageLoader, moviesToWarm, warmBackdrops = false)
                }
            }
    }

    // Re-evaluate logo eligibility when the focused item is enriched or its logo URL changes.
    // Keep this separate from focus scrolling/poster warming so enrichment does not restart those effects.
    LaunchedEffect(row.id, focusStateFlow) {
        snapshotFlow { currentMovies }
            .combine(
                focusStateFlow
                    .map { state -> state?.takeIf { it.rowId == row.id } }
                    .distinctUntilChanged()
            ) { movies, rowFocusState ->
                if (rowFocusState == null) {
                    null to null
                } else {
                    val resolved = resolveFocusedMovie(
                        rowMovies = movies,
                        focusedMovieId = rowFocusState.movieId,
                        focusedMediaType = rowFocusState.mediaType,
                        focusedStateMovie = rowFocusState.movie
                    )
                    resolved.toFocusedLogoWarmTarget() to resolved?.studioLogoUrl?.takeIf { it.isNotBlank() }
                }
            }
            .distinctUntilChanged()
            .collectLatest { (target, studioLogoUrl) ->
                if (target != null || studioLogoUrl != null) {
                    delay(120L)
                    if (target != null) {
                        ImageWarmingManager.warmLogo(
                            context = context,
                            imageLoader = imageLoader,
                            mediaType = target.mediaType,
                            mediaId = target.mediaId,
                            logoUrl = target.logoUrl,
                            studioLogoUrl = studioLogoUrl
                        )
                    } else {
                        ImageWarmingManager.warmStudioLogo(
                            context = context,
                            imageLoader = imageLoader,
                            studioLogoUrl = studioLogoUrl
                        )
                    }
                }
            }
    }

    val isRowFocusedInternalRef = remember { BooleanArray(1) }

    // Persist focus, align scroll immediately, and debounce image warming on focus change
    LaunchedEffect(row.id, focusStateFlow) {
        var prevFocusedMovie: Movie? = null

        focusStateFlow
            .map { state -> state?.takeIf { it.rowId == row.id }?.movieId }
            .distinctUntilChanged()
            .collectLatest { focusedMovieId ->
                if (focusedMovieId == null) return@collectLatest
                val movies = currentMovies
                val index = movies.indexOfFirst { it.movieId == focusedMovieId }
                val focused = movies.getOrNull(index) ?: return@collectLatest

                focusManager?.saveFocus(row.id, focused.movieId)

                coroutineScope {
                    // WHOLE-CARD SCROLL ALIGNMENT: Scroll list to align to a deterministic card-aligned offset
                    launch {
                        if (index >= 0) {
                            val unfocusedWidthPx = with(density) { 145.dp.toPx() }
                            val layoutInfo = listState.layoutInfo
                            val visibleItems = layoutInfo.visibleItemsInfo
                            val targetItem = visibleItems.find { item -> item.index == index }

                            if (targetItem != null) {
                                val viewportStart = layoutInfo.viewportStartOffset
                                val viewportEnd = layoutInfo.viewportEndOffset
                                val isComfortablyVisible = targetItem.offset >= viewportStart + unfocusedWidthPx &&
                                    (targetItem.offset + targetItem.size) <= viewportEnd - unfocusedWidthPx
                                if (!isComfortablyVisible) {
                                    var extraWidthPx = 0f
                                    for (item in visibleItems) {
                                        if (item.index < index) {
                                            val extra = item.size - unfocusedWidthPx
                                            if (extra > 0f) {
                                                extraWidthPx += extra
                                            }
                                        }
                                    }
                                    val deltaPx = targetItem.offset - extraWidthPx
                                    if (abs(deltaPx) > 5.0f) {
                                        listState.animateScrollBy(deltaPx)
                                    }
                                }
                            } else {
                                listState.scrollToItem(index, 0)
                            }
                        }
                    }

                    // Settle delay so rapid D-pad navigation does not churn Coil image warming
                    launch {
                        delay(120L)
                        if (prevFocusedMovie != null && prevFocusedMovie?.movieId != focused.movieId) {
                            ImageWarmingManager.cancelWarming(prevFocusedMovie!!, cancelBackdropOnly = true)
                        }
                        prevFocusedMovie = focused
                        ImageWarmingManager.warmSingle(context, imageLoader, focused, warmBackdrops = false)
                        ImageWarmingManager.warmCardBackdrop(context, imageLoader, focused.mediaType, focused.movieId, focused.backdropUrl)

                        // Predictive pre-decoding for neighbors - Posters only
                        val nextMovie = movies.getOrNull(index + 1)
                        val prevMovie = movies.getOrNull(index - 1)
                        nextMovie?.let { m -> ImageWarmingManager.warmSingle(context, imageLoader, m, warmBackdrops = false) }
                        prevMovie?.let { m -> ImageWarmingManager.warmSingle(context, imageLoader, m, warmBackdrops = false) }
                    }
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(HomeConstants.HOME_ROW_SLOT_HEIGHT - HomeConstants.HOME_ROW_SPACING)
            .graphicsLayer {
                translationY = if (isFocusedState.value) focusedRowOffsetPx else 0f
            }
            .padding(top = 4.dp)
            .onFocusChanged { focusState ->
                if (focusState.hasFocus && !isRowFocusedInternalRef[0]) {
                    // ENTRY RESTORATION: When row gains focus from outside, restore last known position
                    val lastId = focusManager?.getRememberedId(row.id)
                    if (lastId != null) {
                        val movies = currentMovies
                        val index = movies.indexOfFirst { it.movieId == lastId }
                        if (index != -1) {
                            try {
                                getRequester(index, movies[index]).requestFocus()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                isRowFocusedInternalRef[0] = focusState.hasFocus
            },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = row.title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = HomeConstants.HOME_CONTENT_START_PADDING)
        )

        val sharedShimmerOffset = if (row.isPlaceholder && isNearViewport) rememberShimmerOffsetState() else null
        val onCardFocus = remember(row.id, onMovieFocused) {
            { m: Movie? ->
                if (m != null) {
                    onMovieFocused(row.id, m.movieId, m.mediaType)
                }
            }
        }

        // SINGLE LAZYROW: Prevents structural disposal during placeholder -> content transition.
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoScrollBringIntoViewSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier
                    .wrapContentHeight()
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = HomeConstants.HOME_CONTENT_START_PADDING,
                    end = 120.dp,
                    top = 0.dp,
                    bottom = 4.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (row.isPlaceholder) {
                    // SKELETON SLOT: Stable keys to maintain focus during loading state
                    items(10, key = { index -> "${row.id}_skeleton_slot_$index" }) {
                        SkeletonMovieCard(
                            shimmerOffsetState = sharedShimmerOffset,
                            shimmerEnabled = isNearViewport
                        )
                    }
                } else {
                    // CONTENT SLOT: Stable Data ID keys to ensure focus survives recomposition and metadata updates
                    itemsIndexed(
                        items = row.movies,
                        key = { _, movie -> "${row.id}_${movie.stableKey}" },
                        contentType = { _, _ -> "movie_card" }
                    ) { index, movie ->
                        val focusRequester = getRequester(index, movie)

                        val prevFocusRequester = if (index > 0) getRequester(index - 1, row.movies[index - 1]) else null

                        StableMovieCardWrapper(
                            movie = movie,
                            index = index,
                            progress = progressMap?.get(movie.stableKey),
                            focusRequester = focusRequester,
                            extraFocusRequester = if (index == 0) firstCardFocusRequester else null,
                            prevFocusRequester = prevFocusRequester,
                            onFocus = onCardFocus,
                            onMovieSelected = onMovieSelected,
                            onMovieClick = onMovieClick,
                            onVerticalMove = onVerticalMove,
                            onHorizontalNavigate = onHorizontalNavigate,
                            prevRowId = prevRowId,
                            prevRowSize = prevRowSize,
                            nextRowId = nextRowId,
                            nextRowSize = nextRowSize,
                            navFocusRequester = navFocusRequester,
                            shimmerEnabled = isNearViewport
                        )
                    }
                }
            }
        }
    }
}

/**
 * Performance-optimised wrapper.
 * Refactored: Uses local focus state for frame-perfect expansion.
 */
@Composable
private fun StableMovieCardWrapper(
    movie: Movie,
    index: Int,
    progress: Float?,
    focusRequester: FocusRequester,
    extraFocusRequester: FocusRequester? = null,
    prevFocusRequester: FocusRequester? = null,
    onFocus: (Movie?) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
    onVerticalMove: ((String, Int) -> Unit)? = null,
    onHorizontalNavigate: (() -> Unit)? = null,
    prevRowId: String? = null,
    prevRowSize: Int = 0,
    nextRowId: String? = null,
    nextRowSize: Int = 0,
    navFocusRequester: FocusRequester? = null,
    shimmerEnabled: Boolean = true
) {
    // FIX: Local focus is the single source of truth for visual expansion
    var isLocalFocused by remember { mutableStateOf(false) }
    val isWidthSettledState = remember { mutableStateOf(false) }

    val cardWidthState = animateDpAsState(
        targetValue = if (isLocalFocused) 320.dp else 145.dp,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "card_width",
        finishedListener = { finalWidth ->
            if (isLocalFocused && finalWidth >= 319.5.dp) {
                isWidthSettledState.value = true
            }
        }
    )
    // Read strictly inside draw/effect scopes so MovieCard never recomposes during the 160ms width animation
    val settledProvider = remember(isWidthSettledState) {
        { isWidthSettledState.value }
    }
    val rememberedOnClick = remember(onMovieSelected, onMovieClick) {
        { clickedMovie: Movie ->
            onMovieSelected(clickedMovie)
            onMovieClick(clickedMovie)
        }
    }

    Column(
        modifier = Modifier
            .animatedWidth(cardWidthState)
            .padding(vertical = 10.dp)
            .onFocusChanged {
                val focused = it.hasFocus
                isLocalFocused = focused
                isWidthSettledState.value = focused && cardWidthState.value >= 319.5.dp
            }
            .onKeyEvent {
                if (it.type == KeyEventType.KeyDown) {
                    when (it.key) {
                        Key.DirectionRight, Key.DirectionLeft -> {
                            onHorizontalNavigate?.invoke()
                            false
                        }
                        Key.DirectionDown -> {
                            if (nextRowId != null && onVerticalMove != null) {
                                onVerticalMove(nextRowId, index.coerceAtMost(nextRowSize - 1))
                                true
                            } else if (nextRowId == null) {
                                true // BOUNDARY PROTECTION: Cancel move
                            } else false
                        }
                        Key.DirectionUp -> {
                            if (prevRowId != null && onVerticalMove != null) {
                                onVerticalMove(prevRowId, index.coerceAtMost(prevRowSize - 1))
                                true
                            } else if (prevRowId == null) {
                                true // BOUNDARY PROTECTION: Cancel move
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
            .zIndex(if (isLocalFocused) 10f else 1f)
    ) {
        val cardModifier = remember(
            focusRequester,
            extraFocusRequester,
            index,
            navFocusRequester,
            prevFocusRequester
        ) {
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .focusRequester(focusRequester)
                .let { base ->
                    if (extraFocusRequester != null) {
                        base.focusRequester(extraFocusRequester)
                    } else {
                        base
                    }
                }
                .focusProperties {
                    // HORIZONTAL DETERMINISM
                    left = if (index == 0) {
                        navFocusRequester ?: left
                    } else {
                        prevFocusRequester ?: left
                    }
                }
        }
        MovieCard(
            movie = movie,
            modifier = cardModifier,
            progress = progress,
            settledProvider = settledProvider,
            shimmerEnabled = shimmerEnabled,
            onFocus = onFocus,
            onClick = rememberedOnClick
        )
    }
}

private fun Modifier.animatedWidth(widthState: State<Dp>): Modifier =
    this.then(AnimatedWidthElement(widthState))

private data class AnimatedWidthElement(
    private val widthState: State<Dp>
) : ModifierNodeElement<AnimatedWidthNode>() {
    override fun create(): AnimatedWidthNode = AnimatedWidthNode(widthState)

    override fun update(node: AnimatedWidthNode) {
        if (node.widthState !== widthState) {
            node.widthState = widthState
            node.invalidateMeasurement()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "animatedWidth"
        properties["widthState"] = widthState
    }
}

private class AnimatedWidthNode(
    var widthState: State<Dp>
) : LayoutModifierNode, Modifier.Node() {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val targetWidthPx = constraints.constrainWidth(widthState.value.roundToPx())
        val childConstraints = constraints.copy(
            minWidth = targetWidthPx,
            maxWidth = targetWidthPx
        )
        val placeable = measurable.measure(childConstraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeRelative(0, 0)
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int
    ): Int = widthState.value.roundToPx().coerceAtLeast(0)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int
    ): Int = widthState.value.roundToPx().coerceAtLeast(0)
}
