package com.example.peak.data.addon

import android.content.Context
import android.util.Log
import com.example.peak.PeakDependencyProvider
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

object StremioQrImportService {
    private const val TAG = "StremioQrImportService"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    data class PairingCodeResult(
        val code: String,
        val qrUrl: String
    )

    suspend fun createPairingCode(): PairingCodeResult? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://link.stremio.com/api/v2/create?type=Create")
                .get()
                .build()

            val client = com.example.peak.data.remote.retrofit.RetrofitInstance.getOkHttpClient()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: return@withContext null

            val json = JsonParser().parse(body).asJsonObject
            val code = json.get("code")?.asString ?: return@withContext null
            val qrUrl = "https://stremio.com/link?type=Create&code=$code"

            PairingCodeResult(code, qrUrl)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create pairing code", e)
            null
        }
    }

    suspend fun pollForAuthKey(code: String, maxAttempts: Int = 60): String? = withContext(Dispatchers.IO) {
        val client = com.example.peak.data.remote.retrofit.RetrofitInstance.getOkHttpClient()

        for (i in 0 until maxAttempts) {
            try {
                val request = Request.Builder()
                    .url("https://link.stremio.com/api/v2/read?type=Read&code=$code")
                    .get()
                    .build()

                val response = client.newCall(request).execute()
                val body = response.body?.string()

                if (body != null) {
                    val json = JsonParser().parse(body).asJsonObject
                    if (json.has("result")) {
                        val result = json.getAsJsonObject("result")
                        if (result.has("authKey")) {
                            return@withContext result.get("authKey").asString
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Poll error", e)
            }
            delay(2000)
        }
        null
    }

    suspend fun importStremioData(addonRepo: com.example.peak.data.repository.AddonRepository, authKey: String, onProgress: (String) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val client = com.example.peak.data.remote.retrofit.RetrofitInstance.getOkHttpClient()
        var success = false

        try {
            onProgress("Fetching Addons...")
            val reqBody = """{"authKey":"$authKey"}""".toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("https://api.strem.io/api/addonCollectionGet")
                .post(reqBody)
                .build()

            val res = client.newCall(req).execute()
            val bodyStr = res.body?.string()
            if (bodyStr != null) {
                val json = JsonParser().parse(bodyStr).asJsonObject
                if (json.has("result")) {
                    val resultObj = json.getAsJsonObject("result")
                    val addonsArray = resultObj.getAsJsonArray("addons")
                    val urls = mutableListOf<String>()
                    for (i in 0 until addonsArray.size()) {
                        val url = addonsArray.get(i).asJsonObject.get("transportUrl")?.asString
                        if (url != null) {
                            urls.add(url)
                        }
                    }

                    urls.forEach { url ->
                        addonRepo.addAddon(url)
                    }
                    onProgress("Imported ${urls.size} addons")
                    success = true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed addon import", e)
        }

        // 2. Fetch Library (Watchlist & History)
        try {
            onProgress("Fetching Library...")
            val reqBody = """{"authKey":"$authKey","collection":"libraryItem"}""".toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("https://api.strem.io/api/datastoreGet")
                .post(reqBody)
                .build()
                
            val res = client.newCall(req).execute()
            val bodyStr = res.body?.string()
            if (bodyStr != null) {
                val json = JsonParser().parse(bodyStr).asJsonObject
                if (json.has("result")) {
                    val resultArr = json.getAsJsonArray("result")
                    // Note: Would map IMDb IDs to TMDB IDs via TmdbApi here
                    onProgress("Found ${resultArr.size()} library items")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed library import", e)
        }

        return@withContext success
    }
}
