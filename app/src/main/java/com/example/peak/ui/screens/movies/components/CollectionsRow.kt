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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.screens.home.HomeConstants
import com.example.peak.ui.screens.movies.CollectionItem
import com.example.peak.ui.screens.movies.CollectionsSectionState

/**
 * Collections Row Carousel.
 * Uses horizontal BringIntoViewSpec pivot scrolling and Compose focusGroup/focusRestorer.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun CollectionsRow(
    collectionsState: CollectionsSectionState,
    onCollectionClick: (CollectionItem) -> Unit,
    modifier: Modifier = Modifier,
    onCollectionFocused: ((String, CollectionItem) -> Unit)? = null,
    rowId: String = "movies_collections",
    navFocusRequester: FocusRequester? = null,
    getRequester: ((String, Int) -> FocusRequester)? = null,
    getNextRowRequester: ((Int) -> FocusRequester?)? = null,
    getPrevRowRequester: ((Int) -> FocusRequester?)? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = HomeConstants.HOME_CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    val items = collectionsState.items
    if (items.isEmpty() && !collectionsState.isLoading) return

    val listState = rememberLazyListState()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnCollectionClick by rememberUpdatedState(onCollectionClick)
    val currentOnCollectionFocused by rememberUpdatedState(onCollectionFocused)

    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val resolvedEndPadding = endPadding ?: (
        screenWidthDp - HomeConstants.HOME_SIDEBAR_WIDTH - com.example.peak.ui.screens.movies.MoviesConstants.COLLECTION_CARD_WIDTH - startPadding
    ).coerceAtLeast(48.dp)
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
        // Section Header
        Text(
            text = "Collections",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(
                start = startPadding,
                bottom = 12.dp
            )
        )

        // Horizontal Carousel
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
                    top = 4.dp,
                    bottom = 4.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                itemsIndexed(
                    items = items,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "collection_card" }
                ) { index, collectionItem ->
                    val cardRequester = remember(rowId, index, getRequester) {
                        val requester = getRequester?.invoke(rowId, index) ?: FocusRequester()
                        itemRequesters[index] = requester
                        requester
                    }
                    val prevCardRequester = if (index > 0) getRequester?.invoke(rowId, index - 1) else null
                    val nextCardRequester = if (index < items.size - 1) getRequester?.invoke(rowId, index + 1) else null

                    val upRequester = getPrevRowRequester?.invoke(index)
                    val downRequester = getNextRowRequester?.invoke(index)

                    CollectionCard(
                        item = collectionItem,
                        onClick = { clickedItem -> currentOnCollectionClick(clickedItem) },
                        focusRequester = cardRequester,
                        onFocus = { focusedItem ->
                            lastFocusedIndex.intValue = index
                            focusMemoryManager?.saveFocus(rowId, index.toString())
                            currentOnCollectionFocused?.invoke(rowId, focusedItem)
                        },
                        modifier = Modifier.focusProperties {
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
                        }
                    )
                }
            }
        }
    }
}
