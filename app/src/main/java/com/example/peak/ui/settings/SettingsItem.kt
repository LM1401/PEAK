package com.example.peak.ui.settings

import androidx.compose.runtime.Immutable

enum class SettingsCategoryId(
    val railTitle: String,
    val headerTitle: String,
    val description: String,
) {
    PLAYBACK_VIDEO(
        railTitle = "PLAYBACK & VIDEO",
        headerTitle = "Playback & Video",
        description = "Configure episode playback and video player preferences",
    ),
    SCREEN_CUSTOMISATION(
        railTitle = "SCREEN CUSTOMISATION",
        headerTitle = "Screen Customisation",
        description = "Customise layouts, hero previews, and appearance for each screen",
    ),
    SOURCES_ADDONS(
        railTitle = "SOURCES & ADD-ONS",
        headerTitle = "Sources & Add-ons",
        description = "Manage Stremio stream providers, Real-Debrid caching, and mobile browser setup",
    ),
    ABOUT_DIAGNOSTICS(
        railTitle = "ABOUT & DIAGNOSTICS",
        headerTitle = "About & Diagnostics",
        description = "Playback diagnostics, cache maintenance, and device hardware capabilities",
    ),
}

enum class SettingsItemType {
    TOGGLE,
    ACTION,
    VALUE_CYCLE,
    INFO,
}

@Immutable
data class SettingsItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val type: SettingsItemType,
    val isEnabled: Boolean = false,
    val category: SettingsCategoryId = SettingsCategoryId.PLAYBACK_VIDEO,
    val sectionTitle: String = "",
    val valueBadge: String? = null,
    val showChevron: Boolean = false,
)
