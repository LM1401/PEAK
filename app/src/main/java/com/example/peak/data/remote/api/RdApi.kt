package com.example.peak.data.remote.api

import com.google.gson.annotations.SerializedName
import okhttp3.ResponseBody
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface RdApi {
    @FormUrlEncoded
    @POST("torrents/addMagnet")
    suspend fun addMagnet(
        @Header("Authorization") auth: String,
        @Field("magnet") magnet: String
    ): RdAddMagnetResponse

    @GET("torrents")
    suspend fun getTorrents(
        @Header("Authorization") auth: String
    ): List<RdTorrentListItem>

    @GET("torrents/info/{id}")
    suspend fun getTorrentInfo(
        @Header("Authorization") auth: String,
        @Path("id") id: String
    ): RdTorrentInfo

    @FormUrlEncoded
    @POST("torrents/selectFiles/{id}")
    suspend fun selectFiles(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Field("files") files: String
    ): ResponseBody // Returns 204 No Content usually

    @FormUrlEncoded
    @POST("unrestrict/link")
    suspend fun unrestrictLink(
        @Header("Authorization") auth: String,
        @Field("link") link: String
    ): RdUnrestrictResponse

    @GET("torrents/delete/{id}")
    suspend fun deleteTorrent(
        @Header("Authorization") auth: String,
        @Path("id") id: String
    ): ResponseBody
}

data class RdAddMagnetResponse(
    val id: String,
    val uri: String
)

data class RdTorrentListItem(
    val id: String,
    val hash: String
)

data class RdTorrentInfo(
    val id: String,
    val filename: String,
    val original_filename: String,
    val hash: String,
    val bytes: Long,
    val original_bytes: Long,
    val host: String,
    val split: Int,
    val progress: Int,
    val status: String,
    val added: String,
    val files: List<RdFile>,
    val links: List<String>
)

data class RdFile(
    val id: Int,
    val path: String,
    val bytes: Long,
    val selected: Int
)

data class RdUnrestrictResponse(
    val id: String,
    val filename: String,
    val mimeType: String,
    val filesize: Long,
    val link: String,
    val host: String,
    val host_icon: String,
    val chunks: Int,
    val crc: Int,
    val download: String,
    val streamable: Int
)
