package com.example.peak.data.repository

import android.util.Log
import com.example.peak.data.network.SafeApiCall
import com.example.peak.data.remote.api.TmdbApi
import com.example.peak.data.provider.AlternativeLogoProvider
import com.example.peak.data.provider.AlternativeLogoResult
import com.example.peak.data.provider.AltLogoCacheEntry
import com.example.peak.data.provider.AlternativeLogoKey
import com.example.peak.data.remote.dto.toMovie
import com.example.peak.data.remote.dto.toEnrichedMovie
import com.example.peak.domain.model.LogoSource
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import com.example.peak.util.PeakLogoLogger
import com.example.peak.domain.repository.MovieCollection
import com.example.peak.domain.repository.MovieRepository
import com.example.peak.domain.repository.MovieListType
import com.example.peak.domain.repository.TvListType
import com.example.peak.ui.image.HeroLogoTrace
import com.example.peak.ui.image.hasActualTransparency
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Implementation of [MovieRepository] with a hardened in-memory caching layer.
 */
class MovieRepositoryImpl(
    private val api: TmdbApi,
    private val alternativeLogoProvider: com.example.peak.data.provider.AlternativeLogoProvider,
    private val context: android.content.Context,
    private val imageLoader: coil.ImageLoader,
    ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
) : MovieRepository {

    private val detailMutexMap = ConcurrentHashMap<String, Mutex>()
    private val listMutexMap = ConcurrentHashMap<String, Mutex>()

    private val movieDetailsCache = ConcurrentHashMap<String, Movie>()

    // Bounded multi-page fetch semaphore
    private val multiPageSemaphore = Semaphore(4)

    // Category Caching
    private val categoryCache = ConcurrentHashMap<String, List<Movie>>()
    private val categoryTimestamps = ConcurrentHashMap<String, Long>()
    private val collectionCache = ConcurrentHashMap<Int, MovieCollection>()
    private val collectionTimestamps = ConcurrentHashMap<Int, Long>()

    // Alternative Logo Caching
    private val altLogoCache = ConcurrentHashMap<String, com.example.peak.data.provider.AltLogoCacheEntry>()

    private class RefCountedMutex {
        val mutex = Mutex()
        var count = 0
    }
    private val altLogoMutexMap = ConcurrentHashMap<String, RefCountedMutex>()

    private suspend inline fun <T> withAltLogoLock(key: String, crossinline action: suspend () -> T): T {
        val refMutex = synchronized(altLogoMutexMap) {
            val rm = altLogoMutexMap.getOrPut(key) { RefCountedMutex() }
            rm.count++
            rm
        }
        return try {
            refMutex.mutex.withLock {
                action()
            }
        } finally {
            synchronized(altLogoMutexMap) {
                val rm = altLogoMutexMap[key]
                if (rm != null) {
                    rm.count--
                    if (rm.count <= 0) {
                        altLogoMutexMap.remove(key)
                    }
                }
            }
        }
    }

    private val _enrichedMediaFlow = MutableSharedFlow<Movie>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val enrichedMediaFlow: SharedFlow<Movie> = _enrichedMediaFlow.asSharedFlow()

    private val inFlightPrefetch = ConcurrentHashMap<String, String>()

    private val prefetchChannel = Channel<PrefetchTask>(
        capacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    ) { task ->
        inFlightPrefetch.remove(task.cacheKey, task.token)
    }

    private val repoScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    init {
        repeat(2) {
            repoScope.launch {
                for (task in prefetchChannel) {
                    try {
                        if (movieDetailsCache[task.cacheKey]?.isEnriched != true) {
                            getMediaById(task.movie.movieId, task.movie.mediaType, requireFullDetails = false)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Suppress background errors
                    } finally {
                        inFlightPrefetch.remove(task.cacheKey, task.token)
                    }
                }
            }
        }
    }

    private data class PrefetchTask(val movie: Movie, val cacheKey: String, val token: String)
    private val prefetchTokenCounter = java.util.concurrent.atomic.AtomicLong(0)

    override fun prefetchMetadata(movies: List<Movie>) {
        movies.forEach { movie ->
            val cacheKey = getCacheKey(movie.movieId, movie.mediaType)
            if (movieDetailsCache[cacheKey]?.isEnriched == true) return@forEach

            val token = prefetchTokenCounter.incrementAndGet().toString()
            if (inFlightPrefetch.putIfAbsent(cacheKey, token) == null) {
                val task = PrefetchTask(movie, cacheKey, token)
                if (!prefetchChannel.trySend(task).isSuccess) {
                    inFlightPrefetch.remove(cacheKey, token)
                }
            }
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 2 * 60 * 1000L // 2 Minutes
    }

    private fun getCacheKey(id: String, type: MediaType): String = "${type.name}_$id"

    private fun getListMutex(key: String): Mutex {
        return listMutexMap.getOrPut(key) { Mutex() }
    }

    private fun getDetailMutex(key: String): Mutex {
        return detailMutexMap.getOrPut(key) { Mutex() }
    }

    private fun isExpired(timestamp: Long): Boolean {
        return System.currentTimeMillis() - timestamp > CACHE_TTL_MS
    }

    private fun isAltLogoExpired(entry: com.example.peak.data.provider.AltLogoCacheEntry): Boolean {
        val expirationTime = entry.timestamp + when (entry.result) {
            is com.example.peak.data.provider.AlternativeLogoResult.Found -> 24 * 60 * 60 * 1000L // 24 hours
            is com.example.peak.data.provider.AlternativeLogoResult.NotFound -> 2 * 60 * 60 * 1000L // 2 hours
            is com.example.peak.data.provider.AlternativeLogoResult.RateLimited -> {
                val retry = entry.result.retryAfterSeconds?.toLong()?.times(1000L) ?: (5 * 60 * 1000L)
                retry
            }
            is com.example.peak.data.provider.AlternativeLogoResult.Error -> 1 * 60 * 1000L // 1 minute
        }
        return System.currentTimeMillis() > expirationTime
    }

    private fun updateDetailsCache(movies: List<Movie>) {
        movies.forEach { movie ->
            val key = getCacheKey(movie.movieId, movie.mediaType)
            if (movieDetailsCache[key]?.isEnriched != true) {
                movieDetailsCache[key] = movie
            }
        }
    }

    override suspend fun getTrendingMovies(): Result<List<Movie>> {
        return getMovies(MovieListType.TRENDING)
    }

    override suspend fun getTrendingSeries(): Result<List<Movie>> {
        return getSeries(TvListType.TRENDING)
    }

    override suspend fun searchMulti(query: String): Result<List<Movie>> {
        val result = SafeApiCall.execute("MovieRepository") {
            api.searchMulti(query)
        }
        return when {
            result.data != null -> {
                val movies = result.data.results.mapNotNull { it.toMovie() }
                updateDetailsCache(movies)
                Result.success(movies)
            }
            else -> Result.success(emptyList())
        }
    }

    override suspend fun discoverMedia(genreIds: String): Result<List<Movie>> {
        val key = "DISCOVER_$genreIds"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            // Execute movie and tv discovery concurrently
            return coroutineScope {
                val moviesDeferred = async(kotlinx.coroutines.Dispatchers.IO) {
                    SafeApiCall.execute("MovieRepository") { api.discoverMovies(genreIds) }
                }
                val tvDeferred = async(kotlinx.coroutines.Dispatchers.IO) {
                    SafeApiCall.execute("MovieRepository") { api.discoverSeries(genreIds) }
                }

                val moviesResult = moviesDeferred.await()
                val tvResult = tvDeferred.await()

                val allItems = mutableListOf<Movie>()
                moviesResult.data?.results?.mapNotNull { it.toMovie(MediaType.MOVIE) }?.let { movies -> allItems.addAll(movies) }
                tvResult.data?.results?.mapNotNull { it.toMovie(MediaType.TV) }?.let { tvs -> allItems.addAll(tvs) }

                // Sort combined results by rating descending to ensure the highest-quality content rises to the top
                val sorted = allItems.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }

                categoryCache[key] = sorted
                categoryTimestamps[key] = System.currentTimeMillis()
                updateDetailsCache(sorted)

                Result.success(sorted)
            }
        }
    }

    override suspend fun getMoviesByDirector(directorId: Int): Result<List<Movie>> {
        val key = "DIRECTOR_$directorId"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val result = SafeApiCall.execute("MovieRepository") {
                api.getPersonMovieCredits(directorId)
            }

            return@withLock when {
                result.data != null -> {
                    val directedMovies = result.data.crew.orEmpty()
                        .filter { it.job.equals("Director", ignoreCase = true) }
                        .distinctBy { it.id }
                        .sortedByDescending { it.popularity ?: 0.0 }
                        .map { it.toMovie() }
                    categoryCache[key] = directedMovies
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(directedMovies)
                    Result.success(directedMovies)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    override suspend fun discoverMoviesFiltered(
        genreIds: String?,
        companyId: Int?,
        maxRuntime: Int?
    ): Result<List<Movie>> {
        val cleanGenres = genreIds?.trim()?.takeIf { it.isNotEmpty() }
        val key = "DISCOVER_MOVIES_${cleanGenres.orEmpty()}_${companyId ?: ""}_${maxRuntime ?: ""}"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val filters = buildMap {
                put("vote_count.gte", "200")
                put("sort_by", "popularity.desc")
                if (cleanGenres != null) put("with_genres", cleanGenres)
                if (companyId != null) put("with_companies", companyId.toString())
                if (maxRuntime != null) put("with_runtime.lte", maxRuntime.toString())
            }

            val result = SafeApiCall.execute("MovieRepository") {
                api.discoverAdvancedMovies(filters = filters, page = 1)
            }

            return@withLock when {
                result.data != null -> {
                    val movies = result.data.results
                        .mapNotNull { it.toMovie(MediaType.MOVIE) }
                        .distinctBy { it.movieId }
                    categoryCache[key] = movies
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(movies)
                    Result.success(movies)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    override suspend fun getMoviesByIds(movieIds: List<String>): Result<List<Movie>> {
        val orderedIds = movieIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (orderedIds.isEmpty()) return Result.success(emptyList())

        return coroutineScope {
            val movies = orderedIds.map { id ->
                async(Dispatchers.IO) {
                    getMediaById(id, MediaType.MOVIE, requireFullDetails = false).getOrNull()
                }
            }.awaitAll().filterNotNull()
            Result.success(movies)
        }
    }

    override suspend fun getCollection(collectionId: Int): Result<MovieCollection> {
        collectionCache[collectionId]?.let { cached ->
            if (!isExpired(collectionTimestamps[collectionId] ?: 0L)) return Result.success(cached)
        }

        val lockKey = "COLLECTION_$collectionId"
        return getListMutex(lockKey).withLock {
            collectionCache[collectionId]?.let { cached ->
                if (!isExpired(collectionTimestamps[collectionId] ?: 0L)) return@withLock Result.success(cached)
            }

            val result = SafeApiCall.execute("MovieRepository") {
                api.getCollectionDetails(collectionId)
            }

            return@withLock when {
                result.data != null -> {
                    val data = result.data
                    val sortedParts = data.parts.orEmpty()
                        .filter { !it.posterPath.isNullOrBlank() && !it.releaseDate.isNullOrBlank() }
                        .sortedBy { it.releaseDate }
                    val movies = sortedParts.mapNotNull { it.toMovie(MediaType.MOVIE) }
                    val posterUrls = movies.map { it.imageUrl }
                        .filter { it.isNotBlank() }
                        .ifEmpty {
                            listOfNotNull(
                                data.posterPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }
                            )
                        }
                    val backdropPath = data.backdropPath?.takeIf { it.isNotBlank() }
                    val backdropUrl = backdropPath
                        ?.let { "https://image.tmdb.org/t/p/w1280$it" }
                        ?: movies.firstOrNull { it.backdropUrl.isNotBlank() }?.backdropUrl
                        ?: ""
                    val collection = MovieCollection(
                        collectionId = data.id,
                        title = data.name?.takeIf { it.isNotBlank() } ?: "Collection",
                        filmCount = movies.size,
                        overview = data.overview?.takeIf { it.isNotBlank() },
                        backdropPath = backdropPath,
                        backdropUrl = backdropUrl,
                        posterUrls = posterUrls.take(3),
                        movies = movies
                    )
                    collectionCache[collectionId] = collection
                    collectionTimestamps[collectionId] = System.currentTimeMillis()
                    updateDetailsCache(movies)
                    Result.success(collection)
                }
                collectionCache[collectionId] != null -> Result.success(collectionCache[collectionId]!!)
                else -> Result.failure(result.error ?: Exception("Collection not found"))
            }
        }
    }

    override suspend fun getMovies(type: MovieListType, genreId: String?): Result<List<Movie>> {
        val key = if (type == MovieListType.GENRE) "MOVIE_GENRE_$genreId" else "MOVIE_${type.name}"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val result = SafeApiCall.execute("MovieRepository") {
                when (type) {
                    MovieListType.TRENDING -> api.getTrending()
                    MovieListType.POPULAR -> api.getPopularMovies()
                    MovieListType.NOW_PLAYING -> api.getNowPlayingMovies()
                    MovieListType.TOP_RATED -> api.getTopRatedMovies()
                    MovieListType.GENRE -> api.discoverMovies(genreId ?: "")
                }
            }

            return@withLock when {
                result.data != null -> {
                    val movies = result.data.results.mapNotNull { it.toMovie(MediaType.MOVIE) }
                    categoryCache[key] = movies
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(movies)
                    Result.success(movies)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    override suspend fun getMoviesMultiPage(
        type: MovieListType,
        genreId: String?,
        pages: Int
    ): Result<List<Movie>> {
        val clampedPages = pages.coerceAtLeast(1)
        if (clampedPages == 1) return getMovies(type, genreId)

        val key = if (type == MovieListType.GENRE) {
            "MOVIE_GENRE_${genreId.orEmpty()}_P$clampedPages"
        } else {
            "MOVIE_${type.name}_P$clampedPages"
        }

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val pageResults = coroutineScope {
                (1..clampedPages).map { page ->
                    async(Dispatchers.IO) {
                        multiPageSemaphore.withPermit {
                            SafeApiCall.execute("MovieRepository") {
                                when (type) {
                                    MovieListType.TRENDING -> api.getTrending(page)
                                    MovieListType.POPULAR -> api.getPopularMovies(page)
                                    MovieListType.NOW_PLAYING -> api.getNowPlayingMovies(page)
                                    MovieListType.TOP_RATED -> api.getTopRatedMovies(page)
                                    MovieListType.GENRE -> api.discoverMovies(genreId ?: "", page)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            val combined = pageResults
                .mapNotNull { it.data?.results }
                .flatten()
                .mapNotNull { it.toMovie(MediaType.MOVIE) }
                .distinctBy { it.movieId }

            return@withLock when {
                combined.isNotEmpty() -> {
                    categoryCache[key] = combined
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(combined)
                    Result.success(combined)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    override suspend fun discoverMoviesAdvanced(
        cacheKey: String,
        filters: Map<String, String>,
        pages: Int
    ): Result<List<Movie>> {
        val clampedPages = pages.coerceAtLeast(1)
        val key = "DISCOVER_ADV_${cacheKey}_P$clampedPages"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val pageResults = coroutineScope {
                (1..clampedPages).map { page ->
                    async(Dispatchers.IO) {
                        multiPageSemaphore.withPermit {
                            SafeApiCall.execute("MovieRepository") {
                                api.discoverAdvancedMovies(filters = filters, page = page)
                            }
                        }
                    }
                }.awaitAll()
            }

            val combined = pageResults
                .mapNotNull { it.data?.results }
                .flatten()
                .mapNotNull { it.toMovie(MediaType.MOVIE) }
                .distinctBy { it.movieId }

            return@withLock when {
                combined.isNotEmpty() -> {
                    categoryCache[key] = combined
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(combined)
                    Result.success(combined)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    override suspend fun getSeries(type: TvListType, genreId: String?): Result<List<Movie>> {
        val key = if (type == TvListType.GENRE) "TV_GENRE_$genreId" else "TV_${type.name}"

        categoryCache[key]?.let { cached ->
            if (!isExpired(categoryTimestamps[key] ?: 0L)) return Result.success(cached)
        }

        return getListMutex(key).withLock {
            categoryCache[key]?.let { cached ->
                if (!isExpired(categoryTimestamps[key] ?: 0L)) return@withLock Result.success(cached)
            }

            val result = SafeApiCall.execute("MovieRepository") {
                when (type) {
                    TvListType.TRENDING -> api.getTrendingTv()
                    TvListType.POPULAR -> api.getPopularSeries()
                    TvListType.TOP_RATED -> api.getTopRatedSeries()
                    TvListType.ON_THE_AIR -> api.getOnTheAirSeries()
                    TvListType.GENRE -> api.discoverSeries(genreId ?: "")
                }
            }

            return@withLock when {
                result.data != null -> {
                    val series = result.data.results.mapNotNull { it.toMovie(MediaType.TV) }
                    categoryCache[key] = series
                    categoryTimestamps[key] = System.currentTimeMillis()
                    updateDetailsCache(series)
                    Result.success(series)
                }
                categoryCache[key] != null -> Result.success(categoryCache[key]!!)
                else -> Result.success(emptyList())
            }
        }
    }

    private fun triggerAlternativeLogoDiscovery(movie: Movie, cacheKey: String, id: String, type: MediaType) {
        if (movie.titleLogoUrl.isNullOrBlank()) {
            PeakLogoLogger.d { "Trakt logo discovery triggered for $type ID: $id (TMDB logo unavailable)" }
            repoScope.launch {
                withAltLogoLock(cacheKey) {
                    val cachedState = altLogoCache[cacheKey]
                    if (cachedState != null && !isAltLogoExpired(cachedState)) {
                        PeakLogoLogger.d { "Alt logo discovery skipped for $type ID: $id (cached state active: ${cachedState.result})" }
                        return@withAltLogoLock
                    }

                    val latestMovie = movieDetailsCache[cacheKey]
                    if (latestMovie != null && !latestMovie.titleLogoUrl.isNullOrBlank()) {
                        PeakLogoLogger.d { "Alt logo discovery skipped for $type ID: $id (logo already present in cache)" }
                        return@withAltLogoLock
                    }

                    val altResult = alternativeLogoProvider.findLogo(id, type)

                    if (altResult is com.example.peak.data.provider.AlternativeLogoResult.Found) {
                        val altUrl = altResult.url
                        PeakLogoLogger.d { "Trakt returned candidate logo URL for $type ID: $id -> $altUrl" }
                        val transformation = com.example.peak.ui.image.AutoTrimTransparentBordersTransformation()
                        val logoMemoryKey = com.example.peak.ui.image.PeakImageLoader.getLogoMemoryCacheKey(altUrl, transformation.cacheKey)

                        val request = coil.request.ImageRequest.Builder(context)
                            .data(altUrl)
                            .memoryCacheKey(logoMemoryKey)
                            .diskCacheKey(altUrl)
                            .transformations(transformation)
                            .allowHardware(true)
                            .build()

                        val coilResult = imageLoader.execute(request)

                        if (coilResult is coil.request.SuccessResult) {
                            PeakLogoLogger.d { "Coil image load succeeded for $type ID: $id" }
                            val drawable = coilResult.drawable
                            val bitmap = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap

                            if (bitmap != null && bitmap.hasActualTransparency()) {
                                val aspectRatio = bitmap.width.toFloat() / bitmap.height.toFloat()
                                PeakLogoLogger.d { "Candidate URL validation succeeded (transparency verified, aspect ratio: $aspectRatio) for $type ID: $id" }

                                getDetailMutex(cacheKey).withLock {
                                    val latest = movieDetailsCache[cacheKey] ?: return@withLock
                                    if (latest.titleLogoUrl.isNullOrBlank()) {
                                        val updatedMovie = latest.copy(
                                            titleLogoUrl = altUrl,
                                            logoAspectRatio = aspectRatio,
                                            logoSource = LogoSource.TRAKT
                                        )
                                        movieDetailsCache[cacheKey] = updatedMovie
                                        _enrichedMediaFlow.tryEmit(updatedMovie)
                                        PeakLogoLogger.d { "Trakt logo accepted and applied for $type ID: $id. Emitted updated Movie with logoSource=TRAKT." }
                                    }
                                }
                                // Log the Found state to altLogoCache for consistency
                                altLogoCache[cacheKey] = com.example.peak.data.provider.AltLogoCacheEntry(altResult)
                            } else {
                                PeakLogoLogger.d { "Candidate URL validation failed (insufficient transparency) for $type ID: $id. PEAK_FALLBACK remains active." }
                                altLogoCache[cacheKey] = com.example.peak.data.provider.AltLogoCacheEntry(com.example.peak.data.provider.AlternativeLogoResult.NotFound)
                            }
                        } else {
                            PeakLogoLogger.d { "Coil image load failed for $type ID: $id. PEAK_FALLBACK remains active." }
                            altLogoCache[cacheKey] = com.example.peak.data.provider.AltLogoCacheEntry(com.example.peak.data.provider.AlternativeLogoResult.Error(Exception("Coil load failed")))
                        }
                    } else {
                        PeakLogoLogger.d { "Trakt provider returned result: $altResult for $type ID: $id. PEAK_FALLBACK remains active." }
                        altLogoCache[cacheKey] = com.example.peak.data.provider.AltLogoCacheEntry(altResult)
                    }
                }
            }
        } else {
            PeakLogoLogger.d { "TMDB logo is selected for $type ID: $id (${movie.titleLogoUrl}). Alternative discovery skipped." }
        }
    }

    override fun getCachedMedia(id: String, type: MediaType): Movie? {
        val cacheKey = getCacheKey(id, type)
        return movieDetailsCache[cacheKey]?.takeIf { it.isEnriched }
    }

    override suspend fun getMediaById(id: String, type: MediaType, requireFullDetails: Boolean): Result<Movie> {
        val cacheKey = getCacheKey(id, type)
        getCachedMedia(id, type)?.let {
            if (!requireFullDetails || it.isFullyEnriched) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.DETAIL_CACHE_HIT,
                    mediaType = type,
                    mediaId = id
                )
                triggerAlternativeLogoDiscovery(it, cacheKey, id, type)
                return Result.success(it)
            }
        }

        return getDetailMutex(cacheKey).withLock {
            getCachedMedia(id, type)?.let {
                if (!requireFullDetails || it.isFullyEnriched) {
                    HeroLogoTrace.record(
                        event = HeroLogoTrace.Event.DETAIL_CACHE_HIT,
                        mediaType = type,
                        mediaId = id
                    )
                    triggerAlternativeLogoDiscovery(it, cacheKey, id, type)
                    return@withLock Result.success(it)
                }
            }

            val appendStr = if (requireFullDetails) {
                if (type == MediaType.MOVIE) "credits,release_dates,watch/providers,images,external_ids"
                else "credits,content_ratings,watch/providers,images,external_ids"
            } else {
                "images"
            }

            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.DETAIL_NETWORK_STARTED,
                mediaType = type,
                mediaId = id
            )
            val result = try {
                SafeApiCall.execute("MovieRepository") {
                    if (type == MediaType.MOVIE) api.getMovieDetails(id, appendStr) else api.getTvDetails(id, appendStr)
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.DETAIL_REQUEST_CANCELLED,
                    mediaType = type,
                    mediaId = id,
                    outcome = HeroLogoTrace.Outcome.CANCELLED
                )
                throw cancellation
            } catch (exception: Exception) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.DETAIL_REQUEST_FAILED,
                    mediaType = type,
                    mediaId = id,
                    outcome = HeroLogoTrace.Outcome.FAILED
                )
                throw exception
            }
            HeroLogoTrace.record(
                event = if (result.data != null) {
                    HeroLogoTrace.Event.DETAIL_RESPONSE_RECEIVED
                } else {
                    HeroLogoTrace.Event.DETAIL_REQUEST_FAILED
                },
                mediaType = type,
                mediaId = id,
                outcome = if (result.data != null) null else HeroLogoTrace.Outcome.FAILED
            )

            return@withLock when {
                result.data != null -> {
                    val newEnriched = withContext(kotlinx.coroutines.Dispatchers.Default) {
                        result.data.toEnrichedMovie(type)
                    }
                    val existing = movieDetailsCache[cacheKey]

                    val (preservedLogoUrl, preservedAspectRatio, preservedLogoSource) = if (existing != null && newEnriched.titleLogoUrl.isNullOrBlank() && !existing.titleLogoUrl.isNullOrBlank()) {
                        Triple(existing.titleLogoUrl, existing.logoAspectRatio, existing.logoSource)
                    } else {
                        Triple(newEnriched.titleLogoUrl, newEnriched.logoAspectRatio, newEnriched.logoSource)
                    }

                    val movie = newEnriched.copy(
                        titleLogoUrl = preservedLogoUrl,
                        logoAspectRatio = preservedAspectRatio,
                        logoSource = preservedLogoSource,
                        isFullyEnriched = requireFullDetails || (existing?.isFullyEnriched == true)
                    )

                    movieDetailsCache[cacheKey] = movie
                    _enrichedMediaFlow.tryEmit(movie)

                    triggerAlternativeLogoDiscovery(movie, cacheKey, id, type)

                    Result.success(movie)
                }
                else -> {
                    movieDetailsCache[cacheKey]?.let { Result.success(it) }
                        ?: Result.failure(result.error ?: Exception("Media not found"))
                }
            }
        }
    }

    override suspend fun getImdbId(id: String, type: MediaType): Result<String> {
        val trimmedId = id.trim()
        if (trimmedId.isEmpty()) {
            return Result.failure(IllegalArgumentException("Media ID cannot be blank"))
        }

        val mediaResult = getMediaById(trimmedId, type, requireFullDetails = true)
        return mediaResult.fold(
            onSuccess = { movie ->
                val imdb = movie.imdbId?.trim()
                if (!imdb.isNullOrEmpty()) {
                    Result.success(imdb)
                } else {
                    Result.failure(NoSuchElementException("No valid IMDb ID found for media ID $trimmedId"))
                }
            },
            onFailure = { error ->
                Result.failure(error)
            }
        )
    }
}
