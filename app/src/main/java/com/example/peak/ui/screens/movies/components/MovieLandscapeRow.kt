package com.example.peak.ui.screens.movies.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.domain.model.Movie
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.screens.movies.MoviesConstants
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Landscape Movie Row Carousel.
 * Renders horizontal 16:9 landscape carousels with BringIntoViewSpec pivot scrolling
 * and Compose focusGroup/focusRestorer.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun MovieLandscapeRow(
    rowId: String,
    title: String,
    movies: List<Movie>,
    onMovieFocused: (String, Movie) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") isFocusedRow: Boolean = false,
    @Suppress("UNUSED_PARAMETER") activeMovie: Movie? = null,
    showChevron: Boolean = true,
    navFocusRequester: FocusRequester? = null,
    getRequester: ((String, Int) -> FocusRequester)? = null,
    getNextRowRequester: ((Int) -> FocusRequester?)? = null,
    getPrevRowRequester: ((Int) -> FocusRequester?)? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    onPrefetchLogos: ((List<Int>) -> Unit)? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp = MoviesConstants.CONTENT_END_PADDING
) {
    if (movies.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId, getRequester) {
        (getRequester?.invoke(rowId, 0) ?: FocusRequester()).also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentMovies by rememberUpdatedState(movies)
    val currentOnMovieFocused by rememberUpdatedState(onMovieFocused)
    val currentOnMovieSelected by rememberUpdatedState(onMovieSelected)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)
    val currentOnPrefetchLogos by rememberUpdatedState(onPrefetchLogos)

    LaunchedEffect(listState, rowId) {
        if (currentOnPrefetchLogos == null) return@LaunchedEffect
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo
            val list = currentMovies
            if (visible.isEmpty() || list.isEmpty()) {
                emptyList()
            } else {
                val first = visible.first().index.coerceAtLeast(0)
                val last = visible.last().index
                val maxIndex = minOf(list.lastIndex, last + 5)
                if (first > maxIndex) {
                    emptyList()
                } else {
                    (first..maxIndex).mapNotNull { idx ->
                        list.getOrNull(idx)
                            ?.takeIf { it.titleLogoUrl.isNullOrBlank() && !it.isEnriched }
                            ?.movieId
                            ?.toIntOrNull()
                    }
                }
            }
        }
            .distinctUntilChanged()
            .collect { ids ->
                if (ids.isNotEmpty()) {
                    currentOnPrefetchLogos?.invoke(ids)
                }
            }
    }

    val density = LocalDensity.current
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val horizontalBringIntoViewSpec = remember(density, defaultBringIntoViewSpec, isRtl, startPadding) {
        val startPx = with(density) { startPadding.roundToPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> =
                defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val childSize = kotlin.math.abs(size)
                if (isRtl) {
                    val childSmallerThanParent = childSize <= containerSize
                    val initialTarget = containerSize - startPx.toFloat()
                    val targetForTrailingEdge =
                        if (childSmallerThanParent && initialTarget < childSize) childSize else initialTarget
                    return (offset + size) - targetForTrailingEdge
                } else {
                    val target = startPx.toFloat()
                    val space = containerSize - target
                    val leading = if (childSize <= containerSize && space < childSize) containerSize - childSize else target
                    return offset - leading
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        // Section Header Row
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

            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        // Horizontal Landscape Carousel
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
                    end = endPadding,
                    top = 4.dp,
                    bottom = 4.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                itemsIndexed(
                    items = movies,
                    key = { _, movie -> "${rowId}_${movie.movieId}" },
                    contentType = { _, _ -> "landscape_card" }
                ) { index, movie ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index, getRequester) {
                            val requester = getRequester?.invoke(rowId, index) ?: FocusRequester()
                            itemRequesters[index] = requester
                            requester
                        }
                    }
                    val prevCardRequester = if (index > 0) getRequester?.invoke(rowId, index - 1) else null
                    val nextCardRequester = if (index < movies.size - 1) getRequester?.invoke(rowId, index + 1) else null

                    val upRequester = getPrevRowRequester?.invoke(index)
                    val downRequester = getNextRowRequester?.invoke(index)

                    MovieLandscapeCard(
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
                                if (index == 0) {
                                    left = navFocusRequester ?: left
                                } else if (prevCardRequester != null) {
                                    left = prevCardRequester
                                }
                                if (nextCardRequester != null) {
                                    right = nextCardRequester
                                }
                                if (upRequester != null) up = upRequester
                                if (downRequester != null) down = downRequester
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
