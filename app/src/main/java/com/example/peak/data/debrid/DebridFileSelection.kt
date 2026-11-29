package com.example.peak.data.debrid

import java.util.regex.Pattern

object DebridFileSelection {
    private val videoExtensions = listOf(".mp4", ".mkv", ".webm", ".avi", ".mov", ".m4v", ".ts", ".m2ts")

    fun selectBestFile(files: List<DebridFile>, season: Int?, episode: Int?, fileIdx: Int?): DebridFile? {
        if (files.isEmpty()) return null

        val videoFiles = files.filter { file ->
            videoExtensions.any { ext -> file.filename.endsWith(ext, ignoreCase = true) }
        }

        if (videoFiles.isEmpty()) return null

        if (fileIdx != null && fileIdx >= 0) {
            val idxFile = files.find { it.id == fileIdx.toString() } ?: files.getOrNull(fileIdx)
            if (idxFile != null && videoFiles.contains(idxFile)) return idxFile
        }

        if (season != null && episode != null) {
            // Attempt episode regex matching
            val regexS01E02 = Pattern.compile("S%02dE%02d".format(season, episode), Pattern.CASE_INSENSITIVE)
            val regex1x02 = Pattern.compile("%dx%02d".format(season, episode), Pattern.CASE_INSENSITIVE)
            
            val match = videoFiles.firstOrNull { 
                regexS01E02.matcher(it.filename).find() || regex1x02.matcher(it.filename).find()
            }
            if (match != null) return match
            
            // If it's a TV show and we can't confidently match the episode, we shouldn't just pick the biggest file 
            // as it might be a random other episode in a season pack.
            return null
        }

        return videoFiles.maxByOrNull { it.bytes }
    }
}

data class DebridFile(
    val id: String,
    val filename: String,
    val bytes: Long
)