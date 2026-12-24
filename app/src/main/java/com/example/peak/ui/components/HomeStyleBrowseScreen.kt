package com.example.peak.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.domain.model.FocusState
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import com.example.peak.domain.model.Row
import com.example.peak.ui.components.sidebar.SidebarItemType
import com.example.peak.ui.focus.onRowPositioned
import com.example.peak.ui.focus.rememberFocusMemoryManager
import com.example.peak.ui.focus.rememberMovieRowFocusManager
import com.example.peak.ui.focus.rememberTvCameraState
import com.example.peak.ui.focus.tvCameraWorld
import com.example.peak.ui.screens.home.HomeConstants
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Shared 60fps Home-style browse layout for Movies and TV Shows when configured to `ScreenStyle.HOME_STYLE`.
 * Reuses HomeBaseLayout (HeroSection, CinematicBackground, HomeGradientsOverlay, Sidebar),
 * deterministic TvCameraState vertical slot scrolling, and non-per-frame offscreen row windowing.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeStyleBrowseScreen(
    selectedSidebarItem: SidebarItemType,
    rows: List<Row>,
    loading: Boolean,
    focusStateFlow: StateFlow<FocusState?>,
    emptyTitle: String,
    emptySubtitle: String,
    onSidebarItemSelected: (SidebarItemType) -> Unit,
    onMovieFocused: (String, Movie) -> Unit,
    onMovieSelected: (Movie) -> Unit,
    onMovieClick: (Movie) -> Unit,
) {
    // Collect ONLY the focused row ID at top level so horizontal navigation inside a row never recomposes the screen
    val focusRowId by remember(focusStateFlow) {
        focusStateFlow.map { it?.rowId }.distinctUntilChanged()
    }.collectAsState(initial = null)

    val focusManager = rememberFocusMemoryManager()
    val focusRegistry = rememberMovieRowFocusManager()
    val contentFocusRequester = remember { FocusRequester() }
    val firstCardFocusRequester = remember { FocusRequester() }
    val navFocusRequester = remember { FocusRequester() }
    val rowListStates = remember { HashMap<String, LazyListState>() }

    val cameraState = rememberTvCameraState()

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAppliedInitialFocus by rememberSaveable { mutableStateOf(false) }
    var isRestoringFromBackStack by remember { mutableStateOf(hasAppliedInitialFocus) }
    var restorationTarget by remember { mutableStateOf<FocusState?>(null) }
    var startupFocusTarget by remember { mutableStateOf<FocusState?>(null) }
    var hasUserMovedFocus by rememberSaveable { mutableStateOf(false) }
    var isSidebarExpanded by remember { mutableStateOf(false) }

    var isScreenResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    val currentRows by rememberUpdatedState(rows)
    val currentOnMovieFocused by rememberUpdatedState(onMovieFocused)
    val currentOnMovieSelected by rememberUpdatedState(onMovieSelected)
    val currentOnMovieClick by rememberUpdatedState(onMovieClick)

    val verticalFocusScope = rememberCoroutineScope()
    val verticalFocusJobRef = remember { arrayOfNulls<Job>(1) }

    val stableOnMovieFocused: (String, String, MediaType) -> Unit = remember {
        { rowId, movieId, mediaType ->
            val movie = currentRows
                .firstOrNull { it.id == rowId }
                ?.movies
                ?.firstOrNull { it.movieId == movieId && it.mediaType == mediaType }
            if (movie != null) {
                currentOnMovieFocused(rowId, movie)
            }
        }
    }

    val stableOnMovieSelected: (Movie) -> Unit = remember {
        { movie ->
            hasUserMovedFocus = true
            currentOnMovieSelected(movie)
        }
    }

    val stableOnMovieClick: (Movie) -> Unit = remember {
        { movie ->
            currentOnMovieClick(movie)
        }
    }

    val stableOnVerticalMove: (String, Int) -> Unit = remember(
        focusRegistry,
        rowListStates,
        verticalFocusScope
    ) {
        { targetRowId, targetIndex ->
            hasUserMovedFocus = true
            isRestoringFromBackStack = false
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
                        repeat(4) {
                            withFrameNanos { }
                            val focused = try {
                                requester.requestFocus()
                                true
                            } catch (_: Exception) {
                                false
                            }
                            if (focused) return@launch
                        }
                    }
                }
            }
        }
    }

    val stableOnHorizontalNavigate: () -> Unit = remember {
        {
            hasUserMovedFocus = true
            isRestoringFromBackStack = false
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
                    if (hasAppliedInitialFocus) {
                        val currentFocus = focusStateFlow.value
                        if (currentFocus != null) {
                            restorationTarget = currentFocus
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

    // One-shot initial focus on Row 0, Card 0 when rows first arrive
    LaunchedEffect(isScreenResumed, firstRowId, firstRowHasItems, hasAppliedInitialFocus) {
        if (!isScreenResumed || hasAppliedInitialFocus || !firstRowHasItems || firstRowId == null) {
            return@LaunchedEffect
        }

        cameraState.snapToRow(0)
        rowListStates[firstRowId]?.scrollToItem(0, 0)

        var focused = false
        repeat(4) {
            if (!focused) {
                withFrameNanos { }
                focused = try {
                    firstCardFocusRequester.requestFocus()
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }

        if (focused) {
            startupFocusTarget = null
            hasAppliedInitialFocus = true
        }
    }

    // Sync restoration -> camera snap
    LaunchedEffect(restorationTarget, startupFocusTarget, rows) {
        val target = restorationTarget ?: startupFocusTarget ?: return@LaunchedEffect
        val index = rows.indexOfFirst { it.id == target.rowId }
        if (index != -1 && (!hasUserMovedFocus || isRestoringFromBackStack)) {
            cameraState.snapToRow(index)
            isRestoringFromBackStack = false
        }
    }

    val focusRowIndex = remember(focusRowId, rows) {
        rows.indexOfFirst { it.id == focusRowId }
    }

    LaunchedEffect(focusStateFlow) {
        focusStateFlow.collectLatest { focusState ->
            if (hasAppliedInitialFocus && !hasUserMovedFocus && focusState != null) {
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

    BackHandler(enabled = !isSidebarExpanded) {
        try {
            navFocusRequester.requestFocus()
        } catch (_: Exception) {
        }
    }

    val resolvedFocusedMovieFlow = remember(focusStateFlow) {
        combine(
            focusStateFlow,
            snapshotFlow { currentRows }
        ) { currentFocusState, latestRows ->
            val focusMovie = currentFocusState?.movie ?: return@combine null
            val rowMovie = latestRows
                .firstOrNull { it.id == currentFocusState.rowId }
                ?.movies
                ?.firstOrNull {
                    it.movieId == focusMovie.movieId && it.mediaType == focusMovie.mediaType
                }
            when {
                focusMovie.isFullyEnriched -> focusMovie
                rowMovie != null && (rowMovie.isFullyEnriched || !rowMovie.titleLogoUrl.isNullOrBlank()) -> rowMovie
                else -> rowMovie ?: focusMovie
            }
        }.distinctUntilChanged()
    }
    val focusedMovieState = resolvedFocusedMovieFlow.collectAsState(initial = null)
    val focusedMovieProvider: @Composable () -> Movie? = remember(focusedMovieState) {
        { focusedMovieState.value }
    }

    HomeBaseLayout(
        selectedSidebarItem = selectedSidebarItem,
        onSidebarItemSelected = onSidebarItemSelected,
        focusedMovieProvider = focusedMovieProvider,
        showLoadingOverlay = loading && rows.isEmpty(),
        navFocusRequester = navFocusRequester,
        contentFocusRequester = contentFocusRequester,
        compactSynopsis = true,
        onSidebarExpandedChange = { isSidebarExpanded = it }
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
                    HomeStyleEmptyPlaceholder(
                        title = emptyTitle,
                        subtitle = emptySubtitle
                    )
                }

                Spacer(modifier = Modifier.height(600.dp))
            }
        }
    }
}

@Composable
private fun HomeStyleEmptyPlaceholder(
    title: String,
    subtitle: String,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .padding(horizontal = HomeConstants.HOME_CONTENT_START_PADDING),
        contentAlignment = Alignment.CenterStart
    ) {
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
        }
    }
}
