package com.example.peak.data.debrid

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.LinkedHashMap
import kotlin.time.Duration.Companion.minutes

class DirectDebridResolver(
    private val rdApi: com.example.peak.data.remote.api.RdApi,
    private val settingsRepository: com.example.peak.data.repository.SettingsRepository
) {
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

    suspend fun resolveStream(
        streamUrl: String, 
        forceRefresh: Boolean = false,
        season: Int? = null,
        episode: Int? = null,
        fileIdx: Int? = null
    ): String? {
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

            val resolved = try {
                performResolve(streamUrl, season, episode, fileIdx)
            } finally {
                inFlightMapMutex.withLock {
                    inFlightResolves.remove(streamUrl)
                }
            }

            if (resolved != null) {
                synchronized(resolvedCache) {
                    resolvedCache[streamUrl] = CachedLink(resolved, System.currentTimeMillis())
                }
            }

            resolved
        }
    }

    private suspend fun performResolve(streamUrl: String, season: Int?, episode: Int?, fileIdx: Int?): String? {
        val apiKey = settingsRepository.realDebridApiKey.value
        if (apiKey.isNullOrBlank()) {
            return null
        }
        val auth = "Bearer $apiKey"

        return try {
            if (streamUrl.startsWith("magnet:", ignoreCase = true)) {
                // 1. Add Magnet
                val addResponse = rdApi.addMagnet(auth, streamUrl)
                val torrentId = addResponse.id

                try {
                    // 2. Get Torrent Info to see if it's cached and get files
                    val info = rdApi.getTorrentInfo(auth, torrentId)
                    
                    val debridFiles = info.files.map { f -> DebridFile(f.id.toString(), f.path, f.bytes) }
                    val selectedFile = DebridFileSelection.selectBestFile(debridFiles, season, episode, fileIdx)
                        ?: throw Exception("No suitable video file found in torrent")

                    // 3. Select file
                    rdApi.selectFiles(auth, torrentId, selectedFile.id)

                    // 4. Poll until downloaded (cached should be instant, but just in case)
                    var currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                    var retries = 0
                    while (currentInfo.status != "downloaded" && retries < 5) {
                        kotlinx.coroutines.delay(2000)
                        currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                        retries++
                    }

                    if (currentInfo.status != "downloaded") {
                        throw Exception("Torrent not cached/downloaded in time: ${currentInfo.status}")
                    }

                    // Find the download link corresponding to our selected file
                    // The order of links matches the order of selected files
                    val linkIndex = currentInfo.files.filter { it.selected == 1 }.indexOfFirst { it.id.toString() == selectedFile.id }
                    val rawLink = currentInfo.links.getOrNull(if (linkIndex >= 0) linkIndex else 0)
                        ?: throw Exception("No download link generated")

                    // 5. Unrestrict Link
                    val unrestrictResponse = rdApi.unrestrictLink(auth, rawLink)
                    unrestrictResponse.download
                } catch (e: Exception) {
                    // Cleanup torrent on failure
                    try {
                        rdApi.deleteTorrent(auth, torrentId)
                    } catch (cleanupEx: Exception) {
                        cleanupEx.printStackTrace()
                    }
                    throw e
                }
            } else {
                // Try to unrestrict normal link
                val response = rdApi.unrestrictLink(auth, streamUrl)
                response.download
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}