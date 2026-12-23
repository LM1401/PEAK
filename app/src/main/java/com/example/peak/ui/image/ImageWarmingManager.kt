package com.example.peak.ui.image

import android.content.Context
import coil.ImageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Manager responsible for pre-decoding images into memory.
 * Uses thread-safe in-flight tracking, Dispatchers.IO orchestration, and direct MemoryCache verification.
 */
object ImageWarmingManager {

    private val warmingScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightKeys = ConcurrentHashMap.newKeySet<String>()
    private val inFlightDisposables = ConcurrentHashMap<String, coil.request.Disposable>()
    private val inFlightJobs = ConcurrentHashMap<String, Job>()
    private val SHARED_TRANSFORMATION = LogoLegibilityTransformation()
    private val STUDIO_LOGO_TRANSFORMATION = LogoLegibilityTransformation(liftDarkInkOnColoredLogos = true)
    private const val STUDIO_LOGO_WIDTH_PX = 360
    private const val STUDIO_LOGO_HEIGHT_PX = 68

    fun cancelWarming(movie: Movie, cancelBackdropOnly: Boolean = false) {
        val baseKey = "${movie.mediaType.name}_${movie.movieId}"
        val backdropKey = "${baseKey}_backdrop"
        val cardBackdropKey = "${baseKey}_card_backdrop"

        inFlightJobs.remove(backdropKey)?.cancel()
        inFlightDisposables.remove(backdropKey)?.dispose()
        inFlightKeys.remove(backdropKey)

        inFlightJobs.remove(cardBackdropKey)?.cancel()
        inFlightDisposables.remove(cardBackdropKey)?.dispose()
        inFlightKeys.remove(cardBackdropKey)

        if (!cancelBackdropOnly) {
            inFlightJobs.remove(baseKey)?.cancel()
            inFlightDisposables.remove(baseKey)?.dispose()
            inFlightKeys.remove(baseKey)
        }
    }

    fun warmSingle(
        context: Context,
        imageLoader: ImageLoader,
        movie: Movie,
        warmBackdrops: Boolean = false
    ) {
        val appContext = context.applicationContext ?: context
        warmingScope.launch {
            warmSingleOnIo(appContext, imageLoader, movie, warmBackdrops)
        }
    }

    private fun warmSingleOnIo(
        context: Context,
        imageLoader: ImageLoader,
        movie: Movie,
        warmBackdrops: Boolean
    ) {
        val baseKey = "${movie.mediaType.name}_${movie.movieId}"
        val posterKey = baseKey
        val backdropKey = "${baseKey}_backdrop"

        if (movie.imageUrl.isNotBlank()) {
            val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(posterKey)) != null
            if (!isInMemory && inFlightKeys.add(posterKey)) {
                try {
                    val request = ImageRequest.Builder(context)
                        .data(movie.imageUrl)
                        .memoryCacheKey(posterKey)
                        .diskCacheKey(posterKey)
                        .size(290, 400)
                        .allowHardware(true)
                        .crossfade(false)
                        .listener(
                            onSuccess = { _, _ -> finishKey(posterKey) },
                            onError = { _, _ -> finishKey(posterKey) },
                            onCancel = { _ -> finishKey(posterKey) }
                        )
                        .build()
                    inFlightDisposables[posterKey] = imageLoader.enqueue(request)
                } catch (_: Throwable) {
                    finishKey(posterKey)
                }
            }
        }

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
                            onSuccess = { _, _ -> finishKey(backdropKey) },
                            onError = { _, _ -> finishKey(backdropKey) },
                            onCancel = { _ -> finishKey(backdropKey) }
                        )
                        .build()
                    inFlightDisposables[backdropKey] = imageLoader.enqueue(request)
                } catch (_: Throwable) {
                    finishKey(backdropKey)
                }
            }
        }

        if (movie.isEnriched) {
            warmLogoOnIo(context, imageLoader, movie.mediaType, movie.movieId, movie.titleLogoUrl)
        }
        if (!movie.studioLogoUrl.isNullOrBlank()) {
            warmStudioLogoOnIo(context, imageLoader, movie.studioLogoUrl)
        }
    }

    /**
     * Enqueues image requests to warm the memory cache using unified identity keys on Dispatchers.IO.
     */
    fun warm(
        context: Context,
        imageLoader: ImageLoader,
        movies: List<Movie>,
        warmBackdrops: Boolean = false
    ) {
        if (movies.isEmpty()) return
        val appContext = context.applicationContext ?: context
        val snapshot = movies.toList()
        warmingScope.launch {
            snapshot.forEach { warmSingleOnIo(appContext, imageLoader, it, warmBackdrops) }
        }
    }

    /**
     * Warms only the title logo so focus enrichment can trigger it without repeating poster work.
     * Applies LogoLegibilityTransformation with compound memory cache keys to ensure memory cache parity.
     */
    internal fun warmLogo(
        context: Context,
        imageLoader: ImageLoader,
        mediaType: MediaType,
        mediaId: String,
        logoUrl: String?,
        studioLogoUrl: String? = null
    ) {
        val hasTitleLogo = !logoUrl.isNullOrBlank()
        val hasStudioLogo = !studioLogoUrl.isNullOrBlank()
        if (!hasTitleLogo && !hasStudioLogo) return
        val appContext = context.applicationContext ?: context
        if (hasTitleLogo) {
            val logoMemoryKey = PeakImageLoader.getLogoMemoryCacheKey(logoUrl, SHARED_TRANSFORMATION.cacheKey)
            val job = warmingScope.launch {
                warmLogoOnIo(appContext, imageLoader, mediaType, mediaId, logoUrl)
            }
            inFlightJobs[logoMemoryKey] = job
        }
        if (hasStudioLogo) {
            warmStudioLogo(appContext, imageLoader, studioLogoUrl)
        }
    }

    internal fun warmStudioLogo(
        context: Context,
        imageLoader: ImageLoader,
        studioLogoUrl: String?
    ) {
        if (studioLogoUrl.isNullOrBlank()) return
        val appContext = context.applicationContext ?: context
        val studioMemoryKey = PeakImageLoader.getLogoMemoryCacheKey(
            studioLogoUrl,
            STUDIO_LOGO_TRANSFORMATION.cacheKey
        )
        val job = warmingScope.launch {
            warmStudioLogoOnIo(appContext, imageLoader, studioLogoUrl)
        }
        inFlightJobs[studioMemoryKey] = job
    }

    private fun warmStudioLogoOnIo(
        context: Context,
        imageLoader: ImageLoader,
        studioLogoUrl: String?
    ) {
        if (studioLogoUrl.isNullOrBlank()) return
        val studioMemoryKey = PeakImageLoader.getLogoMemoryCacheKey(
            studioLogoUrl,
            STUDIO_LOGO_TRANSFORMATION.cacheKey
        )
        val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(studioMemoryKey)) != null
        if (isInMemory) {
            finishKey(studioMemoryKey)
        } else if (inFlightKeys.add(studioMemoryKey)) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(studioLogoUrl)
                    .memoryCacheKey(studioMemoryKey)
                    .diskCacheKey(studioLogoUrl)
                    .size(STUDIO_LOGO_WIDTH_PX, STUDIO_LOGO_HEIGHT_PX)
                    .transformations(STUDIO_LOGO_TRANSFORMATION)
                    .allowHardware(true)
                    .crossfade(false)
                    .listener(
                        onSuccess = { _, _ -> finishKey(studioMemoryKey) },
                        onError = { _, _ -> finishKey(studioMemoryKey) },
                        onCancel = { _ -> finishKey(studioMemoryKey) }
                    )
                    .build()
                inFlightDisposables[studioMemoryKey] = imageLoader.enqueue(request)
            } catch (_: Throwable) {
                finishKey(studioMemoryKey)
            }
        }
    }

    private fun warmLogoOnIo(
        context: Context,
        imageLoader: ImageLoader,
        mediaType: MediaType,
        mediaId: String,
        logoUrl: String?
    ) {
        if (logoUrl.isNullOrBlank()) return

        val logoMemoryKey = PeakImageLoader.getLogoMemoryCacheKey(logoUrl, SHARED_TRANSFORMATION.cacheKey)

        val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(logoMemoryKey)) != null
        if (isInMemory) {
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.LOGO_WARM_MEMORY_CACHE_HIT,
                mediaType = mediaType,
                mediaId = mediaId,
                imageSource = HeroLogoTrace.ImageSource.MEMORY_CACHE
            )
            finishKey(logoMemoryKey)
        } else if (inFlightKeys.add(logoMemoryKey)) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(logoUrl)
                    .memoryCacheKey(logoMemoryKey)
                    .diskCacheKey(logoUrl)
                    .transformations(SHARED_TRANSFORMATION)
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
                            finishKey(logoMemoryKey)
                        },
                        onError = { _, _ ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_FAILED,
                                mediaType = mediaType,
                                mediaId = mediaId
                            )
                            finishKey(logoMemoryKey)
                        },
                        onCancel = { _ ->
                            HeroLogoTrace.record(
                                event = HeroLogoTrace.Event.LOGO_WARM_CANCELLED,
                                mediaType = mediaType,
                                mediaId = mediaId,
                                outcome = HeroLogoTrace.Outcome.CANCELLED
                            )
                            finishKey(logoMemoryKey)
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
                finishKey(logoMemoryKey)
            }
        }
    }

    private fun finishKey(key: String) {
        inFlightJobs.remove(key)
        inFlightKeys.remove(key)
        inFlightDisposables.remove(key)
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
        val appContext = context.applicationContext ?: context
        val cardBackdropKey = "${mediaType.name}_${mediaId}_card_backdrop"

        inFlightJobs[cardBackdropKey]?.cancel()
        val job = warmingScope.launch {
            val isInMemory = imageLoader.memoryCache?.get(MemoryCache.Key(cardBackdropKey)) != null

            if (!isInMemory && inFlightKeys.add(cardBackdropKey)) {
                try {
                    val request = ImageRequest.Builder(appContext)
                        .data(backdropUrl)
                        .memoryCacheKey(cardBackdropKey)
                        .diskCacheKey(cardBackdropKey)
                        .size(640, 400)
                        .allowHardware(true)
                        .crossfade(false)
                        .listener(
                            onSuccess = { _, _ -> finishKey(cardBackdropKey) },
                            onError = { _, _ -> finishKey(cardBackdropKey) },
                            onCancel = { _ -> finishKey(cardBackdropKey) }
                        )
                        .build()
                    inFlightDisposables[cardBackdropKey] = imageLoader.enqueue(request)
                } catch (_: Throwable) {
                    finishKey(cardBackdropKey)
                }
            }
        }
        inFlightJobs[cardBackdropKey] = job
    }
}
