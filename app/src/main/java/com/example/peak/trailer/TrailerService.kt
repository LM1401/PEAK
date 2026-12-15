package com.example.peak.trailer

import android.util.Log
import com.example.peak.data.remote.api.TmdbApi
import com.example.peak.data.remote.dto.TmdbVideoResult
import com.example.peak.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "TrailerService"
private const val TMDB_TRAILER_DEFAULT_LANGUAGE = "en-US"
private val YOUTUBE_SOURCE_CACHE_TTL: Duration = Duration.ofHours(3)
private val YOUTUBE_VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
private const val MAX_YOUTUBE_CANDIDATES = 3
private const val MAX_TRAILER_VIDEO_HEIGHT = 1080

class TrailerService(
    private val tmdbApi: TmdbApi,
    private val inAppYouTubeExtractor: InAppYouTubeExtractor,
    private val clock: Clock = Clock.systemUTC()
) {
    private val cache = ConcurrentHashMap<String, CachedTrailerEntry>()
    private val youtubeSourceCache = ConcurrentHashMap<String, CachedTrailerPlaybackSource>()
    private val inFlightTmdbSources = ConcurrentHashMap<String, CompletableDeferred<TrailerPlaybackSource?>>()
    private val inFlightYoutubeSources = ConcurrentHashMap<String, CompletableDeferred<TrailerPlaybackSource?>>()

    fun isRateLimited(): Boolean = inAppYouTubeExtractor.isRateLimited()

    suspend fun getTrailerPlaybackSource(
        tmdbId: String?,
        mediaType: MediaType,
        language: String = TMDB_TRAILER_DEFAULT_LANGUAGE
    ): TrailerPlaybackSource? {
        val numericId = tmdbId?.toIntOrNull() ?: return null
        return getTrailerPlaybackSource(numericId, mediaType, language)
    }

    suspend fun getTrailerPlaybackSource(
        tmdbId: Int,
        mediaType: MediaType,
        language: String = TMDB_TRAILER_DEFAULT_LANGUAGE
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        val cacheKey = "$tmdbId|${mediaType.name}|$MAX_TRAILER_VIDEO_HEIGHT"

        getValidCachedMediaSource(cacheKey)?.let { entry ->
            return@withContext if (entry.isNegative) null else entry.playbackSource
        }

        deduplicateInFlight(inFlightTmdbSources, cacheKey) {
            getValidCachedMediaSource(cacheKey)?.let { entry ->
                return@deduplicateInFlight if (entry.isNegative) null else entry.playbackSource
            }

            try {
                val tmdbFetch = fetchTmdbVideosWithFallback(tmdbId, mediaType, language)
                val candidates = rankTmdbVideoCandidates(tmdbFetch.results)

                for (candidate in candidates.take(MAX_YOUTUBE_CANDIDATES)) {
                    if (inAppYouTubeExtractor.isRateLimited()) {
                        Log.w(TAG, "YouTube is rate limiting; stopping TMDB candidate loop")
                        break
                    }
                    val key = candidate.key?.trim().orEmpty()
                    if (key.isBlank()) continue

                    val youtubeUrl = "https://www.youtube.com/watch?v=$key"
                    val source = getTrailerPlaybackSourceFromYouTubeUrl(youtubeUrl)
                    if (source != null) {
                        cache[cacheKey] = CachedTrailerEntry(
                            playbackSource = source,
                            cachedAt = Instant.now(clock),
                            expiresAt = extractUrlExpireInstant(source),
                            isNegative = false
                        )
                        return@deduplicateInFlight source
                    }
                }

                // Only negative-cache if TMDB actually succeeded and YouTube is not rate-limiting.
                if (tmdbFetch.succeeded && !inAppYouTubeExtractor.isRateLimited()) {
                    cache[cacheKey] = CachedTrailerEntry(
                        playbackSource = null,
                        cachedAt = Instant.now(clock),
                        isNegative = true
                    )
                }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error fetching trailer for $mediaType/$tmdbId: ${e.message}", e)
                null
            }
        }
    }

    suspend fun getTrailerPlaybackSourceFromYouTubeKey(youtubeKey: String): TrailerPlaybackSource? {
        val trimmed = youtubeKey.trim()
        if (trimmed.isBlank()) return null
        return getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=$trimmed")
    }

    suspend fun getTrailerPlaybackSourceFromYouTubeUrl(
        youtubeUrl: String
    ): TrailerPlaybackSource? = withContext(Dispatchers.IO) {
        try {
            val youtubeKey = extractYouTubeVideoId(youtubeUrl)
            val sourceCacheKey = youtubeKey?.takeIf { it.isNotBlank() }?.let { "$it|$MAX_TRAILER_VIDEO_HEIGHT" }
                ?: return@withContext inAppYouTubeExtractor.extractPlaybackSource(youtubeUrl, MAX_TRAILER_VIDEO_HEIGHT)

            getValidCachedYoutubeSource(sourceCacheKey)?.let { cached ->
                return@withContext cached.copy(youtubeKey = youtubeKey)
            }

            deduplicateInFlight(inFlightYoutubeSources, sourceCacheKey) {
                getValidCachedYoutubeSource(sourceCacheKey)
                    ?: resolveYouTubeSource(youtubeUrl, sourceCacheKey)
            }?.copy(youtubeKey = youtubeKey)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting trailer from YouTube: ${e.message}", e)
            null
        }
    }

    private suspend fun deduplicateInFlight(
        map: ConcurrentHashMap<String, CompletableDeferred<TrailerPlaybackSource?>>,
        key: String,
        resolve: suspend () -> TrailerPlaybackSource?
    ): TrailerPlaybackSource? {
        while (true) {
            val pending = CompletableDeferred<TrailerPlaybackSource?>()
            val existing = map.putIfAbsent(key, pending)
            if (existing == null) {
                try {
                    return resolve().also { pending.complete(it) }
                } catch (e: Throwable) {
                    pending.completeExceptionally(e)
                    throw e
                } finally {
                    map.remove(key, pending)
                }
            }
            try {
                return existing.await()
            } catch (e: CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private suspend fun resolveYouTubeSource(
        youtubeUrl: String,
        sourceCacheKey: String
    ): TrailerPlaybackSource? {
        val localSource = inAppYouTubeExtractor.extractPlaybackSource(youtubeUrl, MAX_TRAILER_VIDEO_HEIGHT)
            ?: return null

        youtubeSourceCache[sourceCacheKey] = CachedTrailerPlaybackSource(
            playbackSource = localSource,
            cachedAt = Instant.now(clock),
            expiresAt = extractUrlExpireInstant(localSource)
        )
        return localSource
    }

    private suspend fun fetchTmdbVideosWithFallback(
        tmdbId: Int,
        mediaType: MediaType,
        language: String
    ): TmdbVideosFetchResult {
        val localized = fetchTmdbVideosOnce(tmdbId, mediaType, language)
        if (!localized.succeeded || localized.results.isNotEmpty() || language.isBlank()) {
            return localized
        }
        Log.d(TAG, "TMDB videos empty for $mediaType/$tmdbId ($language), retrying without language filter")
        return fetchTmdbVideosOnce(tmdbId, mediaType, language = null)
    }

    private suspend fun fetchTmdbVideosOnce(
        tmdbId: Int,
        mediaType: MediaType,
        language: String?
    ): TmdbVideosFetchResult {
        return try {
            val response = when (mediaType) {
                MediaType.MOVIE -> tmdbApi.getMovieVideos(movieId = tmdbId, language = language)
                MediaType.TV -> tmdbApi.getTvVideos(tvId = tmdbId, language = language)
            }
            TmdbVideosFetchResult(results = response.results, succeeded = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TMDB videos error ($mediaType/$tmdbId, lang=$language): ${e.message}")
            TmdbVideosFetchResult(results = emptyList(), succeeded = false)
        }
    }

    private fun getValidCachedMediaSource(cacheKey: String): CachedTrailerEntry? {
        val cached = cache[cacheKey] ?: return null
        if (cached.isNegative) return cached

        val now = Instant.now(clock)
        val expired = cached.expiresAt?.let { now.isAfter(it) }
            ?: (Duration.between(cached.cachedAt, now) > YOUTUBE_SOURCE_CACHE_TTL)

        if (!expired) return cached
        cache.remove(cacheKey, cached)
        return null
    }

    private fun getValidCachedYoutubeSource(sourceCacheKey: String): TrailerPlaybackSource? {
        val cached = youtubeSourceCache[sourceCacheKey] ?: return null
        val now = Instant.now(clock)
        val expired = cached.expiresAt?.let { now.isAfter(it) }
            ?: (Duration.between(cached.cachedAt, now) > YOUTUBE_SOURCE_CACHE_TTL)

        if (!expired) return cached.playbackSource
        youtubeSourceCache.remove(sourceCacheKey, cached)
        return null
    }

    fun clearCache() {
        cache.clear()
        youtubeSourceCache.clear()
    }

    private fun extractUrlExpireInstant(source: TrailerPlaybackSource): Instant? {
        val match = Regex("/expire/(\\d+)/").find(source.videoUrl) ?: return null
        val epoch = match.groupValues[1].toLongOrNull() ?: return null
        return Instant.ofEpochSecond(epoch)
    }

    private fun extractYouTubeVideoId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.matches(YOUTUBE_VIDEO_ID_REGEX)) return trimmed

        return runCatching {
            val uri = URI(trimmed)
            val host = uri.host?.lowercase()?.removePrefix("www.") ?: return@runCatching null
            when {
                host == "youtu.be" -> {
                    val id = uri.path?.trim('/')?.substringBefore('/')?.trim().orEmpty()
                    id.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                }
                host == "youtube.com" || host.endsWith(".youtube.com") -> {
                    val path = uri.path.orEmpty()
                    val query = uri.rawQuery.orEmpty()
                    if (path.startsWith("/watch")) {
                        query.split("&")
                            .asSequence()
                            .mapNotNull { entry ->
                                val index = entry.indexOf('=')
                                if (index <= 0) return@mapNotNull null
                                val key = entry.substring(0, index)
                                val value = entry.substring(index + 1)
                                if (key == "v") value else null
                            }
                            .firstOrNull { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                    } else {
                        val segments = path.trim('/').split("/")
                        val candidate = when (segments.firstOrNull()?.lowercase()) {
                            "embed", "shorts", "live" -> segments.getOrNull(1)
                            else -> null
                        }
                        candidate?.takeIf { it.matches(YOUTUBE_VIDEO_ID_REGEX) }
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private data class TmdbVideosFetchResult(
        val results: List<TmdbVideoResult>,
        val succeeded: Boolean
    )

    private data class CachedTrailerEntry(
        val playbackSource: TrailerPlaybackSource?,
        val cachedAt: Instant,
        val expiresAt: Instant? = null,
        val isNegative: Boolean
    )

    private data class CachedTrailerPlaybackSource(
        val playbackSource: TrailerPlaybackSource,
        val cachedAt: Instant,
        val expiresAt: Instant? = null
    )
}

internal fun rankTmdbVideoCandidates(results: List<TmdbVideoResult>): List<TmdbVideoResult> {
    return results
        .asSequence()
        .filter { (it.site ?: "").equals("YouTube", ignoreCase = true) }
        .filter { !it.key.isNullOrBlank() }
        .filter {
            val normalizedType = it.type?.trim()?.lowercase()
            normalizedType == "trailer" || normalizedType == "teaser"
        }
        .distinctBy { it.key }
        .sortedWith(
            compareBy<TmdbVideoResult> { videoTypePriority(it.type) }
                .thenBy { if (it.iso6391?.trim()?.equals("en", ignoreCase = true) == true) 0 else 1 }
                .thenBy { if (it.official == true) 0 else 1 }
                .thenByDescending { it.size ?: 0 }
                .thenByDescending { parsePublishedAtEpoch(it.publishedAt) }
        )
        .toList()
}

private fun videoTypePriority(type: String?): Int = when (type?.trim()?.lowercase()) {
    "trailer" -> 0
    "teaser" -> 1
    else -> 2
}

private fun parsePublishedAtEpoch(value: String?): Long {
    if (value.isNullOrBlank()) return Long.MIN_VALUE
    return runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(Long.MIN_VALUE)
}
