package com.example.peak.trailer

import androidx.compose.runtime.Immutable

enum class HeroTrailerStyle(val storageValue: String, val label: String) {
    CINEMA_EXPAND("cinema_expand", "Cinema Expand"),
    TOP_RIGHT_WINDOW("top_right_window", "Top-Right Window"),
    SUBTLE_DIM("subtle_dim", "Subtle Dim");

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
    val scrimAlpha: Float = 1f,
    val rowsAlpha: Float = 1f,
    val rowsTranslationYDp: Float = 0f,
    val synopsisAlpha: Float = 1f,
    val framedTopRight: Boolean = false
) {
    companion object {
        fun forState(
            style: HeroTrailerStyle,
            isTrailerVisible: Boolean
        ): HeroTrailerPresentationSpec {
            if (!isTrailerVisible) {
                return HeroTrailerPresentationSpec(
                    scrimAlpha = 1f,
                    rowsAlpha = 1f,
                    rowsTranslationYDp = 0f,
                    synopsisAlpha = 1f,
                    framedTopRight = style == HeroTrailerStyle.TOP_RIGHT_WINDOW
                )
            }

            return when (style) {
                HeroTrailerStyle.CINEMA_EXPAND -> HeroTrailerPresentationSpec(
                    scrimAlpha = 0.25f,
                    rowsAlpha = 0f,
                    rowsTranslationYDp = 64f,
                    synopsisAlpha = 0f,
                    framedTopRight = false
                )
                HeroTrailerStyle.TOP_RIGHT_WINDOW -> HeroTrailerPresentationSpec(
                    scrimAlpha = 0.85f,
                    rowsAlpha = 1f,
                    rowsTranslationYDp = 0f,
                    synopsisAlpha = 1f,
                    framedTopRight = true
                )
                HeroTrailerStyle.SUBTLE_DIM -> HeroTrailerPresentationSpec(
                    scrimAlpha = 0.55f,
                    rowsAlpha = 0.55f,
                    rowsTranslationYDp = 0f,
                    synopsisAlpha = 0f,
                    framedTopRight = false
                )
            }
        }
    }
}
