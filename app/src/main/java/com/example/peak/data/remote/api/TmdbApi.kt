package com.example.peak.data.remote.api

import com.example.peak.data.remote.dto.TmdbMovie
import com.example.peak.data.remote.dto.TmdbResponse
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

/**
 * Retrofit interface for TMDB API.
 */
interface TmdbApi {
    @GET("trending/movie/week")
    suspend fun getTrending(
        @Query("page") page: Int = 1
    ): TmdbResponse

    @GET("trending/tv/week")
    suspend fun getTrendingTv(): TmdbResponse

    @GET("movie/{movie_id}")
    suspend fun getMovieDetails(
        @Path("movie_id") movieId: String,
        @Query("append_to_response") append: String,
        @Query("include_image_language") includeImageLanguage: String? = null
    ): TmdbMovie

    @GET("tv/{tv_id}")
    suspend fun getTvDetails(
        @Path("tv_id") tvId: String,
        @Query("append_to_response") append: String,
        @Query("include_image_language") includeImageLanguage: String? = null
    ): TmdbMovie

    // MOVIE CATEGORIES
    @GET("movie/popular")
    suspend fun getPopularMovies(
        @Query("page") page: Int = 1
    ): TmdbResponse

    @GET("movie/top_rated")
    suspend fun getTopRatedMovies(
        @Query("page") page: Int = 1
    ): TmdbResponse

    @GET("movie/now_playing")
    suspend fun getNowPlayingMovies(
        @Query("page") page: Int = 1
    ): TmdbResponse

    @GET("discover/movie")
    suspend fun discoverMovies(
        @Query("with_genres") genreId: String,
        @Query("page") page: Int = 1
    ): TmdbResponse

    @GET("search/multi")
    suspend fun searchMulti(
        @Query("query") query: String
    ): TmdbResponse

    // TV CATEGORIES
    @GET("tv/popular")
    suspend fun getPopularSeries(): TmdbResponse

    @GET("tv/top_rated")
    suspend fun getTopRatedSeries(): TmdbResponse

    @GET("tv/on_the_air")
    suspend fun getOnTheAirSeries(): TmdbResponse

    @GET("discover/tv")
    suspend fun discoverSeries(
        @Query("with_genres") genreId: String
    ): TmdbResponse

    @GET("discover/movie")
    suspend fun discoverAdvancedMovies(
        @QueryMap filters: Map<String, String>,
        @Query("page") page: Int
    ): TmdbResponse

    @GET("discover/tv")
    suspend fun discoverAdvancedSeries(
        @QueryMap filters: Map<String, String>,
        @Query("page") page: Int
    ): TmdbResponse

    @GET("find/{external_id}")
    suspend fun findByExternalId(
        @Path("external_id") externalId: String,
        @Query("external_source") externalSource: String = "imdb_id"
    ): com.example.peak.data.remote.dto.TmdbFindResponse

    @GET("person/{person_id}/movie_credits")
    suspend fun getPersonMovieCredits(
        @Path("person_id") personId: Int
    ): com.example.peak.data.remote.dto.TmdbPersonMovieCreditsResponse

    @GET("collection/{collection_id}")
    suspend fun getCollectionDetails(
        @Path("collection_id") collectionId: Int
    ): com.example.peak.data.remote.dto.TmdbCollectionResponse

    @GET("movie/{movie_id}/videos")
    suspend fun getMovieVideos(
        @Path("movie_id") movieId: Int,
        @Query("language") language: String? = "en-US"
    ): com.example.peak.data.remote.dto.TmdbVideosResponse

    @GET("tv/{tv_id}/videos")
    suspend fun getTvVideos(
        @Path("tv_id") tvId: Int,
        @Query("language") language: String? = "en-US"
    ): com.example.peak.data.remote.dto.TmdbVideosResponse
}
