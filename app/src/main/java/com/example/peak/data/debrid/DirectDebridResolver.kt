package com.example.peak.data.debrid

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

    data class ResolveKey(
        val streamUrl: String,
        val season: Int?,
        val episode: Int?,
        val fileIdx: Int?
    )

    private val resolvedCache = object : LinkedHashMap<ResolveKey, CachedLink>(maxCacheSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ResolveKey, CachedLink>?): Boolean {
            return size > maxCacheSize
        }
    }

    private val inFlightResolves = mutableMapOf<ResolveKey, Deferred<String?>>()
    private val inFlightMapMutex = Mutex()
    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeTorrentRefs = mutableMapOf<String, Int>()
    private val activeTorrentsMutex = Mutex()

    suspend fun resolveStream(
        streamUrl: String, 
        forceRefresh: Boolean = false,
        season: Int? = null,
        episode: Int? = null,
        fileIdx: Int? = null
    ): String? {
        val now = System.currentTimeMillis()
        val key = ResolveKey(streamUrl, season, episode, fileIdx)

        if (!forceRefresh) {
            synchronized(resolvedCache) {
                val cached = resolvedCache[key]
                if (cached != null && now - cached.timestamp < ttlMillis) {
                    return cached.url
                }
            }
        }

        val deferred = inFlightMapMutex.withLock {
            val existing = inFlightResolves[key]
            if (existing != null) {
                existing
            } else {
                val newDeferred = resolverScope.async {
                    var resolved: String? = null
                    try {
                        var cacheHit: String? = null
                        if (!forceRefresh) {
                            synchronized(resolvedCache) {
                                val cached = resolvedCache[key]
                                if (cached != null && System.currentTimeMillis() - cached.timestamp < ttlMillis) {
                                    cacheHit = cached.url
                                }
                            }
                        }
                        resolved = cacheHit ?: performResolve(streamUrl, season, episode, fileIdx)
                        
                        if (resolved != null) {
                            synchronized(resolvedCache) {
                                resolvedCache[key] = CachedLink(resolved, System.currentTimeMillis())
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } finally {
                        inFlightMapMutex.withLock {
                            if (inFlightResolves[key] === this) {
                                inFlightResolves.remove(key)
                            }
                        }
                    }

                    resolved
                }
                inFlightResolves[key] = newDeferred
                newDeferred
            }
        }

        return deferred.await()
    }

    private suspend fun performResolve(streamUrl: String, season: Int?, episode: Int?, fileIdx: Int?): String? {
        val apiKey = settingsRepository.realDebridApiKey.value
        if (apiKey.isNullOrBlank()) {
            return null
        }
        val auth = "Bearer $apiKey"

        return try {
            if (streamUrl.startsWith("magnet:", ignoreCase = true)) {
                // Determine if we should create it
                var lookupSucceeded = false
                val existingTorrents = try {
                    val list = rdApi.getTorrents(auth)
                    lookupSucceeded = true
                    list
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emptyList()
                }

                val magnetHash = streamUrl.substringAfter("urn:btih:").substringBefore("&").lowercase()
                val existingMatch = existingTorrents.find { it.hash.lowercase() == magnetHash }
                
                val torrentId = if (existingMatch != null) {
                    existingMatch.id
                } else {
                    val addResponse = rdApi.addMagnet(auth, streamUrl)
                    addResponse.id
                }
                
                val isFirstLocalRef = activeTorrentsMutex.withLock {
                    val count = activeTorrentRefs.getOrDefault(torrentId, 0)
                    activeTorrentRefs[torrentId] = count + 1
                    count == 0
                }
                val ownedByPeak = lookupSucceeded && existingMatch == null

                var success = false
                try {
                    // 2. Poll until we can select files
                    var currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                    
                    var selectionRetries = 0
                    while (currentInfo.status == "magnet_conversion" && selectionRetries < 15) {
                        kotlinx.coroutines.delay(2000)
                        currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                        selectionRetries++
                    }

                    var selectedFileId: String? = null
                    if (currentInfo.status == "waiting_files_selection") {
                        val debridFiles = currentInfo.files.map { f -> DebridFile(f.id.toString(), f.path, f.bytes) }
                        val selectedFile = DebridFileSelection.selectBestFile(debridFiles, season, episode, fileIdx)
                            ?: throw Exception("No suitable video file found in torrent")
                        selectedFileId = selectedFile.id

                        rdApi.selectFiles(auth, torrentId, selectedFile.id)
                        currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                    } else if (currentInfo.status == "downloaded") {
                        // If it was instantly downloaded (cached), try to figure out which file to grab if multiple.
                        val debridFiles = currentInfo.files.filter { it.selected == 1 }.map { f -> DebridFile(f.id.toString(), f.path, f.bytes) }
                        val selectedFile = DebridFileSelection.selectBestFile(debridFiles, season, episode, fileIdx)
                            ?: throw Exception("No suitable video file found in cached torrent")
                        selectedFileId = selectedFile.id
                    }

                    // 3. Poll until downloaded (cached should be instant, but just in case)
                    var retries = 0
                    while (currentInfo.status in listOf("queued", "downloading", "compressing", "uploading") && retries < 60) {
                        kotlinx.coroutines.delay(3000)
                        currentInfo = rdApi.getTorrentInfo(auth, torrentId)
                        retries++
                    }

                    if (currentInfo.status in listOf("magnet_error", "virus", "dead", "error")) {
                        throw Exception("Torrent failed: ${currentInfo.status}")
                    }
                    if (currentInfo.status != "downloaded") {
                        throw Exception("Torrent failed or timed out: ${currentInfo.status}")
                    }

                    if (selectedFileId == null) {
                        throw Exception("No video file was selected during torrent resolution")
                    }

                    val selectedFiles = currentInfo.files.filter { it.selected == 1 }
                    val linkIndex = selectedFiles.indexOfFirst { it.id.toString() == selectedFileId }
                    
                    if (linkIndex < 0) {
                        throw Exception("Selected file was not found in Real-Debrid selected-file list")
                    }
                    
                    if (currentInfo.links.isEmpty()) {
                        throw Exception("No download link generated by Real-Debrid")
                    }
                    val rawLink = currentInfo.links.getOrNull(linkIndex)
                        ?: throw Exception("Download link index $linkIndex out of bounds for links size ${currentInfo.links.size}")

                    // 4. Unrestrict Link
                    val unrestrictResponse = rdApi.unrestrictLink(auth, rawLink)
                    success = true
                    unrestrictResponse.download
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw e
                } finally {
                    val shouldDelete = activeTorrentsMutex.withLock {
                        val count = activeTorrentRefs.getOrDefault(torrentId, 1) - 1
                        if (count <= 0) {
                            activeTorrentRefs.remove(torrentId)
                            ownedByPeak && isFirstLocalRef && !success
                        } else {
                            activeTorrentRefs[torrentId] = count
                            false
                        }
                    }
                    if (shouldDelete) {
                        withContext(NonCancellable) {
                            try { 
                                kotlinx.coroutines.withTimeout(5_000L) {
                                    rdApi.deleteTorrent(auth, torrentId) 
                                }
                            } catch (cleanupEx: Exception) { 
                                cleanupEx.printStackTrace() 
                            }
                        }
                    }
                }
            } else {
                // Try to unrestrict normal link
                val response = rdApi.unrestrictLink(auth, streamUrl)
                response.download
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}