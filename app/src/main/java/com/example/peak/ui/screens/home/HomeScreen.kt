package com.example.peak.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.example.peak.ui.screens.home.HomeConstants
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.peak.domain.model.FocusState
import com.example.peak.domain.model.Movie
import com.example.peak.ui.components.HomeBaseLayout
import com.example.peak.ui.components.MovieRow
import com.example.peak.ui.focus.rememberFocusMemoryManager
import com.example.peak.ui.focus.rememberTvCameraState
import com.example.peak.ui.focus.tvCameraWorld
import com.example.peak.ui.focus.onRowPositioned

import com.example.peak.trailer.HeroTrailerPresentationSpec
import com.example.peak.trailer.HeroTrailerStyle
import com.example.peak.trailer.HomeHeroTrailerLayer
import com.example.peak.ui.components.sidebar.SidebarItemType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * HomeScreen.
 * REFACTORED: Deterministic Slot Viewport.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onSidebarItemSelected: (SidebarItemType) -> Unit,
    onMovieClick: (Movie) -> Unit
) {
    val focusStateFlow = viewModel.focusState
    val rows by viewModel.rows.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val continueWatchingProgress by viewModel.continueWatchingProgress.collectAsState()

    // Collect ONLY the row ID at the top level to minimize recompositions 
    // when focus moves between movies in the SAME row.
    val focusRowId by remember { focusStateFlow.map { it?.rowId }.distinctUntilChanged() }.collectAsState(null)

    val context = LocalContext.current
    val focusManager = rememberFocusMemoryManager()
    val focusRegistry = com.example.peak.ui.focus.rememberMovieRowFocusManager()
    val contentFocusRequester = remember { FocusRequester() }
    val navFocusRequester = remember { FocusRequester() }

    // TV CAMERA SYSTEM: Restored vertical slot responsibility
    val cameraState = rememberTvCameraState()

    // FOCUS RESTORATION LOGIC
    val lifecycleOwner = LocalLifecycleOwner.current
    var isInitialFocusRequested by rememberSaveable { mutableStateOf(false) }
    var restorationTarget by remember { mutableStateOf<FocusState?>(null) }
    var startupFocusTarget by remember { mutableStateOf<FocusState?>(null) }
    var hasUserMovedFocus by rememberSaveable { mutableStateOf(false) }

    val heroTrailerState by viewModel.heroTrailerState.collectAsState()
    val heroTrailerStyle by viewModel.heroTrailerStyle.collectAsState()
    var isSidebarExpanded by remember { mutableStateOf(false) }
    val isScrolling by remember(cameraState) { derivedStateOf { cameraState.isScrolling } }
    var isScreenResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var settledMovieId by remember { mutableStateOf<String?>(null) }
    var endedOrFailedMovieId by remember { mutableStateOf<String?>(null) }
    var isTrailerVisible by remember { mutableStateOf(false) }
    var interactionResetCounter by remember { mutableIntStateOf(0) }

    val currentRows by rememberUpdatedState(rows)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)

    val stableOnMovieFocused: (String, String, com.example.peak.domain.model.MediaType) -> Unit = remember(viewModel) {
        { rowId, movieId, mediaType ->
            viewModel.onMovieFocused(rowId, movieId, mediaType)
        }
    }

    val stableOnMovieSelected: (Movie) -> Unit = remember(viewModel) {
        { movie ->
            viewModel.onMovieSelected(movie)
        }
    }

    val stableOnMovieClick: (Movie) -> Unit = remember {
        { movie ->
            currentOnMovieClick(movie)
        }
    }

    val stableOnVerticalMove: (String, Int) -> Unit = remember(viewModel) {
        { targetRowId, targetIndex ->
            hasUserMovedFocus = true
            viewModel.onUserNavigate()
            val targetRow = currentRows.find { it.id == targetRowId }
            val targetMovie = targetRow?.movies?.getOrNull(targetIndex) ?: targetRow?.movies?.lastOrNull()
            if (targetMovie != null) {
                restorationTarget = FocusState(targetRowId, targetMovie.movieId, targetMovie.mediaType, targetMovie)
            }
        }
    }

    val stableOnHorizontalNavigate: () -> Unit = remember(viewModel) {
        {
            hasUserMovedFocus = true
            viewModel.onUserNavigate()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isScreenResumed = true
                    if (isInitialFocusRequested) {
                        val currentFocus = focusStateFlow.value
                        if (currentFocus != null) {
                            restorationTarget = currentFocus
                        }
                    } else {
                        isInitialFocusRequested = true
                        if (rows.isNotEmpty()) {
                            try { contentFocusRequester.requestFocus() } catch (_: Exception) {}
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isScreenResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Handle initial focus when rows are loaded asynchronously
    LaunchedEffect(rows.isNotEmpty()) {
        if (rows.isNotEmpty() && isInitialFocusRequested && !hasUserMovedFocus) {
            try { contentFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    // SYNC RESTORATION -> CAMERA SNAP
    LaunchedEffect(restorationTarget, rows) {
        restorationTarget?.let { target ->
            val index = rows.indexOfFirst { it.id == target.rowId }
            if (index != -1 && !hasUserMovedFocus) {
                cameraState.snapToRow(index)
            }
        }
    }

    // SYNC FOCUS -> CAMERA SLOT
    val focusRowIndex = remember(focusRowId, rows) {
        rows.indexOfFirst { it.id == focusRowId }
    }

    // AUTO-FOLLOW FOCUS: If the user hasn't manually moved focus, follow the ViewModel's state.
    // This ensures focus moves to 'Continue Watching' if it arrives after 'Trending' during startup.
    LaunchedEffect(focusStateFlow) {
        focusStateFlow.collectLatest { focusState ->
            if (!hasUserMovedFocus && focusState != null) {
                startupFocusTarget = focusState
            }
        }
    }

    LaunchedEffect(focusRowIndex) {
        if (focusRowIndex != -1) {
            cameraState.scrollToRow(focusRowIndex)
        }
    }

    val enrichedPreviewsFlow = viewModel.enrichedPreviews
    val resolvedFocusedMovieFlow = remember(focusStateFlow, enrichedPreviewsFlow) {
        combine(focusStateFlow, enrichedPreviewsFlow) { currentFocusState, enrichedPreviews ->
            val focusMovie = currentFocusState?.movie
            if (focusMovie != null) {
                val key = "${focusMovie.mediaType.name}_${focusMovie.movieId}"
                enrichedPreviews[key] ?: focusMovie
            } else {
                null
            }
        }.distinctUntilChanged()
    }
    val focusedMovieState = resolvedFocusedMovieFlow.collectAsState(initial = null)
    val focusedMovieProvider: @Composable () -> Movie? = remember(focusedMovieState) {
        { focusedMovieState.value }
    }

    val focusedMovie = focusedMovieState.value
    val focusedMovieId = focusedMovie?.movieId
    val focusedMediaType = focusedMovie?.mediaType

    LaunchedEffect(
        focusedMovieId,
        focusedMediaType,
        isSidebarExpanded,
        isScrolling,
        isScreenResumed,
        interactionResetCounter,
        heroTrailerStyle
    ) {
        settledMovieId = null
        endedOrFailedMovieId = null
        if (heroTrailerStyle == HeroTrailerStyle.OFF || focusedMovie == null) {
            viewModel.clearHeroTrailer()
            return@LaunchedEffect
        }
        if (!isScreenResumed || isSidebarExpanded || isScrolling) {
            return@LaunchedEffect
        }
        viewModel.requestHeroTrailer(focusedMovie)
        delay(2500L)
        settledMovieId = focusedMovie.movieId
    }

    val shouldPlayHeroTrailer =
        heroTrailerStyle != HeroTrailerStyle.OFF &&
            isScreenResumed &&
            !isSidebarExpanded &&
            !isScrolling &&
            settledMovieId != null &&
            settledMovieId == heroTrailerState.mediaId &&
            heroTrailerState.source != null &&
            endedOrFailedMovieId != settledMovieId

    val effectiveTrailerVisible = isTrailerVisible && shouldPlayHeroTrailer
    val isCinemaExpanded =
        heroTrailerStyle == HeroTrailerStyle.CINEMA_EXPAND && effectiveTrailerVisible

    BackHandler(enabled = isCinemaExpanded || !isSidebarExpanded) {
        settledMovieId = null
        interactionResetCounter++
        if (!isCinemaExpanded) {
            try {
                navFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    val targetPresentationSpec = remember(heroTrailerStyle, effectiveTrailerVisible) {
        HeroTrailerPresentationSpec.forState(
            style = heroTrailerStyle,
            isTrailerVisible = effectiveTrailerVisible
        )
    }

    val density = LocalDensity.current
    val backdropAlpha by animateFloatAsState(
        targetValue = targetPresentationSpec.backdropAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroBackdropAlpha"
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = targetPresentationSpec.scrimAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroScrimAlpha"
    )
    val rowsAlpha by animateFloatAsState(
        targetValue = targetPresentationSpec.rowsAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroRowsAlpha"
    )
    val rowsTranslationYPx by animateFloatAsState(
        targetValue = with(density) { targetPresentationSpec.rowsTranslationYDp.dp.toPx() },
        animationSpec = tween(durationMillis = 380),
        label = "heroRowsTranslationY"
    )
    val synopsisAlpha by animateFloatAsState(
        targetValue = targetPresentationSpec.synopsisAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroSynopsisAlpha"
    )
    val sidebarAlpha by animateFloatAsState(
        targetValue = if (isSidebarExpanded) 1f else targetPresentationSpec.sidebarAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroSidebarAlpha"
    )
    val sidebarTranslationXPx by animateFloatAsState(
        targetValue = if (isSidebarExpanded) {
            0f
        } else {
            with(density) { targetPresentationSpec.sidebarTranslationXDp.dp.toPx() }
        },
        animationSpec = tween(durationMillis = 380),
        label = "heroSidebarTranslationX"
    )

    HomeBaseLayout(
        selectedSidebarItem = SidebarItemType.HOME,
        onSidebarItemSelected = onSidebarItemSelected,
        focusedMovieProvider = focusedMovieProvider,
        showLoadingOverlay = loading && rows.isEmpty(),
        navFocusRequester = navFocusRequester,
        contentFocusRequester = contentFocusRequester,
        synopsisAlphaProvider = { synopsisAlpha },
        compactSynopsis = true,
        trailerOverlayZIndex = 0.5f,
        onSidebarExpandedChange = { isSidebarExpanded = it },
        backdropAlphaProvider = { backdropAlpha },
        scrimAlphaProvider = { scrimAlpha },
        rowsAlphaProvider = { rowsAlpha },
        rowsTranslationYProvider = { rowsTranslationYPx },
        sidebarAlphaProvider = { sidebarAlpha },
        sidebarTranslationXProvider = { sidebarTranslationXPx },
        onRowsPreviewKeyEvent = { keyEvent ->
            if (keyEvent.type == KeyEventType.KeyDown &&
                (keyEvent.key == Key.DirectionUp ||
                    keyEvent.key == Key.DirectionDown ||
                    keyEvent.key == Key.DirectionLeft ||
                    keyEvent.key == Key.DirectionRight)
            ) {
                interactionResetCounter++
            }
            false
        },
        trailerOverlay = {
            HomeHeroTrailerLayer(
                source = heroTrailerState.source,
                shouldPlay = shouldPlayHeroTrailer,
                framedTopRight = targetPresentationSpec.framedTopRight,
                onTrailerVisibleChanged = { isTrailerVisible = it },
                onTrailerEnded = { endedOrFailedMovieId = settledMovieId },
                onTrailerError = { endedOrFailedMovieId = settledMovieId }
            )
        }
    ) { modifier ->
        // THE VIEWPORT
        Box(
            modifier = modifier
                .padding(top = HomeConstants.HOME_HERO_BOTTOM_ANCHOR)
                .width(LocalConfiguration.current.screenWidthDp.dp)
                .height(HomeConstants.HOME_VIEWPORT_HEIGHT)
                .drawWithContent {
                    clipRect(left = HomeConstants.HOME_SIDEBAR_WIDTH.toPx()) {
                        this@drawWithContent.drawContent()
                    }
                }
                .clipToBounds()
                .focusRequester(contentFocusRequester)
                .focusProperties {
                    left = navFocusRequester
                }
                .focusRestorer()
                .focusGroup()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(unbounded = true, align = Alignment.Top)
                    .tvCameraWorld(cameraState)
            ) {
                // CONTENT SLOTS
                rows.forEachIndexed { index, row ->
                    key(row.id) {
                        if (index > 0) {
                            Spacer(modifier = Modifier.height(HomeConstants.HOME_ROW_SPACING))
                        }

                        MovieRow(
                            row = row,
                            focusStateFlow = focusStateFlow,
                            onMovieFocused = stableOnMovieFocused,
                            onMovieSelected = stableOnMovieSelected,
                            onMovieClick = stableOnMovieClick,
                            progressMap = if (row.id == "continue_watching") continueWatchingProgress else null,
                            focusManager = focusManager,
                            restorationMovieId = (restorationTarget ?: startupFocusTarget)?.let { 
                                if (it.rowId == row.id) it.movieId else null 
                            },
                            restorationMediaType = (restorationTarget ?: startupFocusTarget)?.let { 
                                if (it.rowId == row.id) it.mediaType else null 
                            },
                            onRestorationComplete = { 
                                restorationTarget = null 
                                startupFocusTarget = null
                            },
                            onVerticalMove = stableOnVerticalMove,
                            onHorizontalNavigate = stableOnHorizontalNavigate,
                            prevRowId = rows.getOrNull(index - 1)?.id,
                            prevRowSize = rows.getOrNull(index - 1)?.movies?.size ?: 0,
                            nextRowId = rows.getOrNull(index + 1)?.id,
                            nextRowSize = rows.getOrNull(index + 1)?.movies?.size ?: 0,
                            focusRegistry = focusRegistry,
                            navFocusRequester = navFocusRequester,
                            modifier = Modifier.onRowPositioned(row.id, cameraState)
                        )
                    }
                }

                if (!loading && rows.isEmpty()) {
                    EmptyHomePlaceholder()
                }

                Spacer(modifier = Modifier.height(600.dp))
            }
        }
    }
}

@Composable
fun EmptyHomePlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(400.dp)
            .padding(horizontal = HomeConstants.HOME_CONTENT_START_PADDING),
        contentAlignment = androidx.compose.ui.Alignment.CenterStart
    ) {
        androidx.compose.foundation.layout.Column {
            androidx.tv.material3.Text(
                text = "No content available right now.",
                style = androidx.tv.material3.MaterialTheme.typography.headlineSmall,
                color = androidx.compose.ui.graphics.Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            androidx.tv.material3.Text(
                text = "Try checking your internet connection or come back later.",
                style = androidx.tv.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.ui.graphics.Color.Gray
            )
        }
    }
}
