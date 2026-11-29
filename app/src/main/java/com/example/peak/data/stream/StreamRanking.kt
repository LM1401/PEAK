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
        return streams.sortedWith { s1, s2 ->
            val score1 = scoreStream(s1, preset)
            val score2 = scoreStream(s2, preset)

            if (score1 != score2) {
                score2.compareTo(score1) // Descending
            } else {
                val size1 = s1.parsedSize() ?: 0L
                val size2 = s2.parsedSize() ?: 0L
                
                when (preset) {
                    StreamRankingPreset.SMALLER_FILES -> size1.compareTo(size2) // Ascending size
                    else -> size2.compareTo(size1) // Descending size
                }
            }
        }
    }

    private fun scoreStream(stream: AddonStream, preset: StreamRankingPreset): Int {
        val titleText = stream.title ?: stream.name ?: ""
        var score = 0

        // Base resolution
        val is4k = is4k(titleText)
        val is1080p = is1080p(titleText)
        val is720p = is720p(titleText)
        
        // Features
        val isHdrOrDv = isHdrOrDv(titleText)
        val isRemux = isRemux(titleText)

        when (preset) {
            StreamRankingPreset.BEST_QUALITY -> {
                if (is4k) score += 1000
                else if (is1080p) score += 500
                else if (is720p) score += 200

                if (isHdrOrDv) score += 100
                if (isRemux) score += 50
            }
            StreamRankingPreset.BALANCED -> {
                if (is1080p) score += 1000
                else if (is4k) score += 500
                else if (is720p) score += 200

                if (isHdrOrDv) score += 100
            }
            StreamRankingPreset.HD_SDR -> {
                if (isHdrOrDv || is4k) return -1000 // Heavily penalize HDR and 4K

                if (is1080p) score += 1000
                else if (is720p) score += 500
            }
            StreamRankingPreset.SMALLER_FILES -> {
                if (is720p) score += 1000
                else if (is1080p) score += 500
                else if (is4k) score += -100 // Penalize 4K for small files
            }
        }

        return score
    }

    private fun AddonStream.parsedSize(): Long? {
        val titleText = this.title ?: this.name ?: return null
        return StreamTextSizeParser.parseSize(titleText)
    }

    private fun is4k(text: String): Boolean {
        val regex = Pattern.compile("(?i)(4k|2160p|uhd)")
        return regex.matcher(text).find()
    }

    private fun is1080p(text: String): Boolean {
        val regex = Pattern.compile("(?i)(1080p|fhd)")
        return regex.matcher(text).find()
    }

    private fun is720p(text: String): Boolean {
        val regex = Pattern.compile("(?i)(720p|hd)")
        return regex.matcher(text).find()
    }

    private fun isHdrOrDv(text: String): Boolean {
        val regex = Pattern.compile("(?i)(hdr|hdr10|dolby\\s?vision|dv)")
        return regex.matcher(text).find()
    }

    private fun isRemux(text: String): Boolean {
        val regex = Pattern.compile("(?i)(remux)")
        return regex.matcher(text).find()
    }
}