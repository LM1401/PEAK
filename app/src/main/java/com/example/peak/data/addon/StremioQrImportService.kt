package com.example.peak.data.addon

import android.content.Context
import android.util.Log
import com.example.peak.PeakDependencyProvider
import com.example.peak.data.repository.AddonRepository
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
            val body = client.newCall(request).execute().use { response ->
                response.body?.string()
            } ?: return@withContext null

            val json = JsonParser().parse(body).asJsonObject
            val resultObj = json.getAsJsonObject("result") ?: return@withContext null
            val code = resultObj.get("code")?.asString ?: return@withContext null
            
            if (code.isBlank()) return@withContext null

            val qrUrl = resultObj.get("link")?.asString?.takeIf { it.isNotBlank() } ?: "https://link.stremio.com/?code=$code"

            PairingCodeResult(code, qrUrl)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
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

                val body = client.newCall(request).execute().use { response ->
                    response.body?.string()
                }

                if (body != null) {
                    val json = JsonParser().parse(body).asJsonObject
                    if (json.has("result")) {
                        val resultElement = json.get("result")
                        
                        if (resultElement.isJsonObject) {
                            val resultObj = resultElement.asJsonObject
                            if (resultObj.has("authKey")) {
                                return@withContext resultObj.get("authKey").asString
                            } else if (resultObj.has("data")) {
                                val dataElement = resultObj.get("data")
                                if (dataElement.isJsonObject) {
                                    val dataObj = dataElement.asJsonObject
                                    if (dataObj.has("authKey")) {
                                        return@withContext dataObj.get("authKey").asString
                                    }
                                } else if (dataElement.isJsonPrimitive) {
                                    return@withContext dataElement.asString
                                }
                            }
                        } else if (resultElement.isJsonPrimitive) {
                            return@withContext resultElement.asString
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Poll error", e)
            }
            delay(2000)
        }
        null
    }

    suspend fun importStremioData(
        addonRepo: AddonRepository,
        authKey: String,
        apiClient: AddonApiClient = AddonApiClient(),
        onProgress: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val client = com.example.peak.data.remote.retrofit.RetrofitInstance.getOkHttpClient()
        var importedCount = 0
        var alreadyInstalledCount = 0
        var localSkippedCount = 0
        var manifestFailures = 0

        val queuedAddonIds = mutableListOf<String>()

        try {
            onProgress("Fetching Addons...")
            val reqBody = """{"authKey":"$authKey"}""".toRequestBody(jsonMediaType)
            val req = Request.Builder()
                .url("https://api.strem.io/api/addonCollectionGet")
                .post(reqBody)
                .build()

            val bodyStr = client.newCall(req).execute().use { res ->
                res.body?.string()
            }
            if (bodyStr != null) {
                val json = JsonParser().parse(bodyStr).asJsonObject
                if (json.has("result")) {
                    val resultObj = json.getAsJsonObject("result")
                    val addonsArray = resultObj.getAsJsonArray("addons")
                    val rawUrls = mutableListOf<String>()
                    for (i in 0 until addonsArray.size()) {
                        val url = addonsArray.get(i).asJsonObject.get("transportUrl")?.asString
                        if (url != null) {
                            rawUrls.add(url)
                        }
                    }

                    val normalizedUrls = rawUrls.map { AddonStorage.normalizeAddonUrl(it) }
                        .filter { it.isNotBlank() }
                        .distinct()

                    for (url in normalizedUrls) {
                        val lower = url.lowercase()
                        if (lower.contains("localhost") || lower.contains("127.0.0.1") || lower.contains("::1")) {
                            localSkippedCount++
                            continue
                        }

                        val existing = addonRepo.findAddonByUrl(url)
                        if (existing != null) {
                            if (existing.manifest != null) {
                                alreadyInstalledCount++
                            } else {
                                queuedAddonIds.add(existing.id)
                            }
                        } else {
                            val addResult = addonRepo.addAddon(url)
                            addResult.onSuccess { newAddon ->
                                importedCount++
                                queuedAddonIds.add(newAddon.id)
                            }.onFailure {
                                Log.w(TAG, "Failed to add addon URL $url")
                            }
                        }
                    }

                    if (queuedAddonIds.isNotEmpty()) {
                        onProgress("Fetching manifests for ${queuedAddonIds.size} addons...")
                        val semaphore = Semaphore(4)
                        coroutineScope {
                            queuedAddonIds.map { id ->
                                async {
                                    semaphore.withPermit {
                                        val res = addonRepo.fetchAndInstallManifest(id, apiClient)
                                        if (res.isFailure) {
                                            manifestFailures++
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }

                    onProgress("Addons: $importedCount new, $alreadyInstalledCount existing, $localSkippedCount local skipped")
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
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
                
            val bodyStr = client.newCall(req).execute().use { res ->
                res.body?.string()
            }
            if (bodyStr != null) {
                val json = JsonParser().parse(bodyStr).asJsonObject
                if (json.has("result")) {
                    val resultElement = json.get("result")
                    if (resultElement.isJsonArray) {
                        val resultArr = resultElement.asJsonArray
                        onProgress("Import complete: $importedCount new, $alreadyInstalledCount existing. Library: ${resultArr.size()} items.")
                    } else if (resultElement.isJsonObject) {
                        onProgress("Import complete: $importedCount new, $alreadyInstalledCount existing.")
                    } else {
                        onProgress("Import complete: $importedCount new, $alreadyInstalledCount existing.")
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed library import", e)
        }

        return@withContext true
    }
}
