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

    fun sortStreams(
        streams: List<AddonStream>,
        preset: StreamRankingPreset,
        capabilities: DeviceCapabilities = DeviceCapabilities.instance
    ): List<AddonStream> {
        return streams.sortedWith { s1, s2 ->
            val score1 = scoreStream(s1, preset, capabilities)
            val score2 = scoreStream(s2, preset, capabilities)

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

    private fun scoreStream(
        stream: AddonStream,
        preset: StreamRankingPreset,
        caps: DeviceCapabilities
    ): Int {
        val titleText = "${stream.name ?: ""} ${stream.title ?: ""}"
        var score = 0

        // 1. Cached [RD+] priority boost
        if (isCachedDebrid(titleText)) {
            score += 10000
        }

        // 2. Base Quality / Resolution score
        val is4k = is4k(titleText)
        val is1080p = is1080p(titleText)
        val is720p = is720p(titleText)
        
        val isHdrOrDv = isHdrOrDv(titleText)
        val isDolbyVision = isDolbyVision(titleText)
        val isHdrFallback = isHdrFallback(titleText)
        val isRemux = isRemux(titleText)

        val isHevc = isHevc(titleText)
        val isAvc = isAvc(titleText)
        val isAv1 = isAv1(titleText)
        val is10BitOrHdr = is10BitOrHdr(titleText)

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
                if (isHdrOrDv || is4k) return -20000 // Heavily penalize HDR and 4K

                if (is1080p) score += 1000
                else if (is720p) score += 200
            }
            StreamRankingPreset.SMALLER_FILES -> {
                if (is720p) score += 1000
                else if (is1080p) score += 500
                else if (is4k) score += -100 // Penalize 4K for small files
            }
        }

        // 3. Hardware Capability Penalties & Compatibility Bonuses
        if (is4k) {
            if (isAvc && !caps.supports4kAvc) {
                score -= 15000
            } else if ((isHevc || !isAvc) && !caps.supports4kHevc) {
                score -= 15000
            }
        }

        if (isHevc && !caps.supportsHevc) {
            score -= 15000
        }

        if (is10BitOrHdr && isHevc && !caps.supportsHevc10Bit) {
            score -= 15000
        }

        if (isDolbyVision && !caps.supportsDolbyVision && !isHdrFallback) {
            score -= 15000
        }

        if (isAv1 && !caps.supportsAv1) {
            score -= 15000
        }

        // Small compatibility tie-breaker bonus for H.264 when 10-bit HEVC isn't supported
        if (isAvc && !caps.supportsHevc10Bit) {
            score += 50
        }

        return score
    }

    private fun AddonStream.parsedSize(): Long? {
        val titleText = this.title ?: this.name ?: return null
        return StreamTextSizeParser.parseSize(titleText)
    }

    private fun isCachedDebrid(text: String): Boolean {
        val regex = Pattern.compile("(?i)(\\[rd\\+\\]|⚡|\\bcached\\b|\\[cached\\])")
        return regex.matcher(text).find()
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

    private fun isDolbyVision(text: String): Boolean {
        val regex = Pattern.compile("(?i)(dolby\\s?vision|\\bdv\\b)")
        return regex.matcher(text).find()
    }

    private fun isHdrFallback(text: String): Boolean {
        val regex = Pattern.compile("(?i)(hdr10\\+|hdr10|hdr|sdr)")
        return regex.matcher(text).find()
    }

    private fun isRemux(text: String): Boolean {
        val regex = Pattern.compile("(?i)(remux)")
        return regex.matcher(text).find()
    }

    private fun isHevc(text: String): Boolean {
        val regex = Pattern.compile("(?i)(hevc|h\\.?265|x\\.?265)")
        return regex.matcher(text).find()
    }

    private fun isAvc(text: String): Boolean {
        val regex = Pattern.compile("(?i)(avc|h\\.?264|x\\.?264)")
        return regex.matcher(text).find()
    }

    private fun isAv1(text: String): Boolean {
        val regex = Pattern.compile("(?i)(av1|av01)")
        return regex.matcher(text).find()
    }

    private fun is10BitOrHdr(text: String): Boolean {
        val regex = Pattern.compile("(?i)(10bit|10-bit|hdr|hdr10|hdr10\\+)")
        return regex.matcher(text).find()
    }
}