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

    private val inFlightResolves = mutableMapOf<String, Deferred<String?>>()
    private val inFlightMapMutex = Mutex()
    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        val deferred = inFlightMapMutex.withLock {
            val existing = inFlightResolves[streamUrl]
            if (existing != null) {
                existing
            } else {
                val newDeferred = resolverScope.async {
                    val resolved = try {
                        if (!forceRefresh) {
                            synchronized(resolvedCache) {
                                val cached = resolvedCache[streamUrl]
                                if (cached != null && System.currentTimeMillis() - cached.timestamp < ttlMillis) {
                                    return@async cached.url
                                }
                            }
                        }
                        performResolve(streamUrl, season, episode, fileIdx)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } finally {
                        inFlightMapMutex.withLock {
                            if (inFlightResolves[streamUrl] === this) {
                                inFlightResolves.remove(streamUrl)
                            }
                        }
                    }

                    if (resolved != null) {
                        synchronized(resolvedCache) {
                            resolvedCache[streamUrl] = CachedLink(resolved, System.currentTimeMillis())
                        }
                    }

                    resolved
                }
                inFlightResolves[streamUrl] = newDeferred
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
                // 1. Add Magnet
                val addResponse = rdApi.addMagnet(auth, streamUrl)
                val torrentId = addResponse.id
                val created = true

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

                    val selectedFiles = currentInfo.files.filter { it.selected == 1 }
                    val linkIndex = if (selectedFileId != null) {
                        selectedFiles.indexOfFirst { it.id.toString() == selectedFileId }
                    } else {
                        0
                    }
                    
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
                    unrestrictResponse.download
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // Cleanup torrent on failure if we created it
                    try { if (created) rdApi.deleteTorrent(auth, torrentId) } catch (cleanupEx: Exception) { cleanupEx.printStackTrace() }
                    throw e
                } catch (e: Exception) {
                    try { if (created) rdApi.deleteTorrent(auth, torrentId) } catch (cleanupEx: Exception) { cleanupEx.printStackTrace() }
                    throw e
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