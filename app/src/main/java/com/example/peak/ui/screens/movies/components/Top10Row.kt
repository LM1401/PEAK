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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.domain.model.Movie
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.screens.home.HomeConstants
import com.example.peak.ui.screens.movies.MoviesConstants
import com.example.peak.ui.screens.movies.Top10SectionState
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Top 10 Ranked Movie Carousel.
 * Uses horizontal BringIntoViewSpec for smooth pivot scrolling and Compose focusGroup/focusRestorer.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun Top10Row(
    top10State: Top10SectionState,
    onMovieFocused: (String, Movie) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") isFocusedRow: Boolean = false,
    @Suppress("UNUSED_PARAMETER") activeMovie: Movie? = null,
    rowId: String = "movies_top10",
    navFocusRequester: FocusRequester? = null,
    getRequester: ((String, Int) -> FocusRequester)? = null,
    getNextRowRequester: ((Int) -> FocusRequester?)? = null,
    getPrevRowRequester: ((Int) -> FocusRequester?)? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    onPrefetchLogos: ((List<Int>) -> Unit)? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    val items = top10State.items
    if (items.isEmpty() && !top10State.isLoading) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId, getRequester) {
        (getRequester?.invoke(rowId, 0) ?: FocusRequester()).also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentItems by rememberUpdatedState(items)
    val currentOnMovieFocused by rememberUpdatedState(onMovieFocused)
    val currentOnMovieSelected by rememberUpdatedState(onMovieSelected)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)
    val currentOnPrefetchLogos by rememberUpdatedState(onPrefetchLogos)

    LaunchedEffect(listState, rowId) {
        if (currentOnPrefetchLogos == null) return@LaunchedEffect
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo
            val list = currentItems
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
                            ?.movie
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
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val resolvedEndPadding = endPadding ?: (
        screenWidthDp - HomeConstants.HOME_SIDEBAR_WIDTH - MoviesConstants.TOP10_ARTWORK_WIDTH - startPadding
    ).coerceAtLeast(MoviesConstants.CONTENT_END_PADDING)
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
        // Section Header Row ("Top 10 in the UK Today >")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(
                start = startPadding,
                bottom = 12.dp
            )
        ) {
            val titleText = buildAnnotatedString {
                append("Top 10 in the ")
                withStyle(
                    style = SpanStyle(
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                ) {
                    append("UK Today")
                }
            }

            Text(
                text = titleText,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(24.dp)
            )
        }

        // Horizontal Top 10 Carousel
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
                                .filter { it in items.indices }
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
                horizontalArrangement = Arrangement.spacedBy(MoviesConstants.TOP10_CARD_SPACING)
            ) {
                itemsIndexed(
                    items = items,
                    key = { _, rankedMovie -> "${rowId}_${rankedMovie.movie.movieId}" },
                    contentType = { _, _ -> "top10_card" }
                ) { index, rankedMovie ->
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
                    val nextCardRequester = if (index < items.size - 1) getRequester?.invoke(rowId, index + 1) else null

                    val upRequester = getPrevRowRequester?.invoke(index)
                    val downRequester = getNextRowRequester?.invoke(index)

                    Box(
                        modifier = Modifier.height(MoviesConstants.TOP10_ARTWORK_HEIGHT),
                        contentAlignment = Alignment.Center
                    ) {
                        Top10Card(
                            rankedMovie = rankedMovie,
                            focusRequester = cardRequester,
                            modifier = Modifier
                                .dpadRightWrapAround(
                                    isLastItem = index == items.lastIndex && items.size > 1,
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
}
