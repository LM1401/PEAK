package com.example.peak.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.peak.domain.model.ScreenStyle
import com.example.peak.trailer.HeroTrailerStyle

/**
 * Persistence layer for application settings using SharedPreferences.
 * Manages user configurations independently of content libraries.
 */
open class SettingsStorage(
    context: Context,
    private val prefs: SharedPreferences? = try {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (e: Exception) {
        null
    }
) {
    companion object {
        private const val PREFS_NAME = "peak_settings_prefs"
        private const val KEY_AUTO_PLAY = "pref_auto_play"
        private const val KEY_DEBUG_MODE = "pref_debug_mode"
        private const val KEY_REAL_DEBRID_API_KEY = "pref_real_debrid_api_key"
        private const val KEY_HERO_TRAILER_STYLE = "pref_hero_trailer_style"
        private const val KEY_MOVIE_SCREEN_STYLE = "pref_movie_screen_style"
        private const val KEY_TV_SCREEN_STYLE = "pref_tv_screen_style"

        public const val DEFAULT_AUTO_PLAY = true
        public const val DEFAULT_DEBUG_MODE = false
        val DEFAULT_HERO_TRAILER_STYLE: HeroTrailerStyle = HeroTrailerStyle.DEFAULT
        val DEFAULT_MOVIE_SCREEN_STYLE: ScreenStyle = ScreenStyle.DEFAULT
        val DEFAULT_TV_SCREEN_STYLE: ScreenStyle = ScreenStyle.DEFAULT
    }

    open fun getAutoPlayEnabled(): Boolean {
        return try {
            prefs?.getBoolean(KEY_AUTO_PLAY, DEFAULT_AUTO_PLAY) ?: DEFAULT_AUTO_PLAY
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read auto_play preference", e)
            DEFAULT_AUTO_PLAY
        }
    }

    open fun setAutoPlayEnabled(enabled: Boolean) {
        try {
            prefs?.edit()?.putBoolean(KEY_AUTO_PLAY, enabled)?.apply()
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write auto_play preference", e)
        }
    }

    open fun getDebugModeEnabled(): Boolean {
        return try {
            prefs?.getBoolean(KEY_DEBUG_MODE, DEFAULT_DEBUG_MODE) ?: DEFAULT_DEBUG_MODE
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read debug_mode preference", e)
            DEFAULT_DEBUG_MODE
        }
    }

    open fun setDebugModeEnabled(enabled: Boolean) {
        try {
            prefs?.edit()?.putBoolean(KEY_DEBUG_MODE, enabled)?.apply()
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write debug_mode preference", e)
        }
    }

    open fun getRealDebridApiKey(): String? {
        return try {
            prefs?.getString(KEY_REAL_DEBRID_API_KEY, null)
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read real_debrid_api_key preference", e)
            null
        }
    }

    open fun setRealDebridApiKey(apiKey: String?) {
        try {
            if (apiKey.isNullOrBlank()) {
                prefs?.edit()?.remove(KEY_REAL_DEBRID_API_KEY)?.apply()
            } else {
                prefs?.edit()?.putString(KEY_REAL_DEBRID_API_KEY, apiKey)?.apply()
            }
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write real_debrid_api_key preference", e)
        }
    }

    open fun getHeroTrailerStyle(): HeroTrailerStyle {
        return try {
            val raw = prefs?.getString(KEY_HERO_TRAILER_STYLE, DEFAULT_HERO_TRAILER_STYLE.storageValue)
            HeroTrailerStyle.fromStorageValue(raw)
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read hero_trailer_style preference", e)
            DEFAULT_HERO_TRAILER_STYLE
        }
    }

    open fun setHeroTrailerStyle(style: HeroTrailerStyle) {
        try {
            prefs?.edit()?.putString(KEY_HERO_TRAILER_STYLE, style.storageValue)?.apply()
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write hero_trailer_style preference", e)
        }
    }

    open fun getMovieScreenStyle(): ScreenStyle {
        return try {
            val raw = prefs?.getString(KEY_MOVIE_SCREEN_STYLE, DEFAULT_MOVIE_SCREEN_STYLE.storageValue)
            ScreenStyle.fromStorageValue(raw)
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read movie_screen_style preference", e)
            DEFAULT_MOVIE_SCREEN_STYLE
        }
    }

    open fun setMovieScreenStyle(style: ScreenStyle) {
        try {
            prefs?.edit()?.putString(KEY_MOVIE_SCREEN_STYLE, style.storageValue)?.apply()
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write movie_screen_style preference", e)
        }
    }

    open fun getTvScreenStyle(): ScreenStyle {
        return try {
            val raw = prefs?.getString(KEY_TV_SCREEN_STYLE, DEFAULT_TV_SCREEN_STYLE.storageValue)
            ScreenStyle.fromStorageValue(raw)
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to read tv_screen_style preference", e)
            DEFAULT_TV_SCREEN_STYLE
        }
    }

    open fun setTvScreenStyle(style: ScreenStyle) {
        try {
            prefs?.edit()?.putString(KEY_TV_SCREEN_STYLE, style.storageValue)?.apply()
        } catch (e: Exception) {
            Log.e("SETTINGS_STORAGE", "Failed to write tv_screen_style preference", e)
        }
    }
}
