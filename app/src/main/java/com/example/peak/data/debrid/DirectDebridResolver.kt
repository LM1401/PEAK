package com.example.peak.data.debrid

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.LinkedHashMap
import kotlin.time.Duration.Companion.minutes

class DirectDebridResolver {
    private val ttlMillis = 15.minutes.inWholeMilliseconds
    private val maxCacheSize = 100

    private data class CachedLink(
        val url: String,
        val timestamp: Long
    )

    private val resolvedCache = object : LinkedHashMap<String, CachedLink>(maxCacheSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedLink>?): Boolean {
            return size > maxCacheSize
        }
    }

    private val inFlightResolves = mutableMapOf<String, Mutex>()
    private val inFlightMapMutex = Mutex()

    suspend fun resolveStream(streamUrl: String, forceRefresh: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            synchronized(resolvedCache) {
                val cached = resolvedCache[streamUrl]
                if (cached != null && now - cached.timestamp < ttlMillis) {
                    return cached.url
                }
            }
        }

        val mutex = inFlightMapMutex.withLock {
            inFlightResolves.getOrPut(streamUrl) { Mutex() }
        }

        return mutex.withLock {
            if (!forceRefresh) {
                synchronized(resolvedCache) {
                    val cached = resolvedCache[streamUrl]
                    if (cached != null && now - cached.timestamp < ttlMillis) {
                        return cached.url
                    }
                }
            }

            val resolved = performResolve(streamUrl)

            if (resolved != null) {
                synchronized(resolvedCache) {
                    resolvedCache[streamUrl] = CachedLink(resolved, System.currentTimeMillis())
                }
            }

            inFlightMapMutex.withLock {
                inFlightResolves.remove(streamUrl)
            }

            resolved
        }
    }

    private suspend fun performResolve(streamUrl: String): String? {
        // TODO: Implement actual Real-Debrid clientResolve / torrent resolution logic
        // This is a placeholder for the actual implementation
        return streamUrl
    }
}