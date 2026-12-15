package com.example.peak

import android.content.Context
import com.example.peak.data.remote.retrofit.RetrofitInstance
import com.example.peak.data.repository.MovieRepositoryImpl
import com.example.peak.data.repository.ContinueWatchingRepository
import com.example.peak.data.continuewatching.ContinueWatchingStorage
import com.example.peak.domain.repository.MovieRepository

/**
 * A lightweight Service Locator to ensure singletons for expensive dependencies.
 * This avoids unnecessary object reconstruction across compositions.
 */
object PeakDependencyProvider {

    @Volatile
    private var appContext: Context? = null
    private var movieRepository: MovieRepository? = null
    private var continueWatchingRepository: ContinueWatchingRepository? = null
    private var watchlistRepository: com.example.peak.data.repository.WatchlistRepository? = null

    fun getMovieRepository(context: Context): MovieRepository {
        val appCtx = context.applicationContext
        appContext = appCtx
        return movieRepository ?: synchronized(this) {
            val appCtx = context.applicationContext
            val altLogoProvider = com.example.peak.data.provider.TraktLogoProviderImpl(getTraktApi())
            val imageLoader = com.example.peak.ui.image.PeakImageLoader.getInstance(appCtx)
            movieRepository ?: MovieRepositoryImpl(
                api = RetrofitInstance.api,
                alternativeLogoProvider = altLogoProvider,
                context = appCtx,
                imageLoader = imageLoader
            ).also { movieRepository = it }
        }
    }

    fun getContinueWatchingRepository(context: Context): ContinueWatchingRepository {
        return continueWatchingRepository ?: synchronized(this) {
            continueWatchingRepository ?: ContinueWatchingRepository(
                ContinueWatchingStorage(context.applicationContext)
            ).also { continueWatchingRepository = it }
        }
    }

    fun getWatchlistRepository(context: Context): com.example.peak.data.repository.WatchlistRepository {
        return watchlistRepository ?: synchronized(this) {
            watchlistRepository ?: com.example.peak.data.repository.WatchlistRepository(
                com.example.peak.data.watchlist.WatchlistStorage(context.applicationContext)
            ).also { watchlistRepository = it }
        }
    }

    fun getRandomSelectionRepository(context: Context): com.example.peak.domain.repository.RandomSelectionRepository {
        return com.example.peak.data.repository.RandomSelectionRepositoryImpl(
            RetrofitInstance.api,
            getContinueWatchingRepository(context)
        )
    }

    private var settingsRepository: com.example.peak.data.repository.SettingsRepository? = null

    fun getSettingsRepository(context: Context): com.example.peak.data.repository.SettingsRepository {
        return settingsRepository ?: synchronized(this) {
            settingsRepository ?: com.example.peak.data.repository.SettingsRepository(
                com.example.peak.data.settings.SettingsStorage(context.applicationContext)
            ).also { settingsRepository = it }
        }
    }

    private var addonRepository: com.example.peak.data.repository.AddonRepository? = null

    fun getAddonRepository(context: Context): com.example.peak.data.repository.AddonRepository {
        return addonRepository ?: synchronized(this) {
            addonRepository ?: com.example.peak.data.repository.AddonRepository(
                storage = com.example.peak.data.addon.AddonStorage(context.applicationContext),
                streamApiClient = getAddonStreamApiClient()
            ).also { addonRepository = it }
        }
    }

    private var addonApiClient: com.example.peak.data.addon.AddonApiClient? = null

    fun getAddonApiClient(): com.example.peak.data.addon.AddonApiClient {
        return addonApiClient ?: synchronized(this) {
            addonApiClient ?: com.example.peak.data.addon.AddonApiClient().also { addonApiClient = it }
        }
    }

    private var addonStreamApiClient: com.example.peak.data.addon.AddonStreamApiClient? = null

    fun getAddonStreamApiClient(): com.example.peak.data.addon.AddonStreamApiClient {
        return addonStreamApiClient ?: synchronized(this) {
            addonStreamApiClient ?: com.example.peak.data.addon.AddonStreamApiClient().also { addonStreamApiClient = it }
        }
    }

    fun getTraktApi(): com.example.peak.data.remote.api.TraktApi {
        return RetrofitInstance.traktApi
    }

    fun getStreamHandoffManager(): com.example.peak.player.StreamHandoffManager {
        return com.example.peak.player.StreamHandoffManager
    }

    private var streamSearchSessionCache: com.example.peak.data.stream.StreamSearchSessionCache? = null
    fun getStreamSearchSessionCache(): com.example.peak.data.stream.StreamSearchSessionCache {
        return streamSearchSessionCache ?: synchronized(this) {
            streamSearchSessionCache ?: com.example.peak.data.stream.StreamSearchSessionCache().also { streamSearchSessionCache = it }
        }
    }

    private var directDebridResolver: com.example.peak.data.debrid.DirectDebridResolver? = null
    fun getDirectDebridResolver(context: Context): com.example.peak.data.debrid.DirectDebridResolver {
        val appCtx = context.applicationContext
        appContext = appCtx
        return directDebridResolver ?: synchronized(this) {
            directDebridResolver ?: com.example.peak.data.debrid.DirectDebridResolver(
                rdApi = RetrofitInstance.rdApi,
                settingsRepository = getSettingsRepository(appCtx)
            ).also { directDebridResolver = it }
        }
    }

    private var inAppYouTubeExtractor: com.example.peak.trailer.InAppYouTubeExtractor? = null
    private var trailerService: com.example.peak.trailer.TrailerService? = null
    @Volatile
    private var trailerPlayerPool: com.example.peak.trailer.TrailerPlayerPool? = null

    fun getTrailerService(): com.example.peak.trailer.TrailerService {
        return trailerService ?: synchronized(this) {
            val extractor = inAppYouTubeExtractor ?: com.example.peak.trailer.InAppYouTubeExtractor(appContext).also {
                inAppYouTubeExtractor = it
            }
            trailerService ?: com.example.peak.trailer.TrailerService(
                tmdbApi = RetrofitInstance.api,
                inAppYouTubeExtractor = extractor
            ).also { trailerService = it }
        }
    }

    fun getTrailerPlayerPool(context: Context): com.example.peak.trailer.TrailerPlayerPool {
        val appCtx = context.applicationContext
        appContext = appCtx
        return trailerPlayerPool ?: synchronized(this) {
            trailerPlayerPool ?: com.example.peak.trailer.TrailerPlayerPool(appCtx).also {
                trailerPlayerPool = it
            }
        }
    }

    fun getTrailerPlayerPoolOrNull(): com.example.peak.trailer.TrailerPlayerPool? = trailerPlayerPool
}
