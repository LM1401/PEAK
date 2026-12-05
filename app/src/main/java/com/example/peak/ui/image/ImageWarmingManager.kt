package com.example.peak.ui.image

import android.content.Context
import coil.ImageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import java.util.concurrent.ConcurrentHashMap

/**
 * Manager responsible for pre-decoding images into memory.
 * Uses thread-safe in-flight tracking and direct MemoryCache verification.
 */
object ImageWarmingManager {

    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val inFlightDisposables = ConcurrentHashMap<String, coil.request.Disposable>()

    fun cancelWarming(movie: Movie, cancelBackdropOnly: Boolean = false) {
        val baseKey = "${movie.mediaType.name}_${movie.movieId}"
        val backdropKey = "${baseKey}_backdrop"
        
        inFlightDisposables.remove(backdropKey)?.dispose()
        inFlightKeys.remove(backdropKey)
        
        if (!cancelBackdropOnly) {
            inFlightDisposables.remove(baseKey)?.dispose()
            inFlightKeys.remove(baseKey)
        }
    }

    /**
     * Enqueues image requests to warm the memory cache using unified identity keys.
     */
    fun warm(
        context: Context,
        imageLoader: ImageLoader,
        movies: List<Movie>,
        warmBackdrops: Boolean = false
    ) {
        movies.forEach { movie ->
            val baseKey = "${movie.mediaType.name}_${movie.movieId}"
            val posterKey = baseKey
            val backdropKey = "${baseKey}_backdrop"

            // 1. WARM POSTER (Key: mediaType_movieId)
            if (movie.imageUrl.isNotBlank()) {
                val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(posterKey)) != null
                if (!isInMemory && inFlightKeys.add(posterKey)) {
                    try {
                        val request = ImageRequest.Builder(context)
                            .data(movie.imageUrl)
                            .memoryCacheKey(posterKey)
                            .diskCacheKey(posterKey)
                            .allowHardware(true)
                            .crossfade(false)
                            .listener(
                                onSuccess = { _, _ -> inFlightKeys.remove(posterKey); inFlightDisposables.remove(posterKey) },
                                onError = { _, _ -> inFlightKeys.remove(posterKey); inFlightDisposables.remove(posterKey) },
                                onCancel = { _ -> inFlightKeys.remove(posterKey); inFlightDisposables.remove(posterKey) }
                            )
                            .build()
                        inFlightDisposables[posterKey] = imageLoader.enqueue(request)
                    } catch (_: Throwable) {
                        inFlightKeys.remove(posterKey)
                        inFlightDisposables.remove(posterKey)
                    }
                }
            }

            // 2. WARM BACKDROP (Key: mediaType_movieId + "_backdrop")
            if (warmBackdrops && movie.backdropUrl.isNotBlank()) {
                val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(backdropKey)) != null
                if (!isInMemory && inFlightKeys.add(backdropKey)) {
                    try {
                        val request = ImageRequest.Builder(context)
                            .data(movie.backdropUrl)
                            .memoryCacheKey(backdropKey)
                            .diskCacheKey(backdropKey)
                            .allowHardware(true)
                            .crossfade(false)
                            .listener(
                                onSuccess = { _, _ -> inFlightKeys.remove(backdropKey); inFlightDisposables.remove(backdropKey) },
                                onError = { _, _ -> inFlightKeys.remove(backdropKey); inFlightDisposables.remove(backdropKey) },
                                onCancel = { _ -> inFlightKeys.remove(backdropKey); inFlightDisposables.remove(backdropKey) }
                            )
                            .build()
                        inFlightDisposables[backdropKey] = imageLoader.enqueue(request)
                    } catch (_: Throwable) {
                        inFlightKeys.remove(backdropKey)
                        inFlightDisposables.remove(backdropKey)
                    }
                }
            }

            // 3. WARM TITLE LOGO (Key: titleLogoUrl)
            if (movie.isEnriched) {
                warmLogo(context, imageLoader, movie.mediaType, movie.movieId, movie.titleLogoUrl)
            }
        }
    }

    /**
     * Warms only the title logo so focus enrichment can trigger it without repeating poster work.
     * Applies AutoTrimTransparentBordersTransformation with compound memory cache keys to ensure memory cache parity.
     */
    internal fun warmLogo(
        context: Context,
        imageLoader: ImageLoader,
        mediaType: MediaType,
        mediaId: String,
        logoUrl: String?
    ) {
        if (logoUrl.isNullOrBlank()) return

        val transformation = AutoTrimTransparentBordersTransformation()
        val logoMemoryKey = PeakImageLoader.getLogoMemoryCacheKey(logoUrl, transformation.cacheKey)

        val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(logoMemoryKey)) != null
        if (isInMemory) {
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.LOGO_WARM_MEMORY_CACHE_HIT,
                mediaType = mediaType,
                mediaId = mediaId,
                imageSource = HeroLogoTrace.ImageSource.MEMORY_CACHE
            )
            finishLogoWarm(logoMemoryKey)
        } else if (inFlightKeys.add(logoMemoryKey)) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(logoUrl)
                    .memoryCacheKey(logoMemoryKey)
                    .diskCacheKey(logoUrl)
                    .transformations(transformation)
                    .allowHardware(true)
                    .crossfade(false)
                    .listener(
                        onStart = { _ ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_STARTED,
                                mediaType = mediaType,
                                mediaId = mediaId
                            )
                        },
                        onSuccess = { _, result ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_SUCCEEDED,
                                mediaType = mediaType,
                                mediaId = mediaId,
                                imageSource = HeroLogoTrace.ImageSource.fromCoilName(result.dataSource.name)
                            )
                            finishLogoWarm(logoMemoryKey)
                        },
                        onError = { _, _ ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_FAILED,
                                mediaType = mediaType,
                                mediaId = mediaId
                            )
                            finishLogoWarm(logoMemoryKey)
                        },
                        onCancel = { _ ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_CANCELLED,
                                mediaType = mediaType,
                                mediaId = mediaId,
                                outcome = HeroLogoTrace.Outcome.CANCELLED
                            )
                            finishLogoWarm(logoMemoryKey)
                        }
                    )
                    .build()
                inFlightDisposables[logoMemoryKey] = imageLoader.enqueue(request)
            } catch (_: Throwable) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.LOGO_WARM_FAILED,
                    mediaType = mediaType,
                    mediaId = mediaId,
                    outcome = HeroLogoTrace.Outcome.FAILED
                )
                finishLogoWarm(logoMemoryKey)
            }
        }
    }

    private fun finishLogoWarm(logoKey: String) {
        inFlightKeys.remove(logoKey)
        inFlightDisposables.remove(logoKey)
    }

    /**
     * Warms a lightweight 640x400 card backdrop specifically for expanded card focus (320dp x 200dp at 2x resolution).
     * Uses memory/disk cache key: "${mediaType.name}_${mediaId}_card_backdrop".
     */
    internal fun warmCardBackdrop(
        context: Context,
        imageLoader: ImageLoader,
        mediaType: MediaType,
        mediaId: String,
        backdropUrl: String?
    ) {
        if (backdropUrl.isNullOrBlank()) return

        val cardBackdropKey = "${mediaType.name}_${mediaId}_card_backdrop"
        val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(cardBackdropKey)) != null

        if (!isInMemory && inFlightKeys.add(cardBackdropKey)) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .memoryCacheKey(cardBackdropKey)
                    .diskCacheKey(cardBackdropKey)
                    .size(640, 400)
                    .allowHardware(true)
                    .crossfade(false)
                    .listener(
                        onSuccess = { _, _ -> finishLogoWarm(cardBackdropKey) },
                        onError = { _, _ -> finishLogoWarm(cardBackdropKey) },
                        onCancel = { _ -> finishLogoWarm(cardBackdropKey) }
                    )
                    .build()
                inFlightDisposables[cardBackdropKey] = imageLoader.enqueue(request)
            } catch (_: Throwable) {
                finishLogoWarm(cardBackdropKey)
            }
        }
    }
}
