package com.example.peak.data.repository

import android.content.Context
import android.util.Log
import com.example.peak.data.settings.SettingsStorage
import com.example.peak.domain.model.ScreenStyle
import com.example.peak.trailer.HeroTrailerStyle
import com.example.peak.ui.image.PeakImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe repository managing application preferences and settings persistence.
 * Acts as the authoritative single source of truth for user settings.
 */
class SettingsRepository(
    private val storage: SettingsStorage
) {
    private val mutex = Mutex()

    private val _autoPlayEnabled = MutableStateFlow(storage.getAutoPlayEnabled())
    val autoPlayEnabled: StateFlow<Boolean> = _autoPlayEnabled.asStateFlow()

    private val _debugModeEnabled = MutableStateFlow(storage.getDebugModeEnabled())
    val debugModeEnabled: StateFlow<Boolean> = _debugModeEnabled.asStateFlow()

    private val _realDebridApiKey = MutableStateFlow(storage.getRealDebridApiKey())
    val realDebridApiKey: StateFlow<String?> = _realDebridApiKey.asStateFlow()

    private val _heroTrailerStyle = MutableStateFlow(storage.getHeroTrailerStyle())
    val heroTrailerStyle: StateFlow<HeroTrailerStyle> = _heroTrailerStyle.asStateFlow()

    private val _movieScreenStyle = MutableStateFlow(storage.getMovieScreenStyle())
    val movieScreenStyle: StateFlow<ScreenStyle> = _movieScreenStyle.asStateFlow()

    private val _tvScreenStyle = MutableStateFlow(storage.getTvScreenStyle())
    val tvScreenStyle: StateFlow<ScreenStyle> = _tvScreenStyle.asStateFlow()

    suspend fun setAutoPlayEnabled(enabled: Boolean) = mutex.withLock {
        if (_autoPlayEnabled.value == enabled) return@withLock
        _autoPlayEnabled.value = enabled
        withContext(Dispatchers.IO) {
            storage.setAutoPlayEnabled(enabled)
        }
    }

    suspend fun setDebugModeEnabled(enabled: Boolean) = mutex.withLock {
        if (_debugModeEnabled.value == enabled) return@withLock
        _debugModeEnabled.value = enabled
        withContext(Dispatchers.IO) {
            storage.setDebugModeEnabled(enabled)
        }
    }

    suspend fun setRealDebridApiKey(apiKey: String?) = mutex.withLock {
        if (_realDebridApiKey.value == apiKey) return@withLock
        _realDebridApiKey.value = apiKey
        withContext(Dispatchers.IO) {
            storage.setRealDebridApiKey(apiKey)
        }
    }

    suspend fun setHeroTrailerStyle(style: HeroTrailerStyle) = mutex.withLock {
        if (_heroTrailerStyle.value == style) return@withLock
        _heroTrailerStyle.value = style
        withContext(Dispatchers.IO) {
            storage.setHeroTrailerStyle(style)
        }
    }

    suspend fun setMovieScreenStyle(style: ScreenStyle) = mutex.withLock {
        if (_movieScreenStyle.value == style) return@withLock
        _movieScreenStyle.value = style
        withContext(Dispatchers.IO) {
            storage.setMovieScreenStyle(style)
        }
    }

    suspend fun setTvScreenStyle(style: ScreenStyle) = mutex.withLock {
        if (_tvScreenStyle.value == style) return@withLock
        _tvScreenStyle.value = style
        withContext(Dispatchers.IO) {
            storage.setTvScreenStyle(style)
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun clearAppCache(context: Context) = withContext(Dispatchers.IO) {
        try {
            val imageLoader = PeakImageLoader.getInstance(context)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        } catch (e: Exception) {
            Log.e("SETTINGS_REPO", "Failed to clear application cache", e)
        }
    }
}
