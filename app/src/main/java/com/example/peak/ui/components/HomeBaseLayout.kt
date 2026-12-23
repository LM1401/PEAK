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
    compactSynopsis: Boolean = false,
    trailerOverlay: (@Composable BoxScope.() -> Unit)? = null,
    heroHud: (@Composable BoxScope.() -> Unit)? = {
        HeroSection(
            focusedMovieProvider = focusedMovieProvider,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = HomeConstants.HOME_CONTENT_START_PADDING, top = 16.dp)
                .zIndex(3f)
                .graphicsLayer()
                .focusProperties { canFocus = false },
            synopsisAlphaProvider = if (trailerOverlay != null) synopsisAlphaProvider else null,
            compactSynopsis = compactSynopsis
        )
    },
    trailerOverlayZIndex: Float = 0.5f,
    onSidebarExpandedChange: ((Boolean) -> Unit)? = null,
    backdropAlphaProvider: () -> Float = { 1f },
    scrimAlphaProvider: () -> Float = { 1f },
    rowsAlphaProvider: () -> Float = { 1f },
    rowsTranslationYProvider: () -> Float = { 0f },
    sidebarAlphaProvider: () -> Float = { 1f },
    sidebarTranslationXProvider: () -> Float = { 0f },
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
            modifier = Modifier
                .fillMaxSize()
                .zIndex(0f)
                .let { base ->
                    if (trailerOverlay != null) {
                        base.graphicsLayer { alpha = backdropAlphaProvider() }
                    } else {
                        base.graphicsLayer()
                    }
                }
        )
        if (trailerOverlay != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(trailerOverlayZIndex)
            ) {
                trailerOverlay()
            }
        }
        HomeGradientsOverlay(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1f)
                .let { base ->
                    if (trailerOverlay != null) {
                        base.graphicsLayer { alpha = scrimAlphaProvider() }
                    } else {
                        base.graphicsLayer()
                    }
                }
        )

        // LAYER 2 — CONTENT VIEWPORT (zIndex 2)
        val rowsContainerModifier = Modifier
            .fillMaxSize()
            .zIndex(2f)
            .let { base ->
                if (trailerOverlay != null) {
                    base.graphicsLayer {
                        alpha = rowsAlphaProvider()
                        translationY = rowsTranslationYProvider()
                    }
                } else {
                    base
                }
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
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(4f)
                .let { base ->
                    if (trailerOverlay != null) {
                        base.graphicsLayer {
                            alpha = sidebarAlphaProvider()
                            translationX = sidebarTranslationXProvider()
                        }
                    } else {
                        base.graphicsLayer()
                    }
                }
        ) {
            Sidebar(
                selectedItem = selectedSidebarItem,
                onItemSelected = onSidebarItemSelected,
                onMoveRight = {
                    try {
                        contentFocusRequester.requestFocus()
                    } catch (_: Exception) {
                    }
                },
                onExpandedChange = onSidebarExpandedChange,
                modifier = Modifier
                    .focusRequester(navFocusRequester)
                    .focusProperties {
                        right = contentFocusRequester
                    }
            )
        }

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
