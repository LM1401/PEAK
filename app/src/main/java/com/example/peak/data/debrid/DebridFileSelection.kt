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

        if (season != null && episode != null) {
            // Attempt episode regex matching
            val regexS01E02 = Pattern.compile("S%02dE%02d".format(season, episode), Pattern.CASE_INSENSITIVE)
            val regex1x02 = Pattern.compile("%dx%02d".format(season, episode), Pattern.CASE_INSENSITIVE)

            val match = videoFiles.firstOrNull {
                regexS01E02.matcher(it.filename).find() || regex1x02.matcher(it.filename).find()
            }
            if (match != null) return match
        }

        if (fileIdx != null && fileIdx < files.size) {
            val idxFile = files[fileIdx]
            if (videoFiles.contains(idxFile)) return idxFile
        }

        return videoFiles.maxByOrNull { it.bytes }
    }
}

data class DebridFile(
    val id: String,
    val filename: String,
    val bytes: Long
)