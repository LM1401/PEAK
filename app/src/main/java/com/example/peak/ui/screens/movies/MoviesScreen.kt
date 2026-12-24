package com.example.peak.ui.screens.movies

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.PeakDependencyProvider
import com.example.peak.data.watchlist.WatchlistStorage
import com.example.peak.domain.model.Movie
import com.example.peak.domain.model.ScreenStyle
import com.example.peak.ui.components.HomeStyleBrowseScreen
import com.example.peak.ui.components.sidebar.Sidebar
import com.example.peak.ui.components.sidebar.SidebarItemType
import com.example.peak.ui.focus.rememberFocusMemoryManager
import com.example.peak.ui.screens.home.HomeConstants
import com.example.peak.ui.screens.movies.components.CuratedSpotlightRow
import com.example.peak.ui.screens.movies.components.DoubleFeatureRow
import com.example.peak.ui.screens.movies.components.FranchiseCollectionRow
import com.example.peak.ui.screens.movies.components.MovieLandscapeRow
import com.example.peak.ui.screens.movies.components.StudioMoodHubRow
import com.example.peak.ui.screens.movies.components.TheatricalPosterRow
import com.example.peak.ui.screens.movies.components.Top10Row
import kotlinx.coroutines.launch

private val MOVIES_BG_COLOR = Color(0xFF040B16)
private val MOVIES_INNER_START_PADDING = 16.dp

/**
 * Movies Screen powered by a true recycling heterogeneous LazyColumn.
 * Uses vertical BringIntoViewSpec top-pivot anchoring, native Compose focus restoration,
 * a scrollable rotating Hero Spotlight Card at Item 0, and flattened fixed-height rows.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun MoviesScreen(
    viewModel: MoviesViewModel,
    onSidebarItemSelected: (SidebarItemType) -> Unit,
    onMovieClick: (Movie) -> Unit,
    onDiscoveryClick: (DiscoveryFilter) -> Unit = {}
) {
    val context = LocalContext.current
    val settingsRepository = remember(context) { PeakDependencyProvider.getSettingsRepository(context) }
    val screenStyle by settingsRepository.movieScreenStyle.collectAsState()

    val uiState by viewModel.uiState.collectAsState()
    val rows by viewModel.rows.collectAsState()
    val loading by viewModel.loading.collectAsState()

    if (screenStyle == ScreenStyle.HOME_STYLE) {
        val homeStyleRows = remember(rows, uiState.editorialRows) {
            (rows + uiState.editorialRows).filter { it.movies.isNotEmpty() }
        }
        HomeStyleBrowseScreen(
            selectedSidebarItem = SidebarItemType.MOVIES,
            rows = homeStyleRows,
            loading = loading,
            focusStateFlow = viewModel.focusState,
            emptyTitle = "No movies found.",
            emptySubtitle = "Try again later or check your network connection.",
            onSidebarItemSelected = onSidebarItemSelected,
            onMovieFocused = viewModel::onMovieFocused,
            onMovieSelected = viewModel::onMovieSelected,
            onMovieClick = onMovieClick
        )
        return
    }

    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val watchlistRepository = remember(context) { PeakDependencyProvider.getWatchlistRepository(context) }
    val watchlists by watchlistRepository.watchlists.collectAsState()

    // Focus Requesters & Memory Infrastructure
    val contentFocusRequester = remember { FocusRequester() }
    val navFocusRequester = remember { FocusRequester() }
    val playButtonFocusRequester = remember { FocusRequester() }
    val watchlistFocusRequester = remember { FocusRequester() }
    val focusMemoryManager = rememberFocusMemoryManager()

    // Focus Restoration & Initial Focus Logic
    val lifecycleOwner = LocalLifecycleOwner.current
    var isInitialFocusRequested by rememberSaveable { mutableStateOf(false) }
    var hasTransferredFocusToPlay by rememberSaveable { mutableStateOf(false) }
    var hasUserNavigated by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !isInitialFocusRequested) {
                runCatching { contentFocusRequester.requestFocus() }
                isInitialFocusRequested = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val activeHeroMovie = uiState.heroState.currentMovie
    val isHeroInWatchlist = remember(watchlists, activeHeroMovie) {
        val movie = activeHeroMovie ?: return@remember false
        val defaultList = watchlists.firstOrNull { it.isDefault } ?: watchlists.firstOrNull()
        defaultList?.items?.any { it.movieId == movie.movieId && it.mediaType == movie.mediaType } == true
    }

    // Deferred focus transfer to Hero Play button ONCE activeHeroMovie arrives
    LaunchedEffect(activeHeroMovie) {
        if (activeHeroMovie != null && !hasTransferredFocusToPlay && !hasUserNavigated) {
            runCatching {
                playButtonFocusRequester.requestFocus()
                hasTransferredFocusToPlay = true
            }
        }
    }

    // Heterogeneous LazyColumn state with nested row prefetching
    val nestedPrefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 2) }
    val columnListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)

    val isBillboardVisible by remember(columnListState) {
        derivedStateOf { columnListState.firstVisibleItemIndex == 0 }
    }

    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val verticalBringIntoViewSpec = remember(density, defaultBringIntoViewSpec, columnListState) {
        val topInsetPx = with(density) { 85.dp.toPx() }
        val heroButtonThresholdPx = with(density) { 64.dp.toPx() }
        val heroButtonReturnAnchorPx = with(density) { 230.dp.toPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> =
                defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                // Hero action buttons (~40.dp tall) sit near the bottom of the 270.dp Hero card.
                // Keep Item 0 cleanly anchored at scroll 0 so the billboard is never half-clipped.
                if (size < heroButtonThresholdPx) {
                    return if (columnListState.firstVisibleItemIndex == 0) {
                        -columnListState.firstVisibleItemScrollOffset.toFloat()
                    } else {
                        offset - heroButtonReturnAnchorPx
                    }
                }
                val distance = offset - topInsetPx
                if (kotlin.math.abs(distance) < 1f) return 0f
                if (distance < 0f && !columnListState.canScrollBackward) return 0f
                return distance
            }
        }
    }

    val rowsById = remember(rows) { rows.associateBy { it.id } }
    val nowPlayingMovies = remember(rowsById) {
        rowsById["movies_now_playing"]?.movies.orEmpty()
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val landscapeEndPadding = remember(screenWidthDp) {
        (screenWidthDp - HomeConstants.HOME_SIDEBAR_WIDTH - MoviesConstants.LANDSCAPE_CARD_WIDTH - MOVIES_INNER_START_PADDING)
            .coerceAtLeast(MoviesConstants.CONTENT_END_PADDING)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MOVIES_BG_COLOR)
    ) {
        // CONTENT VIEWPORT (Starts to the right of collapsed Sidebar and clips horizontally scrolled cards)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2f)
                .padding(start = HomeConstants.HOME_SIDEBAR_WIDTH)
                .clipToBounds()
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
                LazyColumn(
                    state = columnListState,
                    contentPadding = PaddingValues(bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(contentFocusRequester)
                        .focusGroup()
                        .let { baseModifier ->
                            @Suppress("DEPRECATION")
                            baseModifier.focusRestorer {
                                if (columnListState.firstVisibleItemIndex == 0 && activeHeroMovie != null) {
                                    playButtonFocusRequester
                                } else {
                                    FocusRequester.Default
                                }
                            }
                        }
                ) {
                // ITEM 0: SCROLLABLE ROTATING HERO SPOTLIGHT BILLBOARD
                item(key = "movies_hero", contentType = "hero") {
                    MoviesHeroSection(
                        heroState = uiState.heroState,
                        isInWatchlist = isHeroInWatchlist,
                        isBillboardVisible = isBillboardVisible,
                        onPlayClick = { movie ->
                            if (movie != null) {
                                onMovieClick(movie)
                            }
                        },
                        onWatchlistClick = { movie ->
                            if (movie != null) {
                                coroutineScope.launch {
                                    val defaultListId = watchlists.firstOrNull { it.isDefault }?.id
                                        ?: WatchlistStorage.DEFAULT_WATCHLIST_ID
                                    if (watchlistRepository.isTitleInWatchlist(defaultListId, movie.movieId, movie.mediaType)) {
                                        watchlistRepository.removeTitleFromWatchlist(defaultListId, movie.movieId, movie.mediaType)
                                    } else {
                                        watchlistRepository.addTitleToWatchlist(defaultListId, movie)
                                    }
                                }
                            }
                        },
                        onSelectHeroIndex = { index ->
                            viewModel.selectHeroIndex(index)
                        },
                        playButtonFocusRequester = playButtonFocusRequester,
                        watchlistFocusRequester = watchlistFocusRequester,
                        navFocusRequester = navFocusRequester,
                        modifier = Modifier.padding(
                            start = MOVIES_INNER_START_PADDING,
                            top = 28.dp,
                            end = MoviesConstants.CONTENT_END_PADDING,
                            bottom = 4.dp
                        )
                    )
                }

                // 2. TOP 10 IN THE UK TODAY (Concept 4 16:9)
                if (uiState.top10State.items.isNotEmpty()) {
                    item(key = "movies_top10", contentType = "top10") {
                        Top10Row(
                            top10State = uiState.top10State,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            rowId = "movies_top10",
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 3. IN CINEMAS NOW (2:3 Theatrical Posters)
                if (nowPlayingMovies.isNotEmpty()) {
                    item(key = "movies_now_playing", contentType = "theatrical_posters") {
                        TheatricalPosterRow(
                            rowId = "movies_now_playing",
                            title = "In Cinemas Now",
                            movies = nowPlayingMovies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 4. TRENDING MOVIES (16:9 stills)
                val trendingItems = uiState.trendingState.items
                if (trendingItems.isNotEmpty()) {
                    item(key = "movies_trending", contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = "movies_trending",
                            title = "Trending Movies",
                            movies = trendingItems,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 5. COLLECTIONS & FRANCHISES (Layered franchise cards)
                if (uiState.franchiseCollections.isNotEmpty()) {
                    item(key = "movies_franchises", contentType = "franchises") {
                        FranchiseCollectionRow(
                            collections = uiState.franchiseCollections,
                            onCollectionClick = { collection ->
                                onDiscoveryClick(
                                    DiscoveryFilter(
                                        title = collection.title,
                                        collectionId = collection.collectionId
                                    )
                                )
                            },
                            rowId = "movies_franchises",
                            onCollectionFocused = { _, _ ->
                                hasUserNavigated = true
                            },
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 6. CRITICALLY ACCLAIMED (16:9 stills)
                val topRatedRow = rowsById["movies_top_rated"]
                if (topRatedRow != null && topRatedRow.movies.isNotEmpty()) {
                    item(key = "movies_top_rated", contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = "movies_top_rated",
                            title = "Critically Acclaimed",
                            movies = topRatedRow.movies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 7. STUDIO & MOOD HUBS (Compact dark-glass tiles)
                if (uiState.studioMoodHubs.isNotEmpty()) {
                    item(key = "movies_studio_mood_hubs", contentType = "studio_mood_hubs") {
                        StudioMoodHubRow(
                            hubs = uiState.studioMoodHubs,
                            onHubClick = { hub ->
                                onDiscoveryClick(
                                    DiscoveryFilter(
                                        title = hub.title,
                                        genreIds = hub.genreIds,
                                        directorId = hub.directorId,
                                        companyId = hub.companyId,
                                        maxRuntime = hub.maxRuntime
                                    )
                                )
                            },
                            rowId = "movies_studio_mood_hubs",
                            onHubFocused = { _, _ ->
                                hasUserNavigated = true
                            },
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 8. ACTION & ADVENTURE (16:9 stills)
                rowsById["movies_action"]?.takeIf { it.movies.isNotEmpty() }?.let { row ->
                    item(key = row.id, contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = row.id,
                            title = row.title,
                            movies = row.movies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 9. SCI-FI & CYBERPUNK (16:9 stills)
                rowsById["movies_scifi"]?.takeIf { it.movies.isNotEmpty() }?.let { row ->
                    item(key = row.id, contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = row.id,
                            title = row.title,
                            movies = row.movies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 10. DOUBLE FEATURES (True duologies & double bills)
                if (uiState.doubleFeatures.isNotEmpty()) {
                    item(key = "movies_double_features", contentType = "double_features") {
                        DoubleFeatureRow(
                            doubleFeatures = uiState.doubleFeatures,
                            onDoubleFeatureClick = { item ->
                                onDiscoveryClick(
                                    DiscoveryFilter(
                                        title = item.headline,
                                        movieIds = "${item.firstMovie.movieId},${item.secondMovie.movieId}"
                                    )
                                )
                            },
                            rowId = "movies_double_features",
                            onDoubleFeatureFocused = { _, _ ->
                                hasUserNavigated = true
                            },
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 11. CRIME & THRILLERS (16:9 stills)
                rowsById["movies_crime_thrillers"]?.takeIf { it.movies.isNotEmpty() }?.let { row ->
                    item(key = row.id, contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = row.id,
                            title = row.title,
                            movies = row.movies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 12. HORROR & SUPERNATURAL (16:9 stills)
                rowsById["movies_horror"]?.takeIf { it.movies.isNotEmpty() }?.let { row ->
                    item(key = row.id, contentType = "landscape_row") {
                        MovieLandscapeRow(
                            rowId = row.id,
                            title = row.title,
                            movies = row.movies,
                            onMovieFocused = { rowId, movie ->
                                hasUserNavigated = true
                                viewModel.onMovieFocused(rowId, movie)
                            },
                            onMovieSelected = viewModel::onMovieSelected,
                            onMovieClick = onMovieClick,
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            onPrefetchLogos = viewModel::prefetchLogos,
                            startPadding = MOVIES_INNER_START_PADDING,
                            endPadding = landscapeEndPadding,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 13. DIRECTOR & CURATED SPOTLIGHTS (21:9 editorial cards)
                if (uiState.curatedSpotlights.isNotEmpty()) {
                    item(key = "movies_curated_spotlights", contentType = "curated_spotlights") {
                        CuratedSpotlightRow(
                            spotlights = uiState.curatedSpotlights,
                            onSpotlightClick = { spotlight ->
                                onDiscoveryClick(
                                    DiscoveryFilter(
                                        title = spotlight.title,
                                        genreIds = spotlight.genreIds,
                                        directorId = spotlight.directorId,
                                        companyId = spotlight.companyId,
                                        maxRuntime = spotlight.maxRuntime
                                    )
                                )
                            },
                            rowId = "movies_curated_spotlights",
                            onSpotlightFocused = { _, _ ->
                                hasUserNavigated = true
                            },
                            navFocusRequester = navFocusRequester,
                            focusMemoryManager = focusMemoryManager,
                            startPadding = MOVIES_INNER_START_PADDING,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 14–17. COMEDY, ANIMATION & FAMILY, DRAMA, WAR & HISTORY (16:9 stills)
                listOf(
                    "movies_comedy",
                    "movies_animation",
                    "movies_drama",
                    "movies_war_history"
                ).forEach { genreRowId ->
                    rowsById[genreRowId]?.takeIf { it.movies.isNotEmpty() }?.let { row ->
                        item(key = row.id, contentType = "landscape_row") {
                            MovieLandscapeRow(
                                rowId = row.id,
                                title = row.title,
                                movies = row.movies,
                                onMovieFocused = { rowId, movie ->
                                    hasUserNavigated = true
                                    viewModel.onMovieFocused(rowId, movie)
                                },
                                onMovieSelected = viewModel::onMovieSelected,
                                onMovieClick = onMovieClick,
                                navFocusRequester = navFocusRequester,
                                focusMemoryManager = focusMemoryManager,
                                onPrefetchLogos = viewModel::prefetchLogos,
                                startPadding = MOVIES_INNER_START_PADDING,
                                endPadding = landscapeEndPadding,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 18–20. DAILY ROTATING EDITORIAL & ERA ROWS (16:9 stills)
                items(
                    items = uiState.editorialRows,
                    key = { it.id },
                    contentType = { "landscape_row" }
                ) { row ->
                    MovieLandscapeRow(
                        rowId = row.id,
                        title = row.title,
                        movies = row.movies,
                        onMovieFocused = { rowId, movie ->
                            hasUserNavigated = true
                            viewModel.onMovieFocused(rowId, movie)
                        },
                        onMovieSelected = viewModel::onMovieSelected,
                        onMovieClick = onMovieClick,
                        navFocusRequester = navFocusRequester,
                        focusMemoryManager = focusMemoryManager,
                        onPrefetchLogos = viewModel::prefetchLogos,
                        startPadding = MOVIES_INNER_START_PADDING,
                        endPadding = landscapeEndPadding,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!loading && rows.isEmpty() && uiState.heroState.featuredMovies.isEmpty()) {
                    item(key = "movies_empty", contentType = "empty") {
                        EmptyMoviesPlaceholder()
                    }
                }
            }
        }
        }

        // SIDEBAR NAVIGATION HUD OVERLAY
        Sidebar(
            selectedItem = SidebarItemType.MOVIES,
            onItemSelected = onSidebarItemSelected,
            onMoveRight = { contentFocusRequester.requestFocus() },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(4f)
                .focusRequester(navFocusRequester)
                .focusProperties {
                    right = contentFocusRequester
                }
        )

        // LOADING OVERLAY
        if (loading && rows.isEmpty() && uiState.heroState.featuredMovies.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
                    .background(MOVIES_BG_COLOR),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Loading PEAK...",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.headlineMedium
                )
            }
        }
    }
}

@Composable
fun EmptyMoviesPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(400.dp)
            .padding(horizontal = MOVIES_INNER_START_PADDING),
        contentAlignment = Alignment.CenterStart
    ) {
        Column {
            Text(
                text = "No movies found.",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Try again later or check back for new additions.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
        }
    }
}
