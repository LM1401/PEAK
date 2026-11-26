package com.example.peak.data.addon

object AddonHelper {
    fun canonicalizeAddonUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        val qIndex = trimmed.indexOf('?')
        val path = if (qIndex >= 0) trimmed.substring(0, qIndex) else trimmed
        val query = if (qIndex >= 0) trimmed.substring(qIndex) else ""
        val cleanPath = if (path.endsWith("/manifest.json", ignoreCase = true)) {
            path.dropLast("/manifest.json".length).trimEnd('/')
        } else {
            path.trimEnd('/')
        }
        return cleanPath + query
    }

    fun sanitizeProxyHeaders(raw: Map<String, String>?): Map<String, String>? {
        if (raw.isNullOrEmpty()) return null
        return raw.entries
            .mapNotNull { (k, v) ->
                val key = k.trim()
                val value = v.trim()
                if (key.isEmpty() || value.isEmpty() || key.equals("Range", ignoreCase = true)) null
                else key to value
            }
            .toMap()
            .takeIf { it.isNotEmpty() }
    }
}
