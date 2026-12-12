package com.example.peak.domain.repository

import com.example.peak.domain.model.MediaType
import com.example.peak.domain.model.Movie
import kotlinx.coroutines.flow.SharedFlow

enum class MovieListType {
    TRENDING,
    POPULAR,
    NOW_PLAYING,
    TOP_RATED,
    GENRE
}

enum class TvListType {
    TRENDING,
    POPULAR,
    TOP_RATED,
    ON_THE_AIR,
    GENRE
}

data class MovieCollection(
    val collectionId: Int,
    val title: String,
    val filmCount: Int,
    val overview: String? = null,
    val backdropPath: String? = null,
    val backdropUrl: String,
    val posterUrls: List<String>,
    val movies: List<Movie>
)

/**
 * Interface defining the operations for fetching movie and TV data.
 */
interface MovieRepository {
    val enrichedMediaFlow: SharedFlow<Movie>

    fun prefetchMetadata(movies: List<Movie>)

    suspend fun getTrendingMovies(): Result<List<Movie>>
    suspend fun getTrendingSeries(): Result<List<Movie>>
    
    suspend fun getMovies(type: MovieListType, genreId: String? = null): Result<List<Movie>>
    suspend fun getMoviesMultiPage(
        type: MovieListType,
        genreId: String? = null,
        pages: Int = 2
    ): Result<List<Movie>> = if (type == MovieListType.TRENDING) getTrendingMovies() else getMovies(type, genreId)
    suspend fun getSeries(type: TvListType, genreId: String? = null): Result<List<Movie>>
    
    suspend fun searchMulti(query: String): Result<List<Movie>>
    suspend fun discoverMedia(genreIds: String): Result<List<Movie>>
    suspend fun getMoviesByDirector(directorId: Int): Result<List<Movie>> = Result.success(emptyList())
    suspend fun discoverMoviesFiltered(
        genreIds: String? = null,
        companyId: Int? = null,
        maxRuntime: Int? = null
    ): Result<List<Movie>> = Result.success(emptyList())
    suspend fun discoverMoviesAdvanced(
        cacheKey: String,
        filters: Map<String, String>,
        pages: Int = 2
    ): Result<List<Movie>> = Result.success(emptyList())
    suspend fun getMoviesByIds(movieIds: List<String>): Result<List<Movie>> = Result.success(emptyList())
    suspend fun getCollection(collectionId: Int): Result<MovieCollection> =
        Result.failure(UnsupportedOperationException("Not implemented"))

    suspend fun getMediaById(id: String, type: MediaType, requireFullDetails: Boolean = false): Result<Movie>
    suspend fun getImdbId(id: String, type: MediaType): Result<String>
    fun getCachedMedia(id: String, type: MediaType): Movie? = null
}
