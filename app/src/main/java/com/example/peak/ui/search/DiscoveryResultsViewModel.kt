package com.example.peak.ui.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.peak.domain.model.Movie
import com.example.peak.domain.repository.MovieRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DiscoveryResultsViewModel(
    private val movieRepository: MovieRepository
) : ViewModel() {

    private val TAG = "DiscoveryResultsVM"

    private val _uiState = MutableStateFlow(DiscoveryResultsState())
    val uiState: StateFlow<DiscoveryResultsState> = _uiState.asStateFlow()

    private var lastQueryKey: String? = null
    private var hasCollectionBackdrop: Boolean = false

    fun loadDiscoveryResults(
        title: String,
        genreIds: String? = null,
        directorId: Int? = null,
        companyId: Int? = null,
        maxRuntime: Int? = null,
        movieIds: String? = null,
        collectionId: Int? = null
    ) {
        val queryKey = listOf(
            title,
            genreIds.orEmpty(),
            directorId?.toString().orEmpty(),
            companyId?.toString().orEmpty(),
            maxRuntime?.toString().orEmpty(),
            movieIds.orEmpty(),
            collectionId?.toString().orEmpty()
        ).joinToString("|")

        if (lastQueryKey == queryKey && _uiState.value.results.isNotEmpty()) return
        lastQueryKey = queryKey

        val parsedMovieIds = movieIds
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        val categoryPill = when {
            collectionId != null -> "FRANCHISE COLLECTION"
            directorId != null -> "DIRECTOR SPOTLIGHT"
            parsedMovieIds.isNotEmpty() -> "DOUBLE FEATURE"
            companyId != null -> "STUDIO HUB"
            maxRuntime != null -> "QUICK WATCHES"
            else -> "CURATED COLLECTION"
        }

        hasCollectionBackdrop = false
        _uiState.value = DiscoveryResultsState(
            title = title,
            categoryPill = categoryPill,
            isLoading = true
        )

        viewModelScope.launch {
            try {
                if (collectionId != null) {
                    val collectionResult = movieRepository.getCollection(collectionId)
                    if (collectionResult.isSuccess) {
                        val collection = collectionResult.getOrNull()
                        val movies = collection?.movies.orEmpty()
                        val resolvedBackdrop = collection?.backdropUrl
                            ?.takeIf { it.isNotBlank() }
                            ?: movies.firstOrNull { it.backdropUrl.isNotBlank() }?.backdropUrl
                        hasCollectionBackdrop = !collection?.backdropUrl.isNullOrBlank()
                        _uiState.value = _uiState.value.copy(
                            title = collection?.title?.takeIf { it.isNotBlank() } ?: title,
                            overview = collection?.overview,
                            backdropUrl = resolvedBackdrop,
                            focusedMovie = movies.firstOrNull(),
                            results = movies,
                            isLoading = false
                        )
                    } else {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            error = "Failed to load collection"
                        )
                    }
                    return@launch
                }

                val result = when {
                    parsedMovieIds.isNotEmpty() -> movieRepository.getMoviesByIds(parsedMovieIds)
                    directorId != null -> movieRepository.getMoviesByDirector(directorId)
                    else -> movieRepository.discoverMoviesFiltered(
                        genreIds = genreIds,
                        companyId = companyId,
                        maxRuntime = maxRuntime
                    )
                }

                if (result.isSuccess) {
                    val movies = result.getOrNull() ?: emptyList()
                    val firstBackdrop = movies.firstOrNull { it.backdropUrl.isNotBlank() }?.backdropUrl
                    _uiState.value = _uiState.value.copy(
                        results = movies,
                        backdropUrl = firstBackdrop,
                        focusedMovie = movies.firstOrNull(),
                        isLoading = false
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = "Failed to load results"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Discovery load failed", e)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Unknown error"
                )
            }
        }
    }

    fun onItemFocused(item: Movie) {
        _uiState.update { current ->
            val updatedBackdrop = if (!hasCollectionBackdrop && item.backdropUrl.isNotBlank()) {
                item.backdropUrl
            } else {
                current.backdropUrl
            }
            current.copy(
                focusedMovie = item,
                backdropUrl = updatedBackdrop
            )
        }
        viewModelScope.launch {
            movieRepository.getMediaById(item.movieId, item.mediaType)
        }
    }
}

data class DiscoveryResultsState(
    val title: String = "",
    val categoryPill: String = "CURATED COLLECTION",
    val overview: String? = null,
    val backdropUrl: String? = null,
    val focusedMovie: Movie? = null,
    val isLoading: Boolean = false,
    val results: List<Movie> = emptyList(),
    val error: String? = null
)

class DiscoveryResultsViewModelFactory(
    private val movieRepository: MovieRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DiscoveryResultsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return DiscoveryResultsViewModel(movieRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
