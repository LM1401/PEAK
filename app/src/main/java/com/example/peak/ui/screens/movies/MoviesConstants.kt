package com.example.peak.ui.screens.movies

import androidx.compose.ui.unit.dp

/**
 * Movies Screen Specific Geometry and Layout Constants.
 * Dedicated constants to prevent modifying shared HomeConstants.kt.
 */
object MoviesConstants {
    val CONTENT_START_PADDING = 140.dp
    val CONTENT_END_PADDING = 48.dp

    // Collection Cards Geometry (2:1 Ratio)
    val COLLECTION_CARD_WIDTH = 220.dp
    val COLLECTION_CARD_HEIGHT = 110.dp
    val COLLECTION_CARD_SPACING = 16.dp

    // Landscape Movie Cards Geometry (16:9 Ratio)
    val LANDSCAPE_CARD_WIDTH = 210.dp
    val LANDSCAPE_CARD_HEIGHT = 118.dp
    val LANDSCAPE_CARD_SPACING = 16.dp
    val LANDSCAPE_CARD_CORNER_RADIUS = 10.dp

    // Top 10 Composite Cards Geometry (16:9 Landscape Ratio)
    val TOP10_TOTAL_WIDTH = 240.dp
    val TOP10_ARTWORK_WIDTH = 240.dp
    val TOP10_ARTWORK_HEIGHT = 135.dp
    val TOP10_CARD_CORNER_RADIUS = 12.dp
    val TOP10_CARD_SPACING = 20.dp

    // Phase 2 Mixed Card Variations Geometry
    val THEATRICAL_POSTER_WIDTH = 135.dp
    val THEATRICAL_POSTER_HEIGHT = 202.dp
    val THEATRICAL_POSTER_CORNER_RADIUS = 12.dp

    val FRANCHISE_CARD_WIDTH = 168.dp
    val FRANCHISE_CARD_HEIGHT = 228.dp
    val FRANCHISE_CARD_CORNER_RADIUS = 12.dp

    val STUDIO_HUB_WIDTH = 156.dp
    val STUDIO_HUB_HEIGHT = 76.dp
    val STUDIO_HUB_CORNER_RADIUS = 12.dp

    val SPOTLIGHT_CARD_WIDTH = 300.dp
    val SPOTLIGHT_CARD_HEIGHT = 135.dp
    val SPOTLIGHT_CARD_CORNER_RADIUS = 12.dp

    val DOUBLE_FEATURE_CARD_WIDTH = 280.dp
    val DOUBLE_FEATURE_CARD_HEIGHT = 150.dp
    val DOUBLE_FEATURE_CARD_CORNER_RADIUS = 12.dp

    val PHASE2_CARD_SPACING = 20.dp

    // Slot Height for Movies TvCameraSystem
    val MOVIES_ROW_SLOT_HEIGHT = 180.dp
}
