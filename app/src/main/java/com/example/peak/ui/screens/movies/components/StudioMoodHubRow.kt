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
import androidx.compose.ui.layout.layout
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
import com.example.peak.ui.focus.FocusMemoryManager
import com.example.peak.ui.screens.movies.MoviesConstants
import com.example.peak.ui.screens.movies.StudioMoodHubItem
import kotlinx.coroutines.launch

private val STUDIO_HUB_SHAPE = RoundedCornerShape(MoviesConstants.STUDIO_HUB_CORNER_RADIUS)
private val STUDIO_HUB_BASE_BG = Color(0xFF0A1424)

/**
 * Compact dark-glass Studio & Mood Hubs Carousel (156.dp x 76.dp tiles).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun StudioMoodHubRow(
    hubs: List<StudioMoodHubItem>,
    onHubClick: (StudioMoodHubItem) -> Unit,
    modifier: Modifier = Modifier,
    rowId: String = "movies_studio_mood_hubs",
    onHubFocused: ((String, StudioMoodHubItem) -> Unit)? = null,
    navFocusRequester: FocusRequester? = null,
    focusMemoryManager: FocusMemoryManager? = null,
    startPadding: Dp = MoviesConstants.CONTENT_START_PADDING,
    endPadding: Dp? = null
) {
    if (hubs.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val itemRequesters = remember(rowId) { mutableMapOf<Int, FocusRequester>() }
    val firstItemRequester = remember(rowId) {
        FocusRequester().also { itemRequesters[0] = it }
    }
    val lastFocusedIndex = remember(rowId) { mutableIntStateOf(-1) }

    val currentOnHubClick by rememberUpdatedState(onHubClick)
    val currentOnHubFocused by rememberUpdatedState(onHubFocused)

    val horizontalBringIntoViewSpec = rememberMoviesRowBringIntoViewSpec(startPadding)
    val resolvedEndPadding = endPadding ?: rememberMoviesRowEndPadding(
        cardWidth = MoviesConstants.STUDIO_HUB_WIDTH,
        startPadding = startPadding
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
    ) {
        Text(
            text = "Studio & Mood Hubs",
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
                                .filter { it in hubs.indices }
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
                    items = hubs,
                    key = { _, item -> item.id },
                    contentType = { _, _ -> "studio_mood_hub_card" }
                ) { index, hubItem ->
                    val cardRequester = if (index == 0) {
                        firstItemRequester
                    } else {
                        remember(rowId, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }
                    }

                    StudioMoodHubCard(
                        item = hubItem,
                        focusRequester = cardRequester,
                        modifier = Modifier
                            .dpadRightWrapAround(
                                isLastItem = index == hubs.lastIndex && hubs.size > 1,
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
                            currentOnHubFocused?.invoke(rowId, focusedItem)
                        },
                        onClick = { clickedItem ->
                            currentOnHubClick(clickedItem)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Compact dark-glass Studio & Mood Hub Tile (156.dp x 76.dp) with cached gradient
 * wash, crisp 1.dp unfocused border, and #00D2FF cyan focus ring/glow.
 */
@Composable
fun StudioMoodHubCard(
    item: StudioMoodHubItem,
    onFocus: (StudioMoodHubItem) -> Unit,
    onClick: (StudioMoodHubItem) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() }
) {
    val currentItem by rememberUpdatedState(item)
    val currentOnFocus by rememberUpdatedState(onFocus)
    val currentOnClick by rememberUpdatedState(onClick)

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val coroutineScope = rememberCoroutineScope()
    val pressInteraction = remember { PressInteraction.Press(Offset.Zero) }

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.05f else 1.0f,
        label = "StudioMoodHubScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "StudioMoodHubZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER
    val accentColor = remember(item.accentHex) { Color(item.accentHex) }

    Box(
        modifier = modifier
            .width(MoviesConstants.STUDIO_HUB_WIDTH)
            .height(MoviesConstants.STUDIO_HUB_HEIGHT)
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
                shape = STUDIO_HUB_SHAPE,
                glowBlurRadiusPx = glowBlurRadiusPx,
                showGlow = showGlow,
                borderStroke = borderStroke
            )
            .background(STUDIO_HUB_BASE_BG, STUDIO_HUB_SHAPE)
            .graphicsLayer {
                shape = STUDIO_HUB_SHAPE
                clip = true
            }
    ) {
        // Cached dark-glass diagonal wash
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val glassGradient = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF0E1B2F),
                            STUDIO_HUB_BASE_BG,
                            accentColor.copy(alpha = 0.22f)
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                    onDrawBehind {
                        drawRect(brush = glassGradient)
                    }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = item.tag,
                color = if (isFocused) MOVIES_FOCUSED_CYAN else accentColor.copy(alpha = 0.9f),
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.2.sp,
                maxLines = 1
            )

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
