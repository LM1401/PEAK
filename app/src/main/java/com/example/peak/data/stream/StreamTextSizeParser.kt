package com.example.peak.data.stream

import java.util.regex.Pattern

object StreamTextSizeParser {
    private val gbRegex = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*GB", Pattern.CASE_INSENSITIVE)
    private val mbRegex = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*MB", Pattern.CASE_INSENSITIVE)

    fun parseSize(title: String?): Long? {
        if (title.isNullOrBlank()) return null

        val gbMatch = gbRegex.matcher(title)
        if (gbMatch.find()) {
            val gb = gbMatch.group(1)?.toDoubleOrNull()
            if (gb != null) return (gb * 1024 * 1024 * 1024).toLong()
        }

        val mbMatch = mbRegex.matcher(title)
        if (mbMatch.find()) {
            val mb = mbMatch.group(1)?.toDoubleOrNull()
            if (mb != null) return (mb * 1024 * 1024).toLong()
        }

        return null
    }
}