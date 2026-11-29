package com.example.peak.data.stream

import java.util.regex.Pattern

object StreamTextSizeParser {
    private val sizeRegex = Pattern.compile(
        "(\\d+(?:[.,]\\d+)?)\\s*(TB|TiB|GB|GiB|MB|MiB|KB|KiB|B)", 
        Pattern.CASE_INSENSITIVE
    )

    fun parseSize(title: String?): Long? {
        if (title.isNullOrBlank()) return null
        
        val matcher = sizeRegex.matcher(title)
        if (matcher.find()) {
            val amountStr = matcher.group(1)?.replace(",", ".") ?: return null
            val amount = amountStr.toDoubleOrNull() ?: return null
            val unit = matcher.group(2)?.uppercase() ?: return null
            
            val multiplier = when (unit) {
                "TB", "TIB" -> 1024L * 1024L * 1024L * 1024L
                "GB", "GIB" -> 1024L * 1024L * 1024L
                "MB", "MIB" -> 1024L * 1024L
                "KB", "KIB" -> 1024L
                "B" -> 1L
                else -> return null
            }
            
            return (amount * multiplier).toLong()
        }

        return null
    }
}