package com.example.peak.data.stream

import com.example.peak.domain.model.AddonStream
import com.google.re2j.Pattern

enum class StreamRankingPreset {
    BALANCED,
    BEST_QUALITY,
    SMALLER_FILES,
    HD_SDR
}

object StreamRanking {
    fun sortStreams(streams: List<AddonStream>, preset: StreamRankingPreset): List<AddonStream> {
        return when (preset) {
            StreamRankingPreset.BEST_QUALITY -> streams.sortedByDescending { it.parsedSize() }
            StreamRankingPreset.SMALLER_FILES -> streams.sortedBy { it.parsedSize() ?: Long.MAX_VALUE }
            StreamRankingPreset.HD_SDR -> streams.filter { !is4k(it.title) && !isHdr(it.title) }.sortedByDescending { it.parsedSize() }
            StreamRankingPreset.BALANCED -> streams.sortedByDescending { it.parsedSize() } // Refine later
        }
    }

    private fun AddonStream.parsedSize(): Long? {
        val titleText = this.title ?: this.name ?: return null
        return StreamTextSizeParser.parseSize(titleText)
    }

    private fun is4k(text: String?): Boolean {
        if (text == null) return false
        val regex = Pattern.compile("(?i)(4k|2160p|uhd)")
        return regex.matcher(text).find()
    }

    private fun isHdr(text: String?): Boolean {
        if (text == null) return false
        val regex = Pattern.compile("(?i)(hdr|hdr10|dolby\\s?vision|dv)")
        return regex.matcher(text).find()
    }
}