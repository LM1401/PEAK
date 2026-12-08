package com.example.peak.ui.image

import android.app.ActivityManager
import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision

/**
 * Singleton ImageLoader provider for optimized TV caching.
 */
object PeakImageLoader {
    private var instance: ImageLoader? = null

    @Synchronized
    fun getInstance(context: Context): ImageLoader {
        if (instance == null) {
            val appContext = context.applicationContext
            val okHttpClient = okhttp3.OkHttpClient.Builder()
                .dispatcher(okhttp3.Dispatcher().apply {
                    maxRequestsPerHost = 15
                })
                .build()

            val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val cachePercent = if (activityManager != null) {
                val memoryInfo = ActivityManager.MemoryInfo()
                activityManager.getMemoryInfo(memoryInfo)
                val totalRamMb = memoryInfo.totalMem / (1024L * 1024L)
                when {
                    totalRamMb <= 2048L -> 0.15
                    totalRamMb <= 3072L -> 0.20
                    else -> 0.25
                }
            } else {
                0.25
            }

            instance = ImageLoader.Builder(appContext)
                .okHttpClient(okHttpClient)
                .memoryCache {
                    MemoryCache.Builder(appContext)
                        .maxSizePercent(cachePercent)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(appContext.cacheDir.resolve("image_cache"))
                        .maxSizePercent(0.05)
                        .minimumMaxSizeBytes(256 * 1024 * 1024L) // 256MB
                        .build()
                }
                // TV Optimizations
                .allowHardware(true)
                .allowRgb565(true)
                .precision(Precision.INEXACT)
                .bitmapFactoryMaxParallelism(4)
                .crossfade(false)
                .build()
        }
        return instance!!
    }

    /**
     * Helper to construct unified compound memory cache keys for title logos with transformations.
     * Ensures memory cache parity between ImageWarmingManager and CinematicTitleView.
     */
    fun getLogoMemoryCacheKey(logoUrl: String, transformationKey: String): String {
        return "${logoUrl}_$transformationKey"
    }

    /**
     * Helper to build a standard, cached ImageRequest.
     * Ensures memory and disk cache policies are explicitly enabled.
     */
    fun buildRequest(
        context: Context,
        url: String?,
        memoryCacheKey: String? = null,
        diskCacheKey: String? = null
    ): ImageRequest {
        val safeUrl = url?.takeIf { it.isNotBlank() } ?: ""
        return ImageRequest.Builder(context)
            .data(safeUrl)
            .apply {
                if (!memoryCacheKey.isNullOrBlank()) memoryCacheKey(memoryCacheKey)
                if (!diskCacheKey.isNullOrBlank()) diskCacheKey(diskCacheKey)
            }
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    }
}
