package com.example.peak.ui.search

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.peak.domain.model.Movie
import com.example.peak.ui.components.sidebar.Sidebar
import com.example.peak.ui.components.sidebar.SidebarItemType
import com.example.peak.ui.image.PeakImageLoader
import com.example.peak.ui.screens.home.HomeConstants
import com.example.peak.ui.screens.movies.components.MOVIES_FOCUSED_BORDER
import com.example.peak.ui.screens.movies.components.MOVIES_FOCUSED_CYAN
import com.example.peak.ui.screens.movies.components.MOVIES_SELECT_KEY_CODES
import com.example.peak.ui.screens.movies.components.MOVIES_UNFOCUSED_BORDER
import com.example.peak.ui.screens.movies.components.moviesCardFocusChrome
import kotlinx.coroutines.launch

private val HUB_BG_COLOR = Color(0xFF040B16)
private val HUB_PILL_SHAPE = RoundedCornerShape(6.dp)
private val HUB_POSTER_SHAPE = RoundedCornerShape(12.dp)
private val HUB_INNER_START_PADDING = 16.dp
private val HUB_END_PADDING = 48.dp
private val HUB_GRID_SPACING = 20.dp
private val HUB_BACKDROP_HEIGHT = 380.dp

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DiscoveryResultsScreen(
    viewModel: DiscoveryResultsViewModel,
    onSidebarItemSelected: (SidebarItemType) -> Unit,
    onItemClick: (Movie) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    val context = LocalContext.current
    val density = LocalDensity.current
    val imageLoader = remember(context) { PeakImageLoader.getInstance(context) }

    val navFocusRequester = remember { FocusRequester() }
    val gridFocusRequester = remember { FocusRequester() }

    var isInitialFocusRequested by remember(uiState.title) { mutableStateOf(false) }

    LaunchedEffect(uiState.isLoading, uiState.results) {
        if (!uiState.isLoading && uiState.results.isNotEmpty() && !isInitialFocusRequested) {
            runCatching {
                gridFocusRequester.requestFocus()
                isInitialFocusRequested = true
            }
        }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val backdropWidthPx = remember(density, screenWidthDp) {
        with(density) { screenWidthDp.roundToPx() }.coerceAtLeast(1)
    }
    val backdropHeightPx = remember(density) {
        with(density) { HUB_BACKDROP_HEIGHT.roundToPx() }.coerceAtLeast(1)
    }

    val cardWidthDp = remember(screenWidthDp) {
        val gridWidth = (screenWidthDp - HomeConstants.HOME_SIDEBAR_WIDTH - HUB_INNER_START_PADDING - HUB_END_PADDING - (HUB_GRID_SPACING * 4))
            .coerceAtLeast(120.dp)
        gridWidth / 5f
    }
    val cardWidthPx = remember(density, cardWidthDp) {
        with(density) { cardWidthDp.roundToPx() }.coerceAtLeast(1)
    }
    val cardHeightPx = remember(cardWidthPx) {
        ((cardWidthPx * 3f) / 2f).toInt().coerceAtLeast(1)
    }

    val backdropUrl = uiState.backdropUrl?.takeIf { it.isNotBlank() }
        ?: uiState.focusedMovie?.backdropUrl?.takeIf { it.isNotBlank() }

    val backdropRequest = remember(backdropUrl, backdropWidthPx, backdropHeightPx) {
        if (backdropUrl.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(backdropUrl)
                .memoryCacheKey("hub_backdrop_${backdropUrl.hashCode()}_${backdropWidthPx}x${backdropHeightPx}")
                .diskCacheKey(backdropUrl)
                .size(backdropWidthPx, backdropHeightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    val metadataLine = remember(uiState.results) {
        buildCollectionMetadataLine(uiState.results)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(HUB_BG_COLOR)
    ) {
        // LAYER 0 — FULL-BLEED TOP AMBIENT BACKDROP WITH LAYERED SCRIMS
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(HUB_BACKDROP_HEIGHT)
                .align(Alignment.TopCenter)
                .zIndex(0f)
        ) {
            if (backdropRequest != null) {
                AsyncImage(
                    model = backdropRequest,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Vertical + left-edge dark gradient scrims fading seamlessly into #040B16
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val verticalScrim = Brush.verticalGradient(
                            0.0f to HUB_BG_COLOR.copy(alpha = 0.35f),
                            0.48f to HUB_BG_COLOR.copy(alpha = 0.78f),
                            0.88f to HUB_BG_COLOR.copy(alpha = 0.96f),
                            1.0f to HUB_BG_COLOR,
                            startY = 0f,
                            endY = size.height
                        )
                        val leftScrim = Brush.horizontalGradient(
                            0.0f to HUB_BG_COLOR.copy(alpha = 0.95f),
                            0.35f to HUB_BG_COLOR.copy(alpha = 0.70f),
                            0.72f to HUB_BG_COLOR.copy(alpha = 0.20f),
                            1.0f to Color.Transparent,
                            startX = 0f,
                            endX = size.width
                        )
                        onDrawBehind {
                            drawRect(brush = verticalScrim)
                            drawRect(brush = leftScrim)
                        }
                    }
            )
        }

        // LAYER 1 — EDITORIAL HERO HEADER + POSTER GRID
        Column(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2f)
                .padding(
                    start = HomeConstants.HOME_SIDEBAR_WIDTH + HUB_INNER_START_PADDING,
                    end = HUB_END_PADDING
                )
        ) {
            // Editorial Hero Header
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .padding(top = 36.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(Color(0xB3040B16), HUB_PILL_SHAPE)
                        .border(1.dp, Color(0x33FFFFFF), HUB_PILL_SHAPE)
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = uiState.categoryPill,
                        color = MOVIES_FOCUSED_CYAN,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.1.sp,
                        maxLines = 1
                    )
                }

                Text(
                    text = uiState.title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 32.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (metadataLine.isNotEmpty()) {
                    Text(
                        text = metadataLine,
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                val overviewText = uiState.overview
                if (!overviewText.isNullOrBlank()) {
                    Text(
                        text = overviewText,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Content Grid / States
            if (uiState.isLoading && uiState.results.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Loading...",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            } else if (uiState.results.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = uiState.error ?: "No results found.",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            } else {
                val gridState = rememberLazyGridState()
                val itemRequesters = remember(uiState.title) { mutableMapOf<Int, FocusRequester>() }
                val lastFocusedIndex = remember(uiState.title) { mutableIntStateOf(-1) }

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(5),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(HUB_GRID_SPACING),
                    verticalArrangement = Arrangement.spacedBy(HUB_GRID_SPACING),
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(gridFocusRequester)
                        .focusGroup()
                        .let { baseModifier ->
                            @Suppress("DEPRECATION")
                            baseModifier.focusRestorer {
                                val preferredIndex = lastFocusedIndex.intValue
                                val visibleIndices = gridState.layoutInfo.visibleItemsInfo
                                    .map { it.index }
                                    .filter { it in uiState.results.indices }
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
                        }
                ) {
                    itemsIndexed(
                        items = uiState.results,
                        key = { _, movie -> "${movie.mediaType.name}_${movie.movieId}" }
                    ) { index, movie ->
                        val cardRequester = remember(uiState.title, index) {
                            FocusRequester().also { itemRequesters[index] = it }
                        }

                        DiscoveryPosterCard(
                            movie = movie,
                            imageLoader = imageLoader,
                            widthPx = cardWidthPx,
                            heightPx = cardHeightPx,
                            onFocus = { focusedMovie ->
                                lastFocusedIndex.intValue = index
                                viewModel.onItemFocused(focusedMovie)
                            },
                            onClick = onItemClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .focusRequester(cardRequester)
                                .focusProperties {
                                    if (index % 5 == 0) {
                                        left = navFocusRequester
                                    }
                                }
                        )
                    }
                }
            }
        }

        // LAYER 2 — SIDEBAR NAVIGATION HUD
        Sidebar(
            selectedItem = SidebarItemType.SEARCH,
            onItemSelected = onSidebarItemSelected,
            onMoveRight = { gridFocusRequester.requestFocus() },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(4f)
                .focusRequester(navFocusRequester)
                .focusProperties {
                    right = gridFocusRequester
                }
        )
    }
}

@Composable
private fun DiscoveryPosterCard(
    movie: Movie,
    imageLoader: coil.ImageLoader,
    widthPx: Int,
    heightPx: Int,
    onFocus: (Movie) -> Unit,
    onClick: (Movie) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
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
        label = "DiscoveryPosterScale"
    )
    val zIndexState = animateFloatAsState(
        targetValue = if (isFocused) 0.5f else 0f,
        label = "DiscoveryPosterZIndex"
    )

    val density = LocalDensity.current
    val glowBlurRadiusPx = remember(density) { with(density) { 16.dp.toPx() } }
    val showGlow = isFocused && !isPressed && glowBlurRadiusPx > 0f
    val borderStroke = if (isFocused || isPressed) MOVIES_FOCUSED_BORDER else MOVIES_UNFOCUSED_BORDER

    val posterKey = remember(movie.movieId, movie.mediaType) {
        "${movie.mediaType.name}_${movie.movieId}"
    }
    val posterRequest = remember(movie.movieId, movie.mediaType, movie.imageUrl, widthPx, heightPx) {
        if (movie.imageUrl.isBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(movie.imageUrl)
                .memoryCacheKey("${posterKey}_hub_${widthPx}x${heightPx}")
                .diskCacheKey(posterKey)
                .size(widthPx, heightPx)
                .crossfade(false)
                .allowHardware(true)
                .build()
        }
    }

    val metaBadge = remember(movie.year, movie.rating) {
        val yearPart = movie.year.takeIf { it.isNotBlank() }
        val ratingVal = movie.rating.toDoubleOrNull()?.takeIf { it > 0.0 }
        val ratingPart = ratingVal?.let { "\u2605 ${movie.rating}" }
        listOfNotNull(yearPart, ratingPart).joinToString(" \u2022 ")
    }

    Box(
        modifier = modifier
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
                shape = HUB_POSTER_SHAPE,
                glowBlurRadiusPx = glowBlurRadiusPx,
                showGlow = showGlow,
                borderStroke = borderStroke
            )
            .background(Color(0xFF0A1424), HUB_POSTER_SHAPE)
            .graphicsLayer {
                shape = HUB_POSTER_SHAPE
                clip = true
            }
    ) {
        if (posterRequest != null) {
            AsyncImage(
                model = posterRequest,
                imageLoader = imageLoader,
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = movie.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (metaBadge.isNotEmpty()) {
            Spacer(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.34f)
                    .drawWithCache {
                        val bottomScrim = Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.45f to HUB_BG_COLOR.copy(alpha = 0.72f),
                            1.0f to HUB_BG_COLOR.copy(alpha = 0.94f),
                            startY = 0f,
                            endY = size.height
                        )
                        onDrawBehind {
                            drawRect(brush = bottomScrim)
                        }
                    }
            )

            Text(
                text = metaBadge,
                color = if (isFocused) MOVIES_FOCUSED_CYAN else Color.White.copy(alpha = 0.85f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

private fun buildCollectionMetadataLine(movies: List<Movie>): String {
    if (movies.isEmpty()) return ""
    val countLabel = if (movies.size == 1) "1 Film" else "${movies.size} Films"
    val years = movies.mapNotNull { it.year.trim().toIntOrNull() }.filter { it > 1800 }
    if (years.isEmpty()) return countLabel
    val minYear = years.min()
    val maxYear = years.max()
    val span = if (minYear == maxYear) "$minYear" else "$minYear\u2013$maxYear"
    return "$countLabel \u2022 $span"
}
