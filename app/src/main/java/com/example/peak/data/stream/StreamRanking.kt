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

    // Precompiled regex patterns to avoid recompiling on every stream comparison
    private val PATTERN_CACHED = Pattern.compile("(?i)(\\[rd\\+\\]|⚡|\\bcached\\b|\\[cached\\])")
    private val PATTERN_4K = Pattern.compile("(?i)(4k|2160p|uhd)")
    private val PATTERN_1080P = Pattern.compile("(?i)(1080p|fhd)")
    private val PATTERN_720P = Pattern.compile("(?i)(720p|hd)")
    private val PATTERN_HDR_DV = Pattern.compile("(?i)(hdr|hdr10|dolby\\s?vision|\\bdv\\b)")
    private val PATTERN_DV = Pattern.compile("(?i)(dolby\\s?vision|\\bdv\\b)")
    private val PATTERN_HDR_FALLBACK = Pattern.compile("(?i)(hdr10\\+|hdr10|hdr|sdr)")
    private val PATTERN_REMUX = Pattern.compile("(?i)(remux)")
    private val PATTERN_HEVC = Pattern.compile("(?i)(hevc|h\\.?265|x\\.?265)")
    private val PATTERN_AVC = Pattern.compile("(?i)(avc|h\\.?264|x\\.?264)")
    private val PATTERN_AV1 = Pattern.compile("(?i)(av1|av01)")
    private val PATTERN_10BIT_HDR = Pattern.compile("(?i)(10bit|10-bit|hdr|hdr10|hdr10\\+)")

    private data class RankedStream(
        val stream: AddonStream,
        val score: Int,
        val parsedSize: Long
    )

    fun sortStreams(
        streams: List<AddonStream>,
        preset: StreamRankingPreset,
        capabilities: DeviceCapabilities = DeviceCapabilities.instance
    ): List<AddonStream> {
        if (streams.isEmpty()) return emptyList()

        // Precompute score and parsed size ONCE per stream before sorting
        val rankedList = streams.map { stream ->
            RankedStream(
                stream = stream,
                score = scoreStream(stream, preset, capabilities),
                parsedSize = stream.parsedSize() ?: 0L
            )
        }

        return rankedList.sortedWith { r1, r2 ->
            if (r1.score != r2.score) {
                r2.score.compareTo(r1.score) // Descending score
            } else {
                when (preset) {
                    StreamRankingPreset.SMALLER_FILES -> r1.parsedSize.compareTo(r2.parsedSize) // Ascending size
                    else -> r2.parsedSize.compareTo(r1.parsedSize) // Descending size
                }
            }
        }.map { it.stream }
    }

    private fun scoreStream(
        stream: AddonStream,
        preset: StreamRankingPreset,
        caps: DeviceCapabilities
    ): Int {
        val titleText = "${stream.name ?: ""} ${stream.title ?: ""}"
        var score = 0

        // 1. Cached [RD+] priority boost
        if (PATTERN_CACHED.matcher(titleText).find()) {
            score += 10000
        }

        // 2. Base Quality / Resolution score
        val is4k = PATTERN_4K.matcher(titleText).find()
        val is1080p = PATTERN_1080P.matcher(titleText).find()
        val is720p = PATTERN_720P.matcher(titleText).find()

        val isHdrOrDv = PATTERN_HDR_DV.matcher(titleText).find()
        val isDolbyVision = PATTERN_DV.matcher(titleText).find()
        val isHdrFallback = PATTERN_HDR_FALLBACK.matcher(titleText).find()
        val isRemux = PATTERN_REMUX.matcher(titleText).find()

        val isHevc = PATTERN_HEVC.matcher(titleText).find()
        val isAvc = PATTERN_AVC.matcher(titleText).find()
        val isAv1 = PATTERN_AV1.matcher(titleText).find()
        val is10BitOrHdr = PATTERN_10BIT_HDR.matcher(titleText).find()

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
}
