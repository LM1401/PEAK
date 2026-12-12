package com.example.peak.ui.screens.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.peak.data.remote.recognition.BrandCatalog
import com.example.peak.domain.model.FocusState
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import com.example.peak.domain.model.Row
import com.example.peak.domain.repository.MovieListType
import com.example.peak.domain.repository.MovieRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

/**
 * ViewModel for the Movies screen (V2 Data & State Infrastructure).
 * Manages Hero Carousel, Collections, Trending Movies, Top 10, Category Rows,
 * and bounded eager clearlogo batch-prefetching.
 */
class MoviesViewModel(
    private val repository: MovieRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MoviesUiState())
    val uiState: StateFlow<MoviesUiState> = _uiState.asStateFlow()

    // Raw fetched API rows before cross-row deduplication
    private val _rawRowsMap = MutableStateFlow<Map<String, Row>>(emptyMap())

    // Tracks deduplicated API category rows as they arrive asynchronously
    private val _apiRowsMap = MutableStateFlow<Map<String, Row>>(emptyMap())

    val rows = _apiRowsMap.map { map ->
        val priorityOrder = listOf(
            "movies_trending", "movies_popular", "movies_now_playing",
            "movies_top_rated", "movies_action", "movies_scifi",
            "movies_crime_thrillers", "movies_horror", "movies_comedy",
            "movies_animation", "movies_drama", "movies_war_history"
        )
        priorityOrder.mapNotNull { map[it] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _focusState = MutableStateFlow<FocusState?>(null)
    val focusState: StateFlow<FocusState?> = _focusState.asStateFlow()

    val loading = _uiState.map { it.loading }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private var focusDebounceJob: Job? = null
    private var heroEnrichJob: Job? = null

    // Bounded eager + viewport clearlogo prefetching + batched UI update infrastructure
    private val logoPrefetchSemaphore = Semaphore(4)
    private val prefetchedLogoKeys = ConcurrentHashMap.newKeySet<String>()
    private val inFlightLogoIds = ConcurrentHashMap.newKeySet<Int>()
    private val noLogoIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingEnrichedUpdates = ConcurrentHashMap<String, Movie>()
    private var batchFlushJob: Job? = null

    // Bounded curated spotlight, franchise & double-feature fetching + in-memory cache
    private val curatedFetchSemaphore = Semaphore(4)
    private val lowerTierSemaphore = Semaphore(4)
    private val curatedMovieCache = ConcurrentHashMap<String, Movie>()
    private val franchiseCache = ConcurrentHashMap<Int, FranchiseCollectionItem>()
    private var curatedSpotlightsJob: Job? = null
    private var doubleFeaturesJob: Job? = null
    private var franchiseCollectionsJob: Job? = null
    private var lowerTierJob: Job? = null
    @Volatile
    private var activeEditorialSpecs: List<EditorialRowSpec> = emptyList()

    private data class DoubleFeatureSpec(
        val id: String,
        val headline: String,
        val tag: String,
        val firstMovieId: String,
        val secondMovieId: String
    )

    private data class FranchiseSpec(
        val collectionId: Int,
        val fallbackTitle: String,
        val fallbackFilmCount: Int
    )

    private data class GenreRowSpec(
        val id: String,
        val title: String,
        val genreId: String
    )

    private data class EditorialRowSpec(
        val id: String,
        val title: String,
        val filters: Map<String, String>
    )

    companion object {
        private const val EAGER_LOGO_PREFETCH_COUNT = 12
        private const val PREFETCH_BATCH_SIZE = 6
        private val ENRICH_FLUSH_WINDOW = 120.milliseconds
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val DAILY_DOUBLE_FEATURE_COUNT = 8
        private const val DAILY_EDITORIAL_ROW_COUNT = 3
        private const val STANDARD_ROW_PAGES = 2
        private const val NOLAN_DIRECTOR_ID = 525
        private const val A24_COMPANY_ID = 41077
        private const val QUICK_WATCH_MAX_RUNTIME_MIN = 95

        private val LOWER_GENRE_SPECS = listOf(
            GenreRowSpec("movies_action", "Action & Adventure", "28"),
            GenreRowSpec("movies_scifi", "Sci-Fi & Cyberpunk", "878"),
            GenreRowSpec("movies_crime_thrillers", "Crime & Thrillers", "80|53"),
            GenreRowSpec("movies_horror", "Horror & Supernatural", "27"),
            GenreRowSpec("movies_comedy", "Comedy", "35"),
            GenreRowSpec("movies_animation", "Animation & Family", "16"),
            GenreRowSpec("movies_drama", "Drama", "18"),
            GenreRowSpec("movies_war_history", "War & History", "10752|36")
        )

        private val CURATED_EDITORIAL_ROW_POOL = listOf(
            EditorialRowSpec(
                id = "editorial_90s",
                title = "90s Classics",
                filters = mapOf(
                    "primary_release_date.gte" to "1990-01-01",
                    "primary_release_date.lte" to "1999-12-31",
                    "vote_count.gte" to "1000",
                    "sort_by" to "vote_average.desc"
                )
            ),
            EditorialRowSpec(
                id = "editorial_2000s",
                title = "2000s Essentials",
                filters = mapOf(
                    "primary_release_date.gte" to "2000-01-01",
                    "primary_release_date.lte" to "2009-12-31",
                    "vote_count.gte" to "1000",
                    "sort_by" to "vote_average.desc"
                )
            ),
            EditorialRowSpec(
                id = "editorial_80s",
                title = "80s Retro",
                filters = mapOf(
                    "primary_release_date.gte" to "1980-01-01",
                    "primary_release_date.lte" to "1989-12-31",
                    "vote_count.gte" to "500",
                    "sort_by" to "vote_average.desc"
                )
            ),
            EditorialRowSpec(
                id = "editorial_british",
                title = "British Cinema",
                filters = mapOf(
                    "with_origin_country" to "GB",
                    "vote_count.gte" to "300",
                    "sort_by" to "popularity.desc"
                )
            ),
            EditorialRowSpec(
                id = "editorial_hidden_gems",
                title = "Hidden Gems",
                filters = mapOf(
                    "vote_average.gte" to "7.5",
                    "vote_count.gte" to "150",
                    "vote_count.lte" to "1200",
                    "sort_by" to "vote_average.desc"
                )
            ),
            EditorialRowSpec(
                id = "editorial_quick_watches",
                title = "Quick Watches (Under 95 Mins)",
                filters = mapOf(
                    "with_runtime.lte" to "95",
                    "vote_count.gte" to "500",
                    "sort_by" to "vote_average.desc"
                )
            )
        )

        private val CURATED_SPOTLIGHT_TEMPLATES = listOf(
            CuratedSpotlightItem(
                id = "spotlight_nolan",
                badge = "DIRECTOR",
                title = "Christopher Nolan",
                movieCountLabel = "12 Films",
                anchorMovieId = "157336", // Interstellar
                directorId = NOLAN_DIRECTOR_ID
            ),
            CuratedSpotlightItem(
                id = "spotlight_midnight_thrillers",
                badge = "MOOD",
                title = "Midnight Thrillers",
                movieCountLabel = "20 Films",
                anchorMovieId = "807", // Se7en
                genreIds = "53,27"
            ),
            CuratedSpotlightItem(
                id = "spotlight_a24",
                badge = "STUDIO",
                title = "A24 Essentials",
                movieCountLabel = "20 Films",
                anchorMovieId = "264660", // Ex Machina
                companyId = A24_COMPANY_ID
            ),
            CuratedSpotlightItem(
                id = "spotlight_blockbusters",
                badge = "CURATED",
                title = "High-Octane Action",
                movieCountLabel = "20 Films",
                anchorMovieId = "76341", // Mad Max: Fury Road
                genreIds = "28,12"
            ),
            CuratedSpotlightItem(
                id = "spotlight_comedy",
                badge = "MOOD",
                title = "Feel-Good Comedies",
                movieCountLabel = "20 Films",
                anchorMovieId = "120467", // The Grand Budapest Hotel
                genreIds = "35"
            )
        )

        private val CURATED_DOUBLE_FEATURE_POOL = listOf(
            DoubleFeatureSpec("df_kill_bill", "Tarantino Revenge Duology", "TARANTINO", "24", "393"),
            DoubleFeatureSpec("df_blade_runner", "Cyberpunk Neo-Noir", "SCI-FI DUOLOGY", "78", "335984"),
            DoubleFeatureSpec("df_top_gun", "High-Altitude Classics", "AVIATION", "744", "361743"),
            DoubleFeatureSpec("df_ghostbusters", "Original 80s Duology", "80s COMEDY", "620", "2978"),
            DoubleFeatureSpec("df_shining", "The Overlook Saga", "STEPHEN KING", "694", "501170"),
            DoubleFeatureSpec("df_nolan_mind", "Nolan Mind-Benders", "TIME & REALITY", "27205", "577922"),
            DoubleFeatureSpec("df_fincher", "Fincher Obsession", "CRIME THRILLERS", "807", "1949"),
            DoubleFeatureSpec("df_cosmic_scifi", "Beyond the Stars", "FIRST CONTACT", "157336", "329865"),
            DoubleFeatureSpec("df_mann_crime", "LA Night Crime", "MICHAEL MANN", "949", "1538"),
            DoubleFeatureSpec("df_peele_horror", "Jordan Peele Nightmares", "MODERN HORROR", "419430", "458723"),
            DoubleFeatureSpec("df_stoner_comedy", "2000s Comedy Chaos", "STONER COMEDY", "8363", "10189"),
            DoubleFeatureSpec("df_obsessive_artists", "The Price of Perfection", "PSYCHOLOGICAL", "244786", "44214"),
            DoubleFeatureSpec("df_late90s_satire", "Late-90s Dark Satire", "CULT CLASSICS", "550", "1359")
        )

        private val CURATED_FRANCHISE_SPECS = listOf(
            FranchiseSpec(263, "The Dark Knight Trilogy", 3),
            FranchiseSpec(2153, "Shrek Collection", 4),
            FranchiseSpec(1133, "Saw Collection", 10),
            FranchiseSpec(230, "The Godfather Trilogy", 3),
            FranchiseSpec(404609, "John Wick Collection", 4),
            FranchiseSpec(328, "Jurassic Park Collection", 6),
            FranchiseSpec(80, "Alien Collection", 6),
            FranchiseSpec(119, "The Lord of the Rings Collection", 3),
            FranchiseSpec(1241, "Harry Potter Collection", 8),
            FranchiseSpec(531241, "Spider-Verse Collection", 2),
            FranchiseSpec(87359, "Mission: Impossible Collection", 7),
            FranchiseSpec(10194, "Toy Story Collection", 4)
        )
    }

    init {
        repository.enrichedMediaFlow
            .onEach { enrichedMovie ->
                enqueueEnrichedUpdate(enrichedMovie)
            }
            .launchIn(viewModelScope)

        initializeCollections()
        initializeStudioMoodHubs()
        initializeCuratedSpotlights()
        fetchMovies()

        // SYNC INITIAL FOCUS: Set once when first rows arrive
        rows.filter { it.isNotEmpty() }.take(1).onEach { movieRows ->
            val initialRow = movieRows.firstOrNull()
            val initialMovie = initialRow?.movies?.firstOrNull()
            if (_focusState.value == null && initialMovie != null) {
                _focusState.value = FocusState(initialRow.id, initialMovie.movieId, initialMovie.mediaType, initialMovie)
            }
            _uiState.update { it.copy(loading = false) }
        }.launchIn(viewModelScope)
    }

    /**
     * Initializes the brand collection set specified by the target design using BrandCatalog.
     */
    private fun initializeCollections() {
        val disneyDef = BrandCatalog.brands.find { it.key == "disney" }
        val marvelDef = BrandCatalog.brands.find { it.key == "marvel" }
        val starWarsDef = BrandCatalog.brands.find { it.key == "lucasfilm" }
        val natGeoDef = BrandCatalog.brands.find { it.key == "nat_geo" }
        val universalDef = BrandCatalog.brands.find { it.key == "universal" }

        val targetCollections = listOf(
            CollectionItem(id = "disney", name = "Disney", brandKey = "disney", brandDefinition = disneyDef),
            CollectionItem(id = "pixar", name = "Pixar", brandKey = "pixar", brandDefinition = disneyDef),
            CollectionItem(id = "marvel", name = "Marvel", brandKey = "marvel", brandDefinition = marvelDef),
            CollectionItem(id = "star_wars", name = "Star Wars", brandKey = "lucasfilm", brandDefinition = starWarsDef),
            CollectionItem(id = "nat_geo", name = "National Geographic", brandKey = "nat_geo", brandDefinition = natGeoDef),
            CollectionItem(id = "universal", name = "Universal", brandKey = "universal", brandDefinition = universalDef)
        )

        _uiState.update { current ->
            current.copy(
                collectionsState = CollectionsSectionState(items = targetCollections, isLoading = false)
            )
        }
    }

    private fun initializeStudioMoodHubs() {
        val hubs = listOf(
            StudioMoodHubItem(
                id = "hub_imax",
                title = "IMAX Enhanced",
                tag = "FORMAT",
                genreIds = "28,878",
                accentHex = 0xFF00D2FF
            ),
            StudioMoodHubItem(
                id = "hub_a24",
                title = "A24 Collection",
                tag = "STUDIO",
                companyId = A24_COMPANY_ID,
                accentHex = 0xFFA855F7
            ),
            StudioMoodHubItem(
                id = "hub_mind_benders",
                title = "Sci-Fi & Mind-Benders",
                tag = "MOOD",
                genreIds = "878,9648",
                accentHex = 0xFF38BDF8
            ),
            StudioMoodHubItem(
                id = "hub_gritty_thrillers",
                title = "Gritty Thrillers",
                tag = "MOOD",
                genreIds = "53,80",
                accentHex = 0xFFF97316
            ),
            StudioMoodHubItem(
                id = "hub_90_min",
                title = "90-Minute Watches",
                tag = "QUICK",
                maxRuntime = QUICK_WATCH_MAX_RUNTIME_MIN,
                accentHex = 0xFF34D399
            ),
            StudioMoodHubItem(
                id = "hub_dolby_cinema",
                title = "Dolby Cinema",
                tag = "FORMAT",
                genreIds = "28,12",
                accentHex = 0xFF60A5FA
            )
        )
        _uiState.update { it.copy(studioMoodHubs = hubs) }
    }

    private fun initializeCuratedSpotlights() {
        val initial = CURATED_SPOTLIGHT_TEMPLATES.map { spec ->
            val cachedBackdrop = getCachedCuratedMovie(spec.anchorMovieId)
                ?.backdropUrl
                ?.takeIf { it.isNotBlank() }
            spec.copy(backdropUrl = cachedBackdrop)
        }
        _uiState.update { it.copy(curatedSpotlights = initial) }
    }

    private fun getCachedCuratedMovie(movieId: String): Movie? {
        curatedMovieCache[movieId]?.let { return it }
        return repository.getCachedMedia(movieId, MediaType.MOVIE)?.also { cached ->
            curatedMovieCache[movieId] = cached
        }
    }

    private suspend fun getOrFetchCuratedMovie(movieId: String): Movie? {
        getCachedCuratedMovie(movieId)?.let { return it }
        return curatedFetchSemaphore.withPermit {
            getCachedCuratedMovie(movieId)?.let { return@withPermit it }
            repository.getMediaById(
                id = movieId,
                type = MediaType.MOVIE,
                requireFullDetails = false
            ).getOrNull()?.also { fetched ->
                curatedMovieCache[movieId] = fetched
            }
        }
    }

    private fun loadCuratedSpotlights() {
        curatedSpotlightsJob?.cancel()
        curatedSpotlightsJob = viewModelScope.launch(Dispatchers.IO) {
            val resolved = coroutineScope {
                CURATED_SPOTLIGHT_TEMPLATES.map { spec ->
                    async {
                        val backdrop = getOrFetchCuratedMovie(spec.anchorMovieId)
                            ?.backdropUrl
                            ?.takeIf { it.isNotBlank() }
                        spec.copy(backdropUrl = backdrop)
                    }
                }.awaitAll()
            }
            _uiState.update { it.copy(curatedSpotlights = resolved) }
        }
    }

    private fun loadDoubleFeatures() {
        doubleFeaturesJob?.cancel()
        doubleFeaturesJob = viewModelScope.launch(Dispatchers.IO) {
            val daySeed = System.currentTimeMillis() / MILLIS_PER_DAY
            val selectedSpecs = CURATED_DOUBLE_FEATURE_POOL
                .shuffled(kotlin.random.Random(daySeed))
                .take(DAILY_DOUBLE_FEATURE_COUNT)

            val uniqueIds = selectedSpecs
                .flatMap { listOf(it.firstMovieId, it.secondMovieId) }
                .distinct()

            val fetchedById = coroutineScope {
                uniqueIds.map { id ->
                    async { id to getOrFetchCuratedMovie(id) }
                }.awaitAll().toMap()
            }

            val pairings = selectedSpecs.mapNotNull { spec ->
                val first = fetchedById[spec.firstMovieId] ?: return@mapNotNull null
                val second = fetchedById[spec.secondMovieId] ?: return@mapNotNull null
                if (first.imageUrl.isBlank() || second.imageUrl.isBlank()) return@mapNotNull null
                DoubleFeatureItem(
                    id = spec.id,
                    headline = spec.headline,
                    tag = spec.tag,
                    subtitle = "${first.name} \u2022 ${second.name}",
                    firstMovie = first,
                    secondMovie = second
                )
            }

            if (pairings.isNotEmpty()) {
                _uiState.update { it.copy(doubleFeatures = pairings) }
            }
        }
    }

    private fun loadFranchiseCollections() {
        franchiseCollectionsJob?.cancel()
        franchiseCollectionsJob = viewModelScope.launch(Dispatchers.IO) {
            val resolved = coroutineScope {
                CURATED_FRANCHISE_SPECS.map { spec ->
                    async {
                        franchiseCache[spec.collectionId]?.let { return@async it }
                        curatedFetchSemaphore.withPermit {
                            franchiseCache[spec.collectionId]?.let { return@withPermit it }
                            val fetched = repository.getCollection(spec.collectionId).getOrNull() ?: return@withPermit null
                            val posterUrls = fetched.posterUrls.filter { it.isNotBlank() }
                            if (posterUrls.isEmpty() && fetched.backdropUrl.isBlank()) return@withPermit null
                            FranchiseCollectionItem(
                                collectionId = spec.collectionId,
                                title = fetched.title.takeIf { it.isNotBlank() } ?: spec.fallbackTitle,
                                filmCount = if (fetched.filmCount > 0) fetched.filmCount else spec.fallbackFilmCount,
                                backdropUrl = fetched.backdropUrl,
                                posterUrls = posterUrls
                            ).also { item ->
                                franchiseCache[spec.collectionId] = item
                            }
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            if (resolved.isNotEmpty()) {
                _uiState.update { it.copy(franchiseCollections = resolved) }
            }
        }
    }

    private fun selectDailyEditorialSpecs(): List<EditorialRowSpec> {
        val daySeed = System.currentTimeMillis() / MILLIS_PER_DAY
        return CURATED_EDITORIAL_ROW_POOL
            .shuffled(kotlin.random.Random(daySeed))
            .take(DAILY_EDITORIAL_ROW_COUNT)
    }

    fun fetchMovies() {
        val dailyEditorialSpecs = selectDailyEditorialSpecs()
        activeEditorialSpecs = dailyEditorialSpecs

        _uiState.update { current ->
            current.copy(
                loading = true,
                heroState = current.heroState.copy(isLoading = true),
                trendingState = current.trendingState.copy(isLoading = true),
                top10State = current.top10State.copy(isLoading = true)
            )
        }

        // ANCHORED TOP TIER (Loads immediately on startup)
        // 1. Trending Movies (Hero + Trending Row)
        val trendingJob = viewModelScope.launch {
            repository.getMoviesMultiPage(MovieListType.TRENDING, pages = STANDARD_ROW_PAGES).onSuccess { movies ->
                val featuredList = movies.take(7)
                _uiState.update { current ->
                    current.copy(
                        heroState = HeroSectionState(
                            featuredMovies = featuredList,
                            selectedIndex = 0,
                            isLoading = false
                        )
                    )
                }
                updateRow("movies_trending", "Trending Movies", movies)

                if (featuredList.isNotEmpty()) {
                    val first = featuredList[0]
                    val cached = repository.getCachedMedia(first.movieId, first.mediaType)
                    if (cached == null || !cached.isFullyEnriched) {
                        enrichFeaturedMovie(first)
                    }
                    scheduleLogoPrefetch(featuredList)
                }
            }.onFailure { error ->
                _uiState.update { current ->
                    current.copy(
                        trendingState = SectionState(isLoading = false, error = error.message),
                        heroState = current.heroState.copy(isLoading = false, error = error.message)
                    )
                }
            }
        }

        // 2. Popular Movies (Top 10 in the UK Today - 10 items)
        val popularJob = viewModelScope.launch {
            repository.getMovies(MovieListType.POPULAR).onSuccess { movies ->
                updateRow("movies_popular", "Popular Movies", movies)
            }.onFailure { error ->
                _uiState.update { current ->
                    current.copy(
                        top10State = current.top10State.copy(isLoading = false, error = error.message)
                    )
                }
            }
        }

        // 3. In Cinemas Now (Theatrical Posters) & Critically Acclaimed
        val nowPlayingJob = viewModelScope.launch {
            repository.getMoviesMultiPage(MovieListType.NOW_PLAYING, pages = STANDARD_ROW_PAGES)
                .onSuccess { updateRow("movies_now_playing", "In Cinemas Now", it) }
        }
        val topRatedJob = viewModelScope.launch {
            repository.getMoviesMultiPage(MovieListType.TOP_RATED, pages = STANDARD_ROW_PAGES)
                .onSuccess { updateRow("movies_top_rated", "Critically Acclaimed", it) }
        }

        // 4. Collections & Franchises (Top Tier)
        loadFranchiseCollections()

        // PACED LOWER TIER (Launches quietly on Dispatchers.IO bounded by Semaphore(4) right after top tier emits)
        lowerTierJob?.cancel()
        lowerTierJob = viewModelScope.launch(Dispatchers.IO) {
            joinAll(trendingJob, popularJob, nowPlayingJob, topRatedJob)

            loadDoubleFeatures()
            loadCuratedSpotlights()

            val lowerTasks = LOWER_GENRE_SPECS.map { spec ->
                async {
                    lowerTierSemaphore.withPermit {
                        repository.getMoviesMultiPage(MovieListType.GENRE, spec.genreId, pages = STANDARD_ROW_PAGES)
                            .onSuccess { movies ->
                                if (movies.isNotEmpty()) {
                                    updateRow(spec.id, spec.title, movies)
                                }
                            }
                    }
                }
            } + dailyEditorialSpecs.map { spec ->
                async {
                    lowerTierSemaphore.withPermit {
                        repository.discoverMoviesAdvanced(spec.id, spec.filters, pages = STANDARD_ROW_PAGES)
                            .onSuccess { movies ->
                                if (movies.isNotEmpty()) {
                                    updateRow(spec.id, spec.title, movies)
                                }
                            }
                    }
                }
            }
            lowerTasks.awaitAll()
        }
    }

    /**
     * Hero Carousel Control: Select specific hero item by index.
     */
    fun selectHeroIndex(index: Int) {
        val featured = _uiState.value.heroState.featuredMovies
        if (featured.isEmpty() || index !in featured.indices) return

        _uiState.update { current ->
            current.copy(
                heroState = current.heroState.copy(selectedIndex = index)
            )
        }

        val targetMovie = featured[index]
        if (!targetMovie.isFullyEnriched) {
            enrichFeaturedMovie(targetMovie)
        }
    }

    private fun enrichFeaturedMovie(movie: Movie) {
        heroEnrichJob?.cancel()
        heroEnrichJob = viewModelScope.launch {
            repository.getMediaById(movie.movieId, movie.mediaType, requireFullDetails = true)
        }
    }

    private fun updateRow(id: String, title: String, movies: List<Movie>) {
        if (movies.isEmpty()) return
        val cachedMovies = movies.map { m -> repository.getCachedMedia(m.movieId, m.mediaType) ?: m }
        val newRow = Row(id, title, cachedMovies)
        val updatedRaw = _rawRowsMap.updateAndGet { current ->
            current + (id to newRow)
        }
        val displayedRows = recomputeDisplayedRows(updatedRaw)

        // Prefetch logos for the first 10-12 cards of visible deduplicated rows
        displayedRows.forEach { row ->
            scheduleLogoPrefetch(row.movies.take(EAGER_LOGO_PREFETCH_COUNT))
        }
    }

    fun prefetchLogos(movieIds: List<Int>) {
        if (movieIds.isEmpty()) return
        val candidates = movieIds.distinct().filter { id ->
            if (noLogoIds.contains(id)) return@filter false
            val idStr = id.toString()
            val cached = repository.getCachedMedia(idStr, MediaType.MOVIE)
            if (cached != null && !cached.titleLogoUrl.isNullOrBlank()) {
                return@filter false
            }
            if (cached != null && cached.isEnriched) {
                noLogoIds.add(id)
                return@filter false
            }
            inFlightLogoIds.add(id)
        }
        if (candidates.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            candidates.chunked(PREFETCH_BATCH_SIZE).forEach { chunk ->
                val enrichedChunk = coroutineScope {
                    chunk.map { id ->
                        async {
                            try {
                                logoPrefetchSemaphore.withPermit {
                                    val idStr = id.toString()
                                    val latestCached = repository.getCachedMedia(idStr, MediaType.MOVIE)
                                    if (latestCached != null && (!latestCached.titleLogoUrl.isNullOrBlank() || latestCached.isEnriched)) {
                                        if (latestCached.isEnriched && latestCached.titleLogoUrl.isNullOrBlank()) {
                                            noLogoIds.add(id)
                                        }
                                        latestCached
                                    } else {
                                        repository.getMediaById(
                                            id = idStr,
                                            type = MediaType.MOVIE,
                                            requireFullDetails = false
                                        ).getOrNull()?.also { fetched ->
                                            if (fetched.isEnriched && fetched.titleLogoUrl.isNullOrBlank()) {
                                                noLogoIds.add(id)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                inFlightLogoIds.remove(id)
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (enrichedChunk.isNotEmpty()) {
                    val batchMap = enrichedChunk.associateBy { "${it.mediaType.name}_${it.movieId}" }
                    applyEnrichedBatch(batchMap)
                }
            }
        }
    }

    private fun scheduleLogoPrefetch(movies: List<Movie>) {
        if (movies.isEmpty()) return
        val candidates = movies.filter { movie ->
            val key = "${movie.mediaType.name}_${movie.movieId}"
            val intId = movie.movieId.toIntOrNull()
            if (intId != null && noLogoIds.contains(intId)) {
                prefetchedLogoKeys.add(key)
                return@filter false
            }
            val cached = repository.getCachedMedia(movie.movieId, movie.mediaType)
            val effective = cached ?: movie
            val alreadyResolved = !effective.titleLogoUrl.isNullOrBlank() || effective.isEnriched
            if (alreadyResolved) {
                if (effective.isEnriched && effective.titleLogoUrl.isNullOrBlank() && intId != null) {
                    noLogoIds.add(intId)
                }
                prefetchedLogoKeys.add(key)
                false
            } else {
                val addedKey = prefetchedLogoKeys.add(key)
                if (addedKey && intId != null) {
                    inFlightLogoIds.add(intId)
                } else {
                    addedKey
                }
            }
        }
        if (candidates.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            candidates.chunked(PREFETCH_BATCH_SIZE).forEach { chunk ->
                val enrichedChunk = coroutineScope {
                    chunk.map { movie ->
                        async {
                            val intId = movie.movieId.toIntOrNull()
                            try {
                                logoPrefetchSemaphore.withPermit {
                                    val latestCached = repository.getCachedMedia(movie.movieId, movie.mediaType)
                                    if (latestCached != null && (!latestCached.titleLogoUrl.isNullOrBlank() || latestCached.isEnriched)) {
                                        if (latestCached.isEnriched && latestCached.titleLogoUrl.isNullOrBlank() && intId != null) {
                                            noLogoIds.add(intId)
                                        }
                                        latestCached
                                    } else {
                                        repository.getMediaById(
                                            id = movie.movieId,
                                            type = movie.mediaType,
                                            requireFullDetails = false
                                        ).getOrNull()?.also { fetched ->
                                            if (fetched.isEnriched && fetched.titleLogoUrl.isNullOrBlank() && intId != null) {
                                                noLogoIds.add(intId)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                if (intId != null) {
                                    inFlightLogoIds.remove(intId)
                                }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (enrichedChunk.isNotEmpty()) {
                    val batchMap = enrichedChunk.associateBy { "${it.mediaType.name}_${it.movieId}" }
                    applyEnrichedBatch(batchMap)
                }
            }
        }
    }

    private fun enqueueEnrichedUpdate(movie: Movie) {
        if (movie.isEnriched && movie.titleLogoUrl.isNullOrBlank()) {
            movie.movieId.toIntOrNull()?.let { noLogoIds.add(it) }
        }
        val key = "${movie.mediaType.name}_${movie.movieId}"
        pendingEnrichedUpdates[key] = movie
        if (batchFlushJob?.isActive != true) {
            batchFlushJob = viewModelScope.launch {
                while (pendingEnrichedUpdates.isNotEmpty()) {
                    delay(ENRICH_FLUSH_WINDOW)
                    val snapshotKeys = pendingEnrichedUpdates.keys.toList()
                    if (snapshotKeys.isEmpty()) break
                    val batch = LinkedHashMap<String, Movie>(snapshotKeys.size)
                    for (k in snapshotKeys) {
                        pendingEnrichedUpdates.remove(k)?.let { batch[k] = it }
                    }
                    if (batch.isNotEmpty()) {
                        applyEnrichedBatch(batch)
                    }
                }
            }
        }
    }

    private fun applyEnrichedBatch(batchMap: Map<String, Movie>) {
        if (batchMap.isEmpty()) return

        var rowsChanged = false
        val updatedRaw = _rawRowsMap.updateAndGet { currentMap ->
            var mapModified = false
            val nextMap = LinkedHashMap<String, Row>(currentMap.size)
            for ((rowId, row) in currentMap) {
                var rowModified = false
                val updatedMovies = row.movies.map { m ->
                    val key = "${m.mediaType.name}_${m.movieId}"
                    val incoming = batchMap[key]
                    if (incoming != null) {
                        val resolved = repository.getCachedMedia(m.movieId, m.mediaType) ?: incoming
                        if (hasMeaningfulUpdate(m, resolved)) {
                            rowModified = true
                            resolved
                        } else {
                            m
                        }
                    } else {
                        m
                    }
                }
                if (rowModified) {
                    mapModified = true
                    nextMap[rowId] = row.copy(movies = updatedMovies)
                } else {
                    nextMap[rowId] = row
                }
            }
            rowsChanged = mapModified
            if (mapModified) nextMap else currentMap
        }

        if (rowsChanged) {
            recomputeDisplayedRows(updatedRaw)
        }

        _uiState.update { current ->
            val currentFeatured = current.heroState.featuredMovies
            var heroChanged = false
            val updatedFeatured = currentFeatured.map { m ->
                val key = "${m.mediaType.name}_${m.movieId}"
                val incoming = batchMap[key]
                if (incoming != null) {
                    val resolved = repository.getCachedMedia(m.movieId, m.mediaType) ?: incoming
                    if (hasMeaningfulUpdate(m, resolved)) {
                        heroChanged = true
                        resolved
                    } else {
                        m
                    }
                } else {
                    m
                }
            }

            if (heroChanged) {
                current.copy(heroState = current.heroState.copy(featuredMovies = updatedFeatured))
            } else {
                current
            }
        }
    }

    private fun hasMeaningfulUpdate(existing: Movie, candidate: Movie): Boolean {
        return existing.titleLogoUrl != candidate.titleLogoUrl ||
            existing.logoAspectRatio != candidate.logoAspectRatio ||
            existing.isEnriched != candidate.isEnriched ||
            existing.isFullyEnriched != candidate.isFullyEnriched ||
            existing.genres != candidate.genres ||
            existing.duration != candidate.duration ||
            existing.description != candidate.description
    }

    private fun recomputeDisplayedRows(rawMap: Map<String, Row>): List<Row> {
        val rawPopular = rawMap["movies_popular"]?.movies.orEmpty()
        val top10Movies = rawPopular.take(10)
        val top10Ids = top10Movies.mapTo(mutableSetOf()) { it.movieId }

        val rawTrending = rawMap["movies_trending"]?.movies.orEmpty()
        val dedupedTrending = if (top10Ids.isNotEmpty()) {
            rawTrending.filterNot { it.movieId in top10Ids }
        } else {
            rawTrending
        }
        val trendingIds = dedupedTrending.mapTo(mutableSetOf()) { it.movieId }

        val dedupedMap = LinkedHashMap<String, Row>()
        rawMap["movies_trending"]?.let { row ->
            dedupedMap["movies_trending"] = row.copy(movies = dedupedTrending)
        }
        rawMap["movies_popular"]?.let { row ->
            dedupedMap["movies_popular"] = row.copy(movies = top10Movies)
        }

        val heroAndTopIds = top10Ids + trendingIds
        var prevRowIds: Set<String> = heroAndTopIds

        val orderedLowerIds = listOf(
            "movies_now_playing",
            "movies_top_rated"
        ) + LOWER_GENRE_SPECS.map { it.id }

        val editorialIds = activeEditorialSpecs.map { it.id }
        val allLowerIds = orderedLowerIds + editorialIds

        for (rowId in allLowerIds) {
            val rawRow = rawMap[rowId] ?: continue
            val exclusion = if (rowId == "movies_now_playing") {
                heroAndTopIds
            } else {
                prevRowIds + top10Ids
            }
            val filtered = rawRow.movies.filterNot { it.movieId in exclusion }
            val finalMovies = when {
                filtered.size >= 6 -> filtered
                rowId != "movies_now_playing" -> {
                    val adjOnly = rawRow.movies.filterNot { it.movieId in prevRowIds }
                    if (adjOnly.size >= 6) adjOnly else rawRow.movies
                }
                else -> filtered.ifEmpty { rawRow.movies.filterNot { it.movieId in top10Ids } }
            }

            dedupedMap[rowId] = rawRow.copy(movies = finalMovies)
            prevRowIds = finalMovies.mapTo(mutableSetOf()) { it.movieId }
        }

        _apiRowsMap.value = dedupedMap
        val orderedList = (listOf("movies_trending", "movies_popular") + orderedLowerIds)
            .mapNotNull { dedupedMap[it] }
        val editorialList = editorialIds.mapNotNull { dedupedMap[it] }

        _uiState.update { current ->
            val top10Items = top10Movies.mapIndexed { index, movie ->
                RankedMovie(rank = index + 1, movie = movie)
            }
            current.copy(
                trendingState = if (rawMap.containsKey("movies_trending")) {
                    SectionState(items = dedupedTrending, isLoading = false)
                } else {
                    current.trendingState
                },
                top10State = if (rawMap.containsKey("movies_popular")) {
                    current.top10State.copy(items = top10Items, isLoading = false)
                } else {
                    current.top10State
                },
                categoryRows = orderedList,
                editorialRows = editorialList,
                rows = orderedList
            )
        }
        return orderedList + editorialList
    }

    fun onMovieFocused(rowId: String, movie: Movie) {
        val currentFocus = _focusState.value
        if (currentFocus != null && currentFocus.movieId == movie.movieId && currentFocus.mediaType == movie.mediaType && currentFocus.rowId == rowId && currentFocus.movie?.isFullyEnriched == true) return

        val repoCached = repository.getCachedMedia(movie.movieId, movie.mediaType)
        val activeMovie = repoCached ?: movie

        _focusState.value = FocusState(rowId, movie.movieId, movie.mediaType, activeMovie)

        if (!activeMovie.isFullyEnriched) {
            focusDebounceJob?.cancel()
            focusDebounceJob = viewModelScope.launch {
                if (!activeMovie.isEnriched) {
                    delay(300L)
                }
                repository.getMediaById(movie.movieId, movie.mediaType, requireFullDetails = true).onSuccess { fullMovie ->
                    if (_focusState.value?.movieId == movie.movieId && _focusState.value?.mediaType == movie.mediaType && _focusState.value?.rowId == rowId) {
                        _focusState.value = FocusState(rowId, movie.movieId, movie.mediaType, fullMovie)
                    }
                }
            }
        }
    }

    fun onMovieSelected(movie: Movie) {
        _uiState.update { it.copy(selectedMovie = movie) }
    }
}

class MoviesViewModelFactory(private val repository: MovieRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MoviesViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MoviesViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
