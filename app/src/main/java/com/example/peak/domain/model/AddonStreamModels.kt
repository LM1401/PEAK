package com.example.peak.domain.model

import com.google.gson.annotations.SerializedName

/**
 * Represents the root JSON response from a Stremio-compatible add-on stream resource request.
 * Specification: https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/api/responses/stream.md
 */
data class AddonStreamResponse(
    val streams: List<AddonStream> = emptyList()
)

/**
 * Result wrapper pairing an add-on's identity with its returned streams or isolated failure.
 */
data class AddonStreamProviderResult(
    val addonId: String,
    val addonName: String,
    val streams: List<AddonStream> = emptyList(),
    val error: Throwable? = null
)

/**
 * Individual stream result entry returned by an add-on.
 * May contain direct video URLs, torrent hashes, or external player links.
 */
data class AddonStream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val externalUrl: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val quality: String? = null,
    val ytId: String? = null,
    val sources: List<String>? = null,
    val subtitles: List<AddonStreamSubtitle>? = null,
    val clientResolve: AddonStreamClientResolve? = null,
    val behaviorHints: AddonStreamBehaviorHints? = null
)

/**
 * Optional flags and HTTP request/response hint headers provided by the add-on.
 */
data class AddonStreamBehaviorHints(
    val notVideo: Boolean = false,
    val proxyHeaders: AddonStreamProxyHeaders? = null,
    val bingeGroup: String? = null,
    val filename: String? = null,
    val audioDelayMs: Double? = null,
    val audioDelayLanguage: String? = null,
    val videoSize: Long? = null,
    val videoHash: String? = null,
    val countryWhitelist: List<String>? = null
)

/**
 * Custom request/response headers required for streaming or proxying.
 */
data class AddonStreamProxyHeaders(
    val request: Map<String, String> = emptyMap(),
    val response: Map<String, String> = emptyMap()
)

data class AddonStreamSubtitle(
    val id: String? = null,
    val url: String,
    val lang: String,
    val label: String? = null,
    val headers: Map<String, String>? = null
)

data class AddonStreamClientResolve(
    val type: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val magnetUri: String? = null,
    val sources: List<String>? = null,
    val torrentName: String? = null,
    val filename: String? = null,
    val mediaType: String? = null,
    val mediaId: String? = null,
    val mediaOnlyId: String? = null,
    val title: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val service: String? = null,
    val serviceIndex: Int? = null,
    val serviceExtension: String? = null,
    val isCached: Boolean? = null,
    val stream: AddonStreamClientResolveStream? = null
)

data class AddonStreamClientResolveStream(
    val raw: AddonStreamClientResolveRaw? = null
)

data class AddonStreamClientResolveRaw(
    val torrentName: String? = null,
    val filename: String? = null,
    val size: Long? = null,
    val folderSize: Long? = null,
    val tracker: String? = null,
    val indexer: String? = null,
    val network: String? = null,
    val parsed: AddonStreamClientResolveParsed? = null
)

data class AddonStreamClientResolveParsed(
    @SerializedName("raw_title") val rawTitle: String? = null,
    @SerializedName("parsed_title") val parsedTitle: String? = null,
    val year: Int? = null,
    val resolution: String? = null,
    val seasons: List<Int>? = null,
    val episodes: List<Int>? = null,
    val quality: String? = null,
    val hdr: List<String>? = null,
    val codec: String? = null,
    val audio: List<String>? = null,
    val channels: List<String>? = null,
    val languages: List<String>? = null,
    val group: String? = null,
    val network: String? = null,
    val edition: String? = null,
    val duration: Long? = null,
    @SerializedName("bit_depth") val bitDepth: String? = null,
    val extended: Boolean? = null,
    val theatrical: Boolean? = null,
    val remastered: Boolean? = null,
    val unrated: Boolean? = null
)
