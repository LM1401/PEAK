package com.example.peak.data.stream

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.security.MessageDigest
import java.util.LinkedHashMap
import kotlin.time.Duration.Companion.minutes

data class StreamSearchKey(
    val profileId: String,
    val type: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val configHash: String
) {
    companion object {
        fun createHash(addonConfigs: String, debridConfig: String): String {
            val input = "$addonConfigs|$debridConfig"
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

class StreamSearchSessionCache {
    private val maxEntries = 12
    private val ttlMillis = 15.minutes.inWholeMilliseconds

    private data class CacheEntry(
        val timestamp: Long,
        val channel: Channel<List<com.example.peak.domain.model.AddonStream>>
    )

    private val cache = object : LinkedHashMap<StreamSearchKey, CacheEntry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StreamSearchKey, CacheEntry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun getOrCreateSession(key: StreamSearchKey, fetchAction: (Channel<List<com.example.peak.domain.model.AddonStream>>) -> Unit): Flow<List<com.example.peak.domain.model.AddonStream>> {
        cleanupExpired()
        val existing = cache[key]
        if (existing != null && (System.currentTimeMillis() - existing.timestamp) < ttlMillis) {
            return existing.channel.receiveAsFlow()
        }

        val channel = Channel<List<com.example.peak.domain.model.AddonStream>>(Channel.UNLIMITED)
        cache[key] = CacheEntry(System.currentTimeMillis(), channel)

        fetchAction(channel)

        return channel.receiveAsFlow()
    }

    @Synchronized
    private fun cleanupExpired() {
        val now = System.currentTimeMillis()
        val iterator = cache.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.timestamp > ttlMillis) {
                entry.value.channel.close()
                iterator.remove()
            }
        }
    }
}