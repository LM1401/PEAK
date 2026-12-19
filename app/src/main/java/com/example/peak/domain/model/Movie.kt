package com.example.peak.domain.model

import androidx.compose.runtime.Immutable

/**
 * Identity types for media in the PEAK ecosystem.
 */
enum class MediaType {
    MOVIE,
    TV
}

/**
 * Diagnostic tracking of title-logo provenance across TMDB, Trakt, and PEAK fallback.
 */
enum class LogoSource {
    TMDB,
    TRAKT,
    PEAK_FALLBACK
}

/**
 * Domain model for a cast member with optional avatar image URL.
 */
@Immutable
data class CastMember(
    val name: String,
    val profileUrl: String? = null
)

/**
 * Domain model for a Movie or TV Show. 
 * This is what the UI will use to display data.
 */
@Immutable
data class Movie(
    val movieId: String,
    val mediaType: MediaType = MediaType.MOVIE,
    val name: String, 
    val imageUrl: String,
    val backdropUrl: String,
    val description: String = "",
    val ageRating: String = "",
    val rating: String = "",
    val year: String = "",
    val duration: String = "",
    val cast: String = "",
    val castMembers: List<CastMember> = emptyList(),
    val director: String = "",
    val genres: String = "",
    val productionCompany: String = "",
    val brand: BrandIdentity? = null,
    val studioLogoUrl: String? = null,
    val titleLogoUrl: String? = null,
    val logoAspectRatio: Float? = null,
    val logoSource: LogoSource = LogoSource.PEAK_FALLBACK,
    val videoUrl: String? = null,
    val subTitle: String? = null, // e.g. "S3 E4 • Old Friends"
    val info: String? = null,     // e.g. "20m left"
    val season: Int? = null,
    val episode: Int? = null,
    val isEnriched: Boolean = false,
    val isFullyEnriched: Boolean = false, // True if expensive fields like cast are populated
    val imdbId: String? = null
) {
    val stableKey: String = "${mediaType.name}_$movieId"
}

@Immutable
data class Row(
    val id: String,
    val title: String,
    val movies: List<Movie>,
    val isPlaceholder: Boolean = false
)

@Immutable
data class FocusState(
    val rowId: String,
    val movieId: String,
    val mediaType: MediaType = MediaType.MOVIE,
    val movie: Movie?
)
