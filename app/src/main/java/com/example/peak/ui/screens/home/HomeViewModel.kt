package com.example.peak.ui.screens.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.peak.domain.model.FocusState
import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import com.example.peak.domain.model.Row
import com.example.peak.domain.repository.MovieRepository
import com.example.peak.domain.repository.MovieListType
import com.example.peak.domain.repository.TvListType
import com.example.peak.ui.image.HeroLogoTrace
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

import android.content.Context
import com.example.peak.PeakDependencyProvider
import com.example.peak.data.repository.SettingsRepository
import com.example.peak.trailer.HeroTrailerStyle
import com.example.peak.trailer.TrailerPlaybackSource
import com.example.peak.trailer.TrailerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HeroTrailerState(
    val mediaId: String? = null,
    val source: TrailerPlaybackSource? = null,
    val isLoading: Boolean = false
)

/**
 * ViewModel for the Home screen.
 * Optimized: Progressive content loading to ensure immediate UI responsiveness.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: MovieRepository,
    private val continueWatchingRepository: com.example.peak.data.repository.ContinueWatchingRepository,
    context: Context,
    private val trailerService: TrailerService = PeakDependencyProvider.getTrailerService(),
    settingsRepository: SettingsRepository =
        PeakDependencyProvider.getSettingsRepository(context.applicationContext ?: context)
) : ViewModel() {

    companion object {
        private const val HERO_TRAILER_DEBOUNCE_MS = 1800L
        private const val HERO_TRAILER_STARTUP_GRACE_MS = 1500L
    }

    private val appContext = context.applicationContext
    private val imageLoader = com.example.peak.ui.image.PeakImageLoader.getInstance(appContext)

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _focusState = MutableStateFlow<FocusState?>(null)
    val focusState: StateFlow<FocusState?> = _focusState.asStateFlow()

    val rows = _uiState.map { it.rows }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val loading = _uiState.map { it.loading }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val continueWatchingProgress = _uiState.map { it.continueWatchingProgress }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    // Tracks categories that have arrived
    private val _apiRowsMap = MutableStateFlow<Map<String, Row>>(emptyMap())
    private var focusDebounceJob: Job? = null
    private var hasUserInteracted = false

    private val _heroTrailerState = MutableStateFlow(HeroTrailerState())
    val heroTrailerState: StateFlow<HeroTrailerState> = _heroTrailerState.asStateFlow()
    val heroTrailerStyle: StateFlow<HeroTrailerStyle> = settingsRepository.heroTrailerStyle
    private var trailerFetchJob: Job? = null
    private var activeTrailerMediaId: String? = null
    private var activeTrailerMediaType: MediaType? = null
    private val startupCreatedAtMs = System.currentTimeMillis()

    private val _enrichedPreviews = MutableStateFlow<Map<String, Movie>>(emptyMap())
    val enrichedPreviews: StateFlow<Map<String, Movie>> = _enrichedPreviews.asStateFlow()

    private fun addEnrichedPreview(movie: Movie) {
        val key = "${movie.mediaType.name}_${movie.movieId}"
        _enrichedPreviews.update { current ->
            val updated = LinkedHashMap<String, Movie>(current)
            updated[key] = movie
            while (updated.size > 64) {
                updated.remove(updated.keys.first())
            }
            updated
        }
    }

    init {
        repository.enrichedMediaFlow
            .onEach { enrichedMovie ->
                addEnrichedPreview(enrichedMovie)
                if (!enrichedMovie.titleLogoUrl.isNullOrBlank() || !enrichedMovie.studioLogoUrl.isNullOrBlank()) {
                    com.example.peak.ui.image.ImageWarmingManager.warmLogo(
                        appContext,
                        imageLoader,
                        enrichedMovie.mediaType,
                        enrichedMovie.movieId,
                        enrichedMovie.titleLogoUrl,
                        enrichedMovie.studioLogoUrl
                    )
                }
            }
            .launchIn(viewModelScope)

        setupStatePipeline()
        fetchMovies()
    }

    private fun setupStatePipeline() {
        combine(
            continueWatchingRepository.continueWatchingItems,
            _apiRowsMap
        ) { cwItems, apiRowsMap ->
            val validCwItems = cwItems.filter { item ->
                item.movieId.isNotBlank() &&
                item.title.isNotBlank() &&
                item.progress > 0.01f &&
                item.progress < 0.95f &&
                !item.posterPath.isNullOrBlank() &&
                !item.movieId.startsWith("test_")
            }

            val progressMap = validCwItems.associateBy({ "${it.mediaType.name}_${it.movieId}" }, { it.progress })
            
            // Deterministic Row Ordering
            val combinedRows = buildList {
                if (validCwItems.isNotEmpty()) {
                    add(Row("continue_watching", "Continue Watching", validCwItems.map { cwItem ->
                        val movie = cwItem.toMovie()
                        repository.getCachedMedia(movie.movieId, movie.mediaType) ?: movie
                    }))
                }
                
                // Add API rows in priority order if they exist
                val priorityOrder = listOf("trending", "popular_movies", "popular_series", "top_rated_movies")
                priorityOrder.forEach { id ->
                    apiRowsMap[id]?.let { add(it) }
                }
            }

            Pair(combinedRows, progressMap)
        }.onEach { (rows, progressMap) ->
            _uiState.update { current ->
                current.copy(
                    rows = rows,
                    continueWatchingProgress = progressMap,
                    loading = current.loading && rows.isEmpty()
                )
            }

            // Establish or update initial focus based on row priority
            val firstRealRow = rows.firstOrNull { !it.isPlaceholder }
            val firstMovie = firstRealRow?.movies?.firstOrNull { it.movieId.isNotBlank() }

            if (firstMovie != null) {
                val potentialFocus = FocusState(firstRealRow.id, firstMovie.movieId, firstMovie.mediaType, firstMovie)
                val initialLookahead = firstRealRow.movies.take(3)
                repository.prefetchMetadata(initialLookahead)

                if (_focusState.value == null) {
                    // Initial establishment
                    _focusState.value = potentialFocus
                    if (!firstMovie.isFullyEnriched) {
                        launchInitialHeroEnrichment(firstRealRow.id, firstMovie)
                    }
                } else if (!hasUserInteracted && _focusState.value?.rowId != potentialFocus.rowId) {
                    // Follow Row 0 if it changes (e.g. Continue Watching arrives) before user interaction
                    _focusState.value = potentialFocus
                    if (!firstMovie.isFullyEnriched) {
                        launchInitialHeroEnrichment(firstRealRow.id, firstMovie)
                    }
                }
            }
        }.launchIn(viewModelScope)
    }

    private fun launchInitialHeroEnrichment(rowId: String, movie: Movie) {
        viewModelScope.launch {
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.INITIAL_HERO_DETAIL_STARTED,
                mediaType = movie.mediaType,
                mediaId = movie.movieId
            )
            val result = try {
                repository.getMediaById(movie.movieId, movie.mediaType, requireFullDetails = false)
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.INITIAL_HERO_DETAIL_CANCELLED,
                    mediaType = movie.mediaType,
                    mediaId = movie.movieId,
                    outcome = HeroLogoTrace.Outcome.CANCELLED
                )
                throw cancellation
            } catch (exception: Exception) {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.INITIAL_HERO_DETAIL_FAILED,
                    mediaType = movie.mediaType,
                    mediaId = movie.movieId,
                    outcome = HeroLogoTrace.Outcome.FAILED
                )
                throw exception
            }

            result.onSuccess { enriched ->
                addEnrichedPreview(enriched)
                val hasLogo = !enriched.titleLogoUrl.isNullOrBlank()
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.INITIAL_HERO_DETAIL_SUCCEEDED,
                    mediaType = movie.mediaType,
                    mediaId = movie.movieId,
                    logoAvailable = hasLogo
                )
                if (_focusState.value?.movieId == movie.movieId && _focusState.value?.mediaType == movie.mediaType) {
                    _focusState.value = FocusState(rowId, movie.movieId, movie.mediaType, enriched)
                }
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.LOGO_URL_AVAILABLE,
                    mediaType = movie.mediaType,
                    mediaId = movie.movieId,
                    outcome = if (hasLogo) HeroLogoTrace.Outcome.AVAILABLE else HeroLogoTrace.Outcome.MISSING
                )
            }.onFailure {
                HeroLogoTrace.record(
                    event = HeroLogoTrace.Event.INITIAL_HERO_DETAIL_FAILED,
                    mediaType = movie.mediaType,
                    mediaId = movie.movieId,
                    outcome = HeroLogoTrace.Outcome.FAILED
                )
            }
        }
    }

    fun fetchMovies() {
        _uiState.update { it.copy(loading = true) }

        // Keep category requests independent so one unexpected failure cannot cancel the others.
        viewModelScope.launch {
            try {
                kotlinx.coroutines.supervisorScope {
                    val jobs = listOf(
                        launch {
                            loadCategory("trending", "Trending Now") {
                                repository.getTrendingMovies()
                            }
                        },
                        launch {
                            loadCategory("popular_movies", "Popular Movies") {
                                repository.getMovies(MovieListType.POPULAR)
                            }
                        },
                        launch {
                            loadCategory("popular_series", "Popular Series") {
                                repository.getSeries(TvListType.POPULAR)
                            }
                        },
                        launch {
                            loadCategory("top_rated_movies", "Top Rated Movies") {
                                repository.getMovies(MovieListType.TOP_RATED)
                            }
                        }
                    )
                    kotlinx.coroutines.joinAll(*jobs.toTypedArray())
                }
            } finally {
                // Also release the initial loading state if the parent request scope is cancelled.
                _uiState.update { it.copy(loading = false) }
            }
        }
    }

    private suspend fun loadCategory(
        id: String,
        title: String,
        request: suspend () -> Result<List<Movie>>
    ) {
        try {
            val result = request()
            val movies = result.getOrNull().orEmpty()
            val firstMovie = movies.firstOrNull()
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.CATEGORY_RESULT_RECEIVED,
                mediaType = firstMovie?.mediaType ?: if (id == "popular_series") MediaType.TV else MediaType.MOVIE,
                mediaId = firstMovie?.movieId,
                category = id,
                outcome = when {
                    result.isFailure -> HeroLogoTrace.Outcome.FAILED
                    movies.isEmpty() -> HeroLogoTrace.Outcome.EMPTY
                    else -> HeroLogoTrace.Outcome.CONTENT
                }
            )
            result.onSuccess { updateRow(id, title, it) }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.CATEGORY_REQUEST_CANCELLED,
                mediaType = if (id == "popular_series") MediaType.TV else MediaType.MOVIE,
                category = id,
                outcome = HeroLogoTrace.Outcome.CANCELLED
            )
            throw cancellation
        } catch (exception: Exception) {
            HeroLogoTrace.record(
                event = HeroLogoTrace.Event.CATEGORY_REQUEST_FAILED,
                mediaType = if (id == "popular_series") MediaType.TV else MediaType.MOVIE,
                category = id,
                outcome = HeroLogoTrace.Outcome.FAILED
            )
            Log.e("HomeViewModel", "Failed to load home category $id", exception)
        }
    }

    private fun updateRow(id: String, title: String, movies: List<Movie>) {
        if (movies.isEmpty()) return
        val cachedMovies = movies.take(20).map { m -> repository.getCachedMedia(m.movieId, m.mediaType) ?: m }
        _apiRowsMap.update { current ->
            current + (id to Row(id, title, cachedMovies))
        }
    }

    private fun updateRowMovie(movie: Movie) {
        _apiRowsMap.update { currentMap ->
            currentMap.mapValues { (_, row) ->
                val containsMovie = row.movies.any { it.movieId == movie.movieId && it.mediaType == movie.mediaType }
                if (containsMovie) {
                    val updatedMovies = row.movies.map { m ->
                        if (m.movieId == movie.movieId && m.mediaType == movie.mediaType) {
                            repository.getCachedMedia(m.movieId, m.mediaType) ?: movie
                        } else m
                    }
                    row.copy(movies = updatedMovies)
                } else {
                    row
                }
            }
        }
    }

    fun onUserNavigate() {
        hasUserInteracted = true
    }

    fun onMovieFocused(rowId: String, movieId: String, mediaType: MediaType) {
        val currentFocus = _focusState.value
        if (currentFocus != null && currentFocus.movieId == movieId && currentFocus.mediaType == mediaType && currentFocus.rowId == rowId && currentFocus.movie?.isFullyEnriched == true) {
            return
        }

        val cachedMovie = _uiState.value.rows.find { it.id == rowId }?.movies?.find { it.movieId == movieId && it.mediaType == mediaType }
        val repoCached = repository.getCachedMedia(movieId, mediaType)
        
        val activeMovie = repoCached ?: cachedMovie ?: return

        _focusState.value = FocusState(rowId, movieId, mediaType, activeMovie)

        if (!activeMovie.isFullyEnriched) {
            focusDebounceJob?.cancel()
            focusDebounceJob = viewModelScope.launch {
                delay(180L)
                repository.getMediaById(movieId, mediaType, requireFullDetails = false).onSuccess { movie ->
                    addEnrichedPreview(movie)
                    if (_focusState.value?.movieId == movieId && _focusState.value?.mediaType == mediaType && _focusState.value?.rowId == rowId) {
                        _focusState.value = FocusState(rowId, movieId, mediaType, movie)
                    }
                }
            }
        }
    }

    fun onMovieSelected(movie: Movie) {
        hasUserInteracted = true
        // Selection logic
    }

    fun requestHeroTrailer(movie: Movie) {
        if (movie.movieId.isBlank()) return
        if (activeTrailerMediaId == movie.movieId &&
            activeTrailerMediaType == movie.mediaType &&
            _heroTrailerState.value.mediaId == movie.movieId
        ) {
            return
        }

        trailerFetchJob?.cancel()
        activeTrailerMediaId = movie.movieId
        activeTrailerMediaType = movie.mediaType
        _heroTrailerState.value = HeroTrailerState(
            mediaId = movie.movieId,
            source = null,
            isLoading = false
        )

        trailerFetchJob = viewModelScope.launch {
            val graceRemainingMs =
                (HERO_TRAILER_STARTUP_GRACE_MS - (System.currentTimeMillis() - startupCreatedAtMs))
                    .coerceAtLeast(0L)
            delay(maxOf(HERO_TRAILER_DEBOUNCE_MS, graceRemainingMs))

            if (activeTrailerMediaId != movie.movieId || activeTrailerMediaType != movie.mediaType) {
                return@launch
            }

            _heroTrailerState.update { current ->
                if (current.mediaId == movie.movieId) current.copy(isLoading = true) else current
            }

            val source = withContext(Dispatchers.IO) {
                trailerService.getTrailerPlaybackSource(
                    tmdbId = movie.movieId,
                    mediaType = movie.mediaType
                )
            }

            val currentFocus = _focusState.value
            val focusMatches = currentFocus == null ||
                (currentFocus.movieId == movie.movieId && currentFocus.mediaType == movie.mediaType)
            if (activeTrailerMediaId == movie.movieId &&
                activeTrailerMediaType == movie.mediaType &&
                focusMatches
            ) {
                _heroTrailerState.value = HeroTrailerState(
                    mediaId = movie.movieId,
                    source = source,
                    isLoading = false
                )
            }
        }
    }

    fun clearHeroTrailer() {
        trailerFetchJob?.cancel()
        trailerFetchJob = null
        activeTrailerMediaId = null
        activeTrailerMediaType = null
        _heroTrailerState.value = HeroTrailerState()
    }
}

class HomeViewModelFactory(
    private val repository: MovieRepository,
    private val continueWatchingRepository: com.example.peak.data.repository.ContinueWatchingRepository,
    private val context: Context,
    private val trailerService: TrailerService = PeakDependencyProvider.getTrailerService(),
    private val settingsRepository: SettingsRepository =
        PeakDependencyProvider.getSettingsRepository(context.applicationContext ?: context)
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(HomeViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return HomeViewModel(repository, continueWatchingRepository, context, trailerService, settingsRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
