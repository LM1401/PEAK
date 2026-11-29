package com.example.peak.player.network

import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object PlayerPlaybackNetworking {
    fun createOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .socketFactory(PlaybackSocketFactory())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val originalRequest = chain.call().request()
                val currentRequest = chain.request()
                
                val originalUrl = originalRequest.url
                val currentUrl = currentRequest.url
                
                val originChanged = originalUrl.scheme != currentUrl.scheme || 
                                    originalUrl.host != currentUrl.host || 
                                    originalUrl.port != currentUrl.port
                
                if (originChanged) {
                    val strippedRequest = currentRequest.newBuilder()
                        .removeHeader("Authorization")
                        .removeHeader("Cookie")
                        .removeHeader("Referer")
                        .removeHeader("Origin")
                        .build()
                    chain.proceed(strippedRequest)
                } else {
                    chain.proceed(currentRequest)
                }
            }
            .build()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun createDataSourceFactory(headers: Map<String, String> = emptyMap()): OkHttpDataSource.Factory {
        val factory = OkHttpDataSource.Factory(createOkHttpClient())
        if (headers.isNotEmpty()) {
            factory.setDefaultRequestProperties(headers.filterKeys { !it.equals("Range", ignoreCase = true) })
        }
        return factory
    }
}