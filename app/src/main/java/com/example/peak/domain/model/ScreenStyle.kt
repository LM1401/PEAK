package com.example.peak.domain.model

enum class ScreenStyle(
    val storageValue: String,
    val label: String,
) {
    CLASSIC("classic", "Classic"),
    HOME_STYLE("home_style", "Home Style");

    fun next(): ScreenStyle {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        val DEFAULT: ScreenStyle = CLASSIC

        fun fromStorageValue(value: String?): ScreenStyle {
            return entries.firstOrNull { it.storageValue == value } ?: DEFAULT
        }
    }
}
