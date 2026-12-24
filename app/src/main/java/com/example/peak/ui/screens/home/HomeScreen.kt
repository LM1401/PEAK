package com.example.peak.ui.screens.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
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
import com.example.peak.ui.focus.TvCameraState
import com.example.peak.ui.focus.rememberFocusMemoryManager
import com.example.peak.ui.focus.rememberTvCameraState
import com.example.peak.ui.focus.tvCameraWorld
import com.example.peak.ui.focus.onRowPositioned

import com.example.peak.trailer.HeroTrailerPresentationSpec
import com.example.peak.trailer.HeroTrailerStyle
import com.example.peak.trailer.HomeHeroTrailerLayer
import com.example.peak.trailer.TrailerPlaybackSource
import com.example.peak.ui.components.sidebar.SidebarItemType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    val firstCardFocusRequester = remember { FocusRequester() }
    val navFocusRequester = remember { FocusRequester() }
    val rowListStates = remember { mutableMapOf<String, LazyListState>() }

    // TV CAMERA SYSTEM: Restored vertical slot responsibility
    val cameraState = rememberTvCameraState()

    // FOCUS RESTORATION LOGIC
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAppliedInitialHomeFocus by rememberSaveable { mutableStateOf(false) }
    var isRestoringFromBackStack by remember { mutableStateOf(hasAppliedInitialHomeFocus) }
    var restorationTarget by remember { mutableStateOf<FocusState?>(null) }
    var startupFocusTarget by remember { mutableStateOf<FocusState?>(null) }
    var hasUserMovedFocus by rememberSaveable { mutableStateOf(false) }

    var isScreenResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val trailerPresentationState = remember {
        HomeTrailerPresentationState(
            initialResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        )
    }

    val currentRows by rememberUpdatedState(rows)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)
    val verticalFocusScope = rememberCoroutineScope()
    val verticalFocusJobRef = remember { arrayOfNulls<Job>(1) }

    val stableOnMovieFocused: (String, String, com.example.peak.domain.model.MediaType) -> Unit = remember(viewModel) {
        { rowId, movieId, mediaType ->
            viewModel.onMovieFocused(rowId, movieId, mediaType)
        }
    }

    val stableOnMovieSelected: (Movie) -> Unit = remember(viewModel) {
        { movie ->
            hasUserMovedFocus = true
            viewModel.onMovieSelected(movie)
        }
    }

    val stableOnMovieClick: (Movie) -> Unit = remember {
        { movie ->
            currentOnMovieClick(movie)
        }
    }

    val stableOnVerticalMove: (String, Int) -> Unit = remember(
        viewModel,
        focusRegistry,
        rowListStates,
        verticalFocusScope
    ) {
        { targetRowId, targetIndex ->
            hasUserMovedFocus = true
            isRestoringFromBackStack = false
            viewModel.onUserNavigate()
            val targetRow = currentRows.find { it.id == targetRowId }
            if (targetRow != null && targetRow.movies.isNotEmpty()) {
                val resolvedIndex = targetIndex.coerceIn(0, targetRow.movies.lastIndex)
                val targetListState = rowListStates[targetRowId]
                val isAlreadyVisible = targetListState?.layoutInfo?.visibleItemsInfo
                    ?.any { it.index == resolvedIndex } == true
                val requester = focusRegistry.getCardRequester(targetRowId, resolvedIndex)
                val focusedImmediately = if (isAlreadyVisible) {
                    try {
                        requester.requestFocus()
                        true
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    false
                }
                verticalFocusJobRef[0]?.cancel()
                if (!focusedImmediately) {
                    verticalFocusJobRef[0] = verticalFocusScope.launch {
                        if (targetListState != null && !isAlreadyVisible) {
                            targetListState.scrollToItem(resolvedIndex, 0)
                        }
                        for (attempt in 0 until 4) {
                            withFrameNanos { }
                            val focused = try {
                                requester.requestFocus()
                                true
                            } catch (_: Exception) {
                                false
                            }
                            if (focused) break
                        }
                    }
                }
            }
        }
    }

    val stableOnHorizontalNavigate: () -> Unit = remember(viewModel) {
        {
            hasUserMovedFocus = true
            isRestoringFromBackStack = false
            viewModel.onUserNavigate()
        }
    }

    val firstRow = rows.firstOrNull()
    val firstRowId = firstRow?.id
    val firstRowHasItems = firstRow != null && !firstRow.isPlaceholder && firstRow.movies.isNotEmpty()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isScreenResumed = true
                    trailerPresentationState.isScreenResumed = true
                    if (hasAppliedInitialHomeFocus) {
                        val currentFocus = focusStateFlow.value
                        if (currentFocus != null) {
                            restorationTarget = currentFocus
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isScreenResumed = false
                    trailerPresentationState.isScreenResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // One-shot deterministic initial focus on Row 0, Card 0 when Home first loads
    LaunchedEffect(isScreenResumed, firstRowId, firstRowHasItems, hasAppliedInitialHomeFocus) {
        if (!isScreenResumed || hasAppliedInitialHomeFocus || !firstRowHasItems || firstRowId == null) {
            return@LaunchedEffect
        }

        cameraState.snapToRow(0)
        rowListStates[firstRowId]?.scrollToItem(0, 0)

        var focused = false
        for (attempt in 0 until 4) {
            withFrameNanos { }
            focused = try {
                firstCardFocusRequester.requestFocus()
                true
            } catch (_: Exception) {
                false
            }
            if (focused) break
        }

        if (focused) {
            startupFocusTarget = null
            hasAppliedInitialHomeFocus = true
        }
    }

    // SYNC RESTORATION -> CAMERA SNAP (startup follow or back-navigation restoration)
    LaunchedEffect(restorationTarget, startupFocusTarget, rows) {
        val target = restorationTarget ?: startupFocusTarget ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it.id == target.rowId }
        if (index != -1 && (!hasUserMovedFocus || isRestoringFromBackStack)) {
            cameraState.snapToRow(index)
            isRestoringFromBackStack = false
        }
    }

    // SYNC FOCUS -> CAMERA SLOT
    val focusRowIndex = remember(focusRowId, rows) {
        rows.indexOfFirst { it.id == focusRowId }
    }

    // AUTO-FOLLOW FOCUS: If the user hasn't manually moved focus, follow the ViewModel's state.
    // This ensures focus moves to Row 0 if a higher-priority row (e.g. Continue Watching or Trending)
    // arrives after initial focus was already applied to a lower-priority row.
    LaunchedEffect(focusStateFlow) {
        focusStateFlow.collectLatest { focusState ->
            if (hasAppliedInitialHomeFocus && !hasUserMovedFocus && focusState != null) {
                startupFocusTarget = focusState
            }
        }
    }

    LaunchedEffect(focusRowIndex) {
        if (focusRowIndex != -1) {
            if (isRestoringFromBackStack) {
                cameraState.snapToRow(focusRowIndex)
                isRestoringFromBackStack = false
            } else {
                cameraState.scrollToRow(focusRowIndex)
            }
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

    HomeTrailerController(
        viewModel = viewModel,
        focusedMovieState = focusedMovieState,
        cameraState = cameraState,
        navFocusRequester = navFocusRequester,
        presentationState = trailerPresentationState
    )

    val stableTrailerLayer: @Composable BoxScope.() -> Unit = remember(trailerPresentationState) {
        {
            HomeHeroTrailerLayer(
                source = trailerPresentationState.activeTrailerSource,
                shouldPlay = trailerPresentationState.shouldPlayHeroTrailer,
                framedTopRight = trailerPresentationState.framedTopRight,
                onTrailerVisibleChanged = { trailerPresentationState.isTrailerVisible = it },
                onSurfaceMountedChanged = { trailerPresentationState.isTrailerSurfaceMounted = it },
                onTrailerEnded = { trailerPresentationState.notifyTrailerEndedOrFailed() },
                onTrailerError = { trailerPresentationState.notifyTrailerEndedOrFailed() }
            )
        }
    }
    val showTrailerOverlay = trailerPresentationState.isTrailerOverlayActive
    val isTrailerEnabled = trailerPresentationState.isTrailerEnabled

    HomeBaseLayout(
        selectedSidebarItem = SidebarItemType.HOME,
        onSidebarItemSelected = onSidebarItemSelected,
        focusedMovieProvider = focusedMovieProvider,
        showLoadingOverlay = loading && rows.isEmpty(),
        navFocusRequester = navFocusRequester,
        contentFocusRequester = contentFocusRequester,
        synopsisAlphaProvider = trailerPresentationState.readSynopsisAlpha,
        compactSynopsis = true,
        trailerOverlayZIndex = 0.5f,
        onSidebarExpandedChange = trailerPresentationState.onSidebarExpandedChange,
        backdropAlphaProvider = trailerPresentationState.readBackdropAlpha,
        scrimAlphaProvider = trailerPresentationState.readScrimAlpha,
        rowsAlphaProvider = trailerPresentationState.readRowsAlpha,
        rowsTranslationYProvider = trailerPresentationState.readRowsTranslationY,
        sidebarAlphaProvider = trailerPresentationState.readSidebarAlpha,
        sidebarTranslationXProvider = trailerPresentationState.readSidebarTranslationX,
        onRowsPreviewKeyEvent = if (isTrailerEnabled) trailerPresentationState.onRowsPreviewKeyEvent else null,
        trailerOverlay = if (showTrailerOverlay) stableTrailerLayer else null
    ) { modifier ->
        val activeRowIndex = if (focusRowIndex >= 0) focusRowIndex else 0
        var settledAnchorRowIndex by remember { mutableIntStateOf(activeRowIndex) }
        LaunchedEffect(activeRowIndex, cameraState) {
            if (settledAnchorRowIndex != activeRowIndex) {
                withFrameNanos { }
                snapshotFlow { cameraState.isScrolling }
                    .first { !it }
                settledAnchorRowIndex = activeRowIndex
            }
        }
        val minWindowRow = minOf(activeRowIndex, settledAnchorRowIndex) - 1
        val maxWindowRow = maxOf(activeRowIndex, settledAnchorRowIndex) + 2
        val pendingRestoreTarget = restorationTarget ?: startupFocusTarget
        val rowSlotContentHeight = HomeConstants.HOME_ROW_SLOT_HEIGHT - HomeConstants.HOME_ROW_SPACING

        // THE VIEWPORT
        Box(
            modifier = modifier
                .padding(top = HomeConstants.HOME_HERO_BOTTOM_ANCHOR)
                .width(LocalConfiguration.current.screenWidthDp.dp)
                .height(HomeConstants.HOME_VIEWPORT_HEIGHT)
                .clipToBounds()
                .drawWithCache {
                    val leftClipPx = HomeConstants.HOME_SIDEBAR_WIDTH.toPx()
                    onDrawWithContent {
                        clipRect(left = leftClipPx) {
                            this@onDrawWithContent.drawContent()
                        }
                    }
                }
                .focusRequester(contentFocusRequester)
                .focusProperties {
                    left = navFocusRequester
                }
                .focusRestorer(fallback = firstCardFocusRequester)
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
                        val rowListState = rememberLazyListState()
                        DisposableEffect(row.id, rowListState) {
                            rowListStates[row.id] = rowListState
                            onDispose {
                                if (rowListStates[row.id] === rowListState) {
                                    rowListStates.remove(row.id)
                                }
                            }
                        }

                        if (index > 0) {
                            Spacer(modifier = Modifier.height(HomeConstants.HOME_ROW_SPACING))
                        }

                        val isRowInWindow = index in minWindowRow..maxWindowRow ||
                            pendingRestoreTarget?.rowId == row.id
                        val isRowNearViewport = abs(index - activeRowIndex) <= 1

                        if (isRowInWindow) {
                            MovieRow(
                                row = row,
                                focusStateFlow = focusStateFlow,
                                onMovieFocused = stableOnMovieFocused,
                                onMovieSelected = stableOnMovieSelected,
                                onMovieClick = stableOnMovieClick,
                                progressMap = if (row.id == "continue_watching") continueWatchingProgress else null,
                                focusManager = focusManager,
                                restorationMovieId = pendingRestoreTarget?.let {
                                    if (it.rowId == row.id) it.movieId else null
                                },
                                restorationMediaType = pendingRestoreTarget?.let {
                                    if (it.rowId == row.id) it.mediaType else null
                                },
                                onRestorationComplete = {
                                    restorationTarget = null
                                    startupFocusTarget = null
                                },
                                isNearViewport = isRowNearViewport,
                                onVerticalMove = stableOnVerticalMove,
                                onHorizontalNavigate = stableOnHorizontalNavigate,
                                prevRowId = rows.getOrNull(index - 1)?.id,
                                prevRowSize = rows.getOrNull(index - 1)?.movies?.size ?: 0,
                                nextRowId = rows.getOrNull(index + 1)?.id,
                                nextRowSize = rows.getOrNull(index + 1)?.movies?.size ?: 0,
                                focusRegistry = focusRegistry,
                                navFocusRequester = navFocusRequester,
                                listState = rowListState,
                                firstCardFocusRequester = if (index == 0) firstCardFocusRequester else null,
                                modifier = Modifier.onRowPositioned(row.id, cameraState)
                            )
                        } else {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowSlotContentHeight)
                            )
                        }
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

@Stable
private class HomeTrailerPresentationState(initialResumed: Boolean) {
    var isSidebarExpanded by mutableStateOf(false)
    var isScreenResumed by mutableStateOf(initialResumed)
    var interactionResetCounter by mutableIntStateOf(0)
    var isTrailerEnabled by mutableStateOf(false)
    var isTrailerOverlayActive by mutableStateOf(false)
    var isTrailerVisible by mutableStateOf(false)
    var isTrailerSurfaceMounted by mutableStateOf(false)
    var activeTrailerSource by mutableStateOf<TrailerPlaybackSource?>(null)
    var shouldPlayHeroTrailer by mutableStateOf(false)
    var framedTopRight by mutableStateOf(false)
    var onTrailerEndedOrFailedCallback: () -> Unit = {}

    var backdropAlphaState: State<Float> by mutableStateOf(DEFAULT_ONE)
    var scrimAlphaState: State<Float> by mutableStateOf(DEFAULT_ONE)
    var rowsAlphaState: State<Float> by mutableStateOf(DEFAULT_ONE)
    var rowsTranslationYPxState: State<Float> by mutableStateOf(DEFAULT_ZERO)
    var synopsisAlphaState: State<Float> by mutableStateOf(DEFAULT_ONE)
    var sidebarAlphaState: State<Float> by mutableStateOf(DEFAULT_ONE)
    var sidebarTranslationXPxState: State<Float> by mutableStateOf(DEFAULT_ZERO)

    val readBackdropAlpha: () -> Float = { backdropAlphaState.value }
    val readScrimAlpha: () -> Float = { scrimAlphaState.value }
    val readRowsAlpha: () -> Float = { rowsAlphaState.value }
    val readRowsTranslationY: () -> Float = { rowsTranslationYPxState.value }
    val readSynopsisAlpha: () -> Float = { synopsisAlphaState.value }
    val readSidebarAlpha: () -> Float = { sidebarAlphaState.value }
    val readSidebarTranslationX: () -> Float = { sidebarTranslationXPxState.value }
    val onSidebarExpandedChange: (Boolean) -> Unit = { isSidebarExpanded = it }
    val onRowsPreviewKeyEvent: (KeyEvent) -> Boolean = { keyEvent ->
        if (isTrailerEnabled &&
            keyEvent.type == KeyEventType.KeyDown &&
            (keyEvent.key == Key.DirectionUp ||
                keyEvent.key == Key.DirectionDown ||
                keyEvent.key == Key.DirectionLeft ||
                keyEvent.key == Key.DirectionRight)
        ) {
            interactionResetCounter++
        }
        false
    }

    fun notifyTrailerEndedOrFailed() {
        onTrailerEndedOrFailedCallback()
    }

    fun resetToIdle() {
        isTrailerEnabled = false
        isTrailerOverlayActive = false
        isTrailerVisible = false
        isTrailerSurfaceMounted = false
        activeTrailerSource = null
        shouldPlayHeroTrailer = false
        framedTopRight = false
        backdropAlphaState = DEFAULT_ONE
        scrimAlphaState = DEFAULT_ONE
        rowsAlphaState = DEFAULT_ONE
        rowsTranslationYPxState = DEFAULT_ZERO
        synopsisAlphaState = DEFAULT_ONE
        sidebarAlphaState = DEFAULT_ONE
        sidebarTranslationXPxState = DEFAULT_ZERO
    }

    companion object {
        private val DEFAULT_ONE: State<Float> = mutableFloatStateOf(1f)
        private val DEFAULT_ZERO: State<Float> = mutableFloatStateOf(0f)
    }
}

@Composable
private fun HomeTrailerController(
    viewModel: HomeViewModel,
    focusedMovieState: State<Movie?>,
    cameraState: TvCameraState,
    navFocusRequester: FocusRequester,
    presentationState: HomeTrailerPresentationState
) {
    val heroTrailerStyle by viewModel.heroTrailerStyle.collectAsState()
    val isSidebarExpanded = presentationState.isSidebarExpanded

    if (heroTrailerStyle == HeroTrailerStyle.OFF) {
        LaunchedEffect(Unit) {
            presentationState.resetToIdle()
            viewModel.clearHeroTrailer()
        }
        BackHandler(enabled = !isSidebarExpanded) {
            try {
                navFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
        return
    }

    val heroTrailerState by viewModel.heroTrailerState.collectAsState()
    val isScrolling by remember(cameraState) { derivedStateOf { cameraState.isScrolling } }
    val isScreenResumed = presentationState.isScreenResumed
    val interactionResetCounter = presentationState.interactionResetCounter

    var settledMovieId by remember { mutableStateOf<String?>(null) }
    var endedOrFailedMovieId by remember { mutableStateOf<String?>(null) }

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
        if (focusedMovie == null) {
            presentationState.isTrailerVisible = false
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
        isScreenResumed &&
            !isSidebarExpanded &&
            !isScrolling &&
            settledMovieId != null &&
            settledMovieId == heroTrailerState.mediaId &&
            heroTrailerState.source != null &&
            endedOrFailedMovieId != settledMovieId

    val effectiveTrailerVisible = presentationState.isTrailerVisible && shouldPlayHeroTrailer
    val isCinemaExpanded =
        heroTrailerStyle == HeroTrailerStyle.CINEMA_EXPAND && effectiveTrailerVisible

    BackHandler(enabled = isCinemaExpanded || !isSidebarExpanded) {
        settledMovieId = null
        presentationState.interactionResetCounter++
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
    val backdropAlphaState = animateFloatAsState(
        targetValue = targetPresentationSpec.backdropAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroBackdropAlpha"
    )
    val scrimAlphaState = animateFloatAsState(
        targetValue = targetPresentationSpec.scrimAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroScrimAlpha"
    )
    val rowsAlphaState = animateFloatAsState(
        targetValue = targetPresentationSpec.rowsAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroRowsAlpha"
    )
    val rowsTranslationYPxState = animateFloatAsState(
        targetValue = with(density) { targetPresentationSpec.rowsTranslationYDp.dp.toPx() },
        animationSpec = tween(durationMillis = 380),
        label = "heroRowsTranslationY"
    )
    val synopsisAlphaState = animateFloatAsState(
        targetValue = targetPresentationSpec.synopsisAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroSynopsisAlpha"
    )
    val sidebarAlphaState = animateFloatAsState(
        targetValue = if (isSidebarExpanded) 1f else targetPresentationSpec.sidebarAlpha,
        animationSpec = tween(durationMillis = 380),
        label = "heroSidebarAlpha"
    )
    val sidebarTranslationXPxState = animateFloatAsState(
        targetValue = if (isSidebarExpanded) {
            0f
        } else {
            with(density) { targetPresentationSpec.sidebarTranslationXDp.dp.toPx() }
        },
        animationSpec = tween(durationMillis = 380),
        label = "heroSidebarTranslationX"
    )

    val hasActivePresentationOffset by remember {
        derivedStateOf {
            backdropAlphaState.value < 0.999f ||
                scrimAlphaState.value < 0.999f ||
                rowsAlphaState.value < 0.999f ||
                abs(rowsTranslationYPxState.value) > 0.5f ||
                synopsisAlphaState.value < 0.999f ||
                sidebarAlphaState.value < 0.999f ||
                abs(sidebarTranslationXPxState.value) > 0.5f
        }
    }
    val isOverlayActive =
        shouldPlayHeroTrailer || presentationState.isTrailerSurfaceMounted || hasActivePresentationOffset

    SideEffect {
        if (!presentationState.isTrailerEnabled) {
            presentationState.isTrailerEnabled = true
        }
        if (presentationState.activeTrailerSource != heroTrailerState.source) {
            presentationState.activeTrailerSource = heroTrailerState.source
        }
        if (presentationState.shouldPlayHeroTrailer != shouldPlayHeroTrailer) {
            presentationState.shouldPlayHeroTrailer = shouldPlayHeroTrailer
        }
        if (presentationState.framedTopRight != targetPresentationSpec.framedTopRight) {
            presentationState.framedTopRight = targetPresentationSpec.framedTopRight
        }
        if (presentationState.isTrailerOverlayActive != isOverlayActive) {
            presentationState.isTrailerOverlayActive = isOverlayActive
        }
        presentationState.onTrailerEndedOrFailedCallback = {
            endedOrFailedMovieId = settledMovieId
        }
        if (presentationState.backdropAlphaState !== backdropAlphaState) {
            presentationState.backdropAlphaState = backdropAlphaState
        }
        if (presentationState.scrimAlphaState !== scrimAlphaState) {
            presentationState.scrimAlphaState = scrimAlphaState
        }
        if (presentationState.rowsAlphaState !== rowsAlphaState) {
            presentationState.rowsAlphaState = rowsAlphaState
        }
        if (presentationState.rowsTranslationYPxState !== rowsTranslationYPxState) {
            presentationState.rowsTranslationYPxState = rowsTranslationYPxState
        }
        if (presentationState.synopsisAlphaState !== synopsisAlphaState) {
            presentationState.synopsisAlphaState = synopsisAlphaState
        }
        if (presentationState.sidebarAlphaState !== sidebarAlphaState) {
            presentationState.sidebarAlphaState = sidebarAlphaState
        }
        if (presentationState.sidebarTranslationXPxState !== sidebarTranslationXPxState) {
            presentationState.sidebarTranslationXPxState = sidebarTranslationXPxState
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
