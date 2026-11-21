package com.example.peak.player

import com.example.peak.domain.model.AddonStream
import com.example.peak.domain.model.MediaType

/**
 * Thread-safe application-scoped singleton for transferring the selected AddonStream
 * from StreamSelectionScreen to PlayerScreen across navigation transitions.
 * Binds handoff state explicitly to target media identity (mediaId + mediaType).
 */
object StreamHandoffManager {

    data class HandoffEntry(
        val mediaId: String,
        val mediaType: MediaType,
        val stream: AddonStream,
        val season: Int?,
        val episode: Int?
    )

    @Volatile
    private var activeEntry: HandoffEntry? = null

    @Synchronized
    fun setStream(mediaId: String, mediaType: MediaType, season: Int? = null, episode: Int? = null, stream: AddonStream) {
        val cleanMediaId = mediaId.trim()
        if (cleanMediaId.isNotBlank()) {
            activeEntry = HandoffEntry(cleanMediaId, mediaType, stream, season, episode)
        }
    }

    @Synchronized
    fun getAndClearStream(mediaId: String, mediaType: MediaType): HandoffEntry? {
        val entry = activeEntry ?: return null
        return if (entry.mediaId.equals(mediaId.trim(), ignoreCase = true) && entry.mediaType == mediaType) {
            activeEntry = null
            entry
        } else {
            // Do not clear or return if media identity does not match
            null
        }
    }

    @Synchronized
    fun peekStream(mediaId: String, mediaType: MediaType): HandoffEntry? {
        val entry = activeEntry ?: return null
        return if (entry.mediaId.equals(mediaId.trim(), ignoreCase = true) && entry.mediaType == mediaType) {
            entry
        } else {
            null
        }
    }

    @Synchronized
    fun clear() {
        activeEntry = null
    }
}
