package com.example.peak.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.example.peak.domain.model.Movie
import com.example.peak.ui.components.sidebar.Sidebar
import com.example.peak.ui.components.sidebar.SidebarItemType
import com.example.peak.ui.screens.home.HomeConstants

/**
 * Shared Base Layout for PEAK Browse screens (Home, Movies, etc.)
 * Updated for the Stage 1 Redesign: Sidebar Navigation and Navy Palette.
 */
@Composable
fun HomeBaseLayout(
    selectedSidebarItem: SidebarItemType,
    onSidebarItemSelected: (SidebarItemType) -> Unit,
    focusedMovieProvider: @Composable () -> Movie?,
    showLoadingOverlay: Boolean = false,
    navFocusRequester: FocusRequester = remember { FocusRequester() },
    contentFocusRequester: FocusRequester = remember { FocusRequester() },
    synopsisAlphaProvider: () -> Float = { 1f },
    heroHud: (@Composable BoxScope.() -> Unit)? = {
        HeroSection(
            focusedMovieProvider = focusedMovieProvider,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = HomeConstants.HOME_CONTENT_START_PADDING, top = 16.dp)
                .zIndex(3f)
                .focusProperties { canFocus = false },
            synopsisAlphaProvider = synopsisAlphaProvider
        )
    },
    trailerOverlay: (@Composable BoxScope.() -> Unit)? = null,
    onSidebarExpandedChange: ((Boolean) -> Unit)? = null,
    scrimAlphaProvider: () -> Float = { 1f },
    rowsAlphaProvider: () -> Float = { 1f },
    rowsTranslationYProvider: () -> Float = { 0f },
    onRowsPreviewKeyEvent: ((KeyEvent) -> Boolean)? = null,
    rowsContent: @Composable (Modifier) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF040B16)) // Deep Navy Base
    ) {
        // LAYER 1 — BACKGROUND (zIndex 0-1)
        CinematicBackground(
            focusedMovieProvider = focusedMovieProvider,
            modifier = Modifier.fillMaxSize().zIndex(0f)
        )
        if (trailerOverlay != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(0.5f)
            ) {
                trailerOverlay()
            }
        }
        HomeGradientsOverlay(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .graphicsLayer { alpha = scrimAlphaProvider() }
        )

        // LAYER 2 — CONTENT VIEWPORT (zIndex 2)
        val rowsContainerModifier = Modifier
            .fillMaxSize()
            .zIndex(2f)
            .graphicsLayer {
                alpha = rowsAlphaProvider()
                translationY = rowsTranslationYProvider()
            }
            .let { base ->
                if (onRowsPreviewKeyEvent != null) {
                    base.onPreviewKeyEvent(onRowsPreviewKeyEvent)
                } else {
                    base
                }
            }
        Box(
            modifier = rowsContainerModifier
        ) {
            rowsContent(Modifier.fillMaxSize())
        }

        // LAYER 3 — HERO HUD (zIndex 3)
        heroHud?.invoke(this)

        // LAYER 4 — SIDEBAR NAVIGATION HUD (zIndex 4)
        // Overlay Sidebar: Does not push content, transparent/gradient background.
        val sidebarModifier = Modifier
            .align(Alignment.CenterStart)
            .zIndex(4f)
            .focusRequester(navFocusRequester)
            .focusProperties {
                right = contentFocusRequester
            }
            .let { base ->
                if (onSidebarExpandedChange != null) {
                    base.onFocusChanged { onSidebarExpandedChange(it.hasFocus) }
                } else {
                    base
                }
            }
        Sidebar(
            selectedItem = selectedSidebarItem,
            onItemSelected = onSidebarItemSelected,
            onMoveRight = { contentFocusRequester.requestFocus() },
            modifier = sidebarModifier
        )

        // LAYER 5 — LOADING OVERLAY (zIndex 20)
        if (showLoadingOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
                    .background(Color(0xFF040B16)),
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
