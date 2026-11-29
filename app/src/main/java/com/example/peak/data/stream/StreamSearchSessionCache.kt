package com.example.peak.data.stream

import com.example.peak.domain.model.AddonStreamProviderResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
        val stateFlow: MutableStateFlow<List<AddonStreamProviderResult>>,
        val producerJob: Job
    )

    private val cache = object : LinkedHashMap<StreamSearchKey, CacheEntry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<StreamSearchKey, CacheEntry>?): Boolean {
            if (size > maxEntries) {
                eldest?.value?.producerJob?.cancel()
                return true
            }
            return false
        }
    }

    @Synchronized
    fun getOrCreateSession(
        key: StreamSearchKey, 
        scope: CoroutineScope,
        fetchAction: suspend () -> Flow<AddonStreamProviderResult>
    ): Flow<List<AddonStreamProviderResult>> {
        cleanupExpired()
        val existing = cache[key]
        if (existing != null && (System.currentTimeMillis() - existing.timestamp) < ttlMillis) {
            return existing.stateFlow.asStateFlow()
        }

        existing?.producerJob?.cancel()

        val stateFlow = MutableStateFlow<List<AddonStreamProviderResult>>(emptyList())
        val producerJob = scope.launch {
            fetchAction().collect { result ->
                stateFlow.value = stateFlow.value + result
            }
        }
        cache[key] = CacheEntry(System.currentTimeMillis(), stateFlow, producerJob)

        return stateFlow.asStateFlow()
    }

    @Synchronized
    private fun cleanupExpired() {
        val now = System.currentTimeMillis()
        val iterator = cache.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.timestamp > ttlMillis) {
                entry.value.producerJob.cancel()
                iterator.remove()
            }
        }
    }
}