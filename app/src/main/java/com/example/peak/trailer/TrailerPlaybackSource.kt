package com.example.peak.trailer

data class TrailerPlaybackSource(
    val videoUrl: String,
    val audioUrl: String? = null,
    val youtubeKey: String? = null
)
