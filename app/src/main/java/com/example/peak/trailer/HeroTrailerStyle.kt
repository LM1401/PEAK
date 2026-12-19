package com.example.peak.trailer

import androidx.compose.runtime.Immutable

enum class HeroTrailerStyle(val storageValue: String, val label: String) {
    CINEMA_EXPAND("cinema_expand", "Cinema Expand"),
    TOP_RIGHT_WINDOW("top_right_window", "Netflix Style"),
    SUBTLE_DIM("subtle_dim", "Subtle Dim"),
    OFF("off", "Off");

    fun next(): HeroTrailerStyle {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        val DEFAULT = CINEMA_EXPAND

        fun fromStorageValue(value: String?): HeroTrailerStyle {
            return entries.firstOrNull { it.storageValue == value } ?: DEFAULT
        }
    }
}

@Immutable
data class HeroTrailerPresentationSpec(
    val backdropAlpha: Float = 1f,
    val scrimAlpha: Float = 1f,
    val rowsAlpha: Float = 1f,
    val rowsTranslationYDp: Float = 0f,
    val synopsisAlpha: Float = 1f,
    val sidebarAlpha: Float = 1f,
    val sidebarTranslationXDp: Float = 0f,
    val framedTopRight: Boolean = false,
) {
    companion object {
        fun forState(
            style: HeroTrailerStyle,
            isTrailerVisible: Boolean
        ): HeroTrailerPresentationSpec {
            if (!isTrailerVisible) {
                return HeroTrailerPresentationSpec(
                    backdropAlpha = 1f,
                    scrimAlpha = 1f,
                    rowsAlpha = 1f,
                    rowsTranslationYDp = 0f,
                    synopsisAlpha = 1f,
                    sidebarAlpha = 1f,
                    sidebarTranslationXDp = 0f,
                    framedTopRight = style == HeroTrailerStyle.TOP_RIGHT_WINDOW
                )
            }

            return when (style) {
                HeroTrailerStyle.CINEMA_EXPAND -> HeroTrailerPresentationSpec(
                    backdropAlpha = 1f,
                    scrimAlpha = 0.35f,
                    rowsAlpha = 0f,
                    rowsTranslationYDp = 64f,
                    synopsisAlpha = 0f,
                    sidebarAlpha = 0f,
                    sidebarTranslationXDp = -80f,
                    framedTopRight = false
                )
                HeroTrailerStyle.TOP_RIGHT_WINDOW -> HeroTrailerPresentationSpec(
                    backdropAlpha = 0f,
                    scrimAlpha = 0f,
                    rowsAlpha = 1f,
                    rowsTranslationYDp = 0f,
                    synopsisAlpha = 1f,
                    sidebarAlpha = 1f,
                    sidebarTranslationXDp = 0f,
                    framedTopRight = true
                )
                HeroTrailerStyle.SUBTLE_DIM -> HeroTrailerPresentationSpec(
                    backdropAlpha = 1f,
                    scrimAlpha = 0.55f,
                    rowsAlpha = 0.35f,
                    rowsTranslationYDp = 28f,
                    synopsisAlpha = 0f,
                    sidebarAlpha = 1f,
                    sidebarTranslationXDp = 0f,
                    framedTopRight = false
                )
                HeroTrailerStyle.OFF -> HeroTrailerPresentationSpec()
            }
        }
    }
}
