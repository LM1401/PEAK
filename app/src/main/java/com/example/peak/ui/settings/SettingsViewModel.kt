package com.example.peak.ui.settings

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.peak.BuildConfig
import com.example.peak.data.repository.AddonRepository
import com.example.peak.data.repository.SettingsRepository
import com.example.peak.data.stream.DeviceCapabilities
import com.example.peak.domain.model.Addon
import com.example.peak.domain.model.ScreenStyle
import com.example.peak.trailer.HeroTrailerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel @JvmOverloads constructor(
    private val settingsRepository: SettingsRepository,
    addonRepository: AddonRepository? = null,
) : ViewModel() {

    private val cacheClearedState = MutableStateFlow(false)
    private val codecSummaryState = MutableStateFlow("Hardware Accelerated")

    private val initialAddons: List<Addon> = addonRepository?.addons?.value ?: emptyList()
    private val initialActiveAddons: Int = initialAddons.count { it.isEnabled }
    private val initialRdConfigured: Boolean = !settingsRepository.realDebridApiKey.value.isNullOrBlank()

    private val _uiState = MutableStateFlow(
        SettingsState(
            activeAddonCount = initialActiveAddons,
            totalAddonCount = initialAddons.size,
            isRdApiKeyConfigured = initialRdConfigured,
            items = buildSettingsItems(
                autoPlay = settingsRepository.autoPlayEnabled.value,
                debugMode = settingsRepository.debugModeEnabled.value,
                rdConfigured = initialRdConfigured,
                heroTrailerStyle = settingsRepository.heroTrailerStyle.value,
                movieScreenStyle = settingsRepository.movieScreenStyle.value,
                tvScreenStyle = settingsRepository.tvScreenStyle.value,
                activeAddonCount = initialActiveAddons,
                totalAddonCount = initialAddons.size,
                cacheCleared = false,
                codecSummary = codecSummaryState.value
            )
        )
    )
    val uiState: StateFlow<SettingsState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val detectedSummary = withContext(Dispatchers.Default) {
                resolveHardwareCodecSummary()
            }
            codecSummaryState.value = detectedSummary
        }

        val addonsFlow = addonRepository?.addons ?: flowOf(emptyList())
        val playbackAndDebridFlow = combine(
            settingsRepository.autoPlayEnabled,
            settingsRepository.debugModeEnabled,
            settingsRepository.realDebridApiKey
        ) { autoPlay, debugMode, rdKey ->
            Triple(autoPlay, debugMode, !rdKey.isNullOrBlank())
        }
        val screenCustomisationFlow = combine(
            settingsRepository.heroTrailerStyle,
            settingsRepository.movieScreenStyle,
            settingsRepository.tvScreenStyle
        ) { heroTrailerStyle, movieScreenStyle, tvScreenStyle ->
            Triple(heroTrailerStyle, movieScreenStyle, tvScreenStyle)
        }
        val baseSettingsFlow = combine(
            playbackAndDebridFlow,
            screenCustomisationFlow
        ) { (autoPlay, debugMode, rdConfigured), (heroTrailerStyle, movieScreenStyle, tvScreenStyle) ->
            BaseSettingsSnapshot(
                autoPlay = autoPlay,
                debugMode = debugMode,
                rdConfigured = rdConfigured,
                heroTrailerStyle = heroTrailerStyle,
                movieScreenStyle = movieScreenStyle,
                tvScreenStyle = tvScreenStyle
            )
        }

        viewModelScope.launch {
            combine(
                baseSettingsFlow,
                addonsFlow,
                cacheClearedState,
                codecSummaryState
            ) { base, addons, cacheCleared, codecSummary ->
                val activeCount = addons.count { it.isEnabled }
                CombinedSettingsSnapshot(
                    base = base,
                    activeAddonCount = activeCount,
                    totalAddonCount = addons.size,
                    cacheCleared = cacheCleared,
                    codecSummary = codecSummary
                )
            }.collectLatest { snapshot ->
                _uiState.update { currentState ->
                    currentState.copy(
                        activeAddonCount = snapshot.activeAddonCount,
                        totalAddonCount = snapshot.totalAddonCount,
                        isRdApiKeyConfigured = snapshot.base.rdConfigured,
                        items = buildSettingsItems(
                            autoPlay = snapshot.base.autoPlay,
                            debugMode = snapshot.base.debugMode,
                            rdConfigured = snapshot.base.rdConfigured,
                            heroTrailerStyle = snapshot.base.heroTrailerStyle,
                            movieScreenStyle = snapshot.base.movieScreenStyle,
                            tvScreenStyle = snapshot.base.tvScreenStyle,
                            activeAddonCount = snapshot.activeAddonCount,
                            totalAddonCount = snapshot.totalAddonCount,
                            cacheCleared = snapshot.cacheCleared,
                            codecSummary = snapshot.codecSummary
                        )
                    )
                }
            }
        }
    }

    fun onToggleItem(id: String) {
        val currentItem = _uiState.value.items.find { it.id == id } ?: return
        val newEnabled = !currentItem.isEnabled

        viewModelScope.launch {
            when (id) {
                "auto_play" -> settingsRepository.setAutoPlayEnabled(newEnabled)
                "debug_mode" -> settingsRepository.setDebugModeEnabled(newEnabled)
            }
        }
    }

    private var configServer: com.example.peak.server.PeakPhoneConfigServer? = null

    fun onActionItem(id: String, context: Context? = null) {
        when (id) {
            "clear_cache" -> {
                if (context != null) {
                    viewModelScope.launch {
                        settingsRepository.clearAppCache(context)
                        cacheClearedState.value = true
                        delay(2500L)
                        cacheClearedState.value = false
                    }
                }
            }
            "phone_setup" -> {
                startPhoneSetup()
            }
            "real_debrid" -> {
                _uiState.update {
                    it.copy(
                        showRdApiKeyDialog = true,
                        rdApiKeyInput = settingsRepository.realDebridApiKey.value ?: ""
                    )
                }
            }
            "hero_trailer_style" -> {
                viewModelScope.launch {
                    val nextStyle = settingsRepository.heroTrailerStyle.value.next()
                    settingsRepository.setHeroTrailerStyle(nextStyle)
                }
            }
            "movie_screen_style" -> {
                viewModelScope.launch {
                    val nextStyle = settingsRepository.movieScreenStyle.value.next()
                    settingsRepository.setMovieScreenStyle(nextStyle)
                }
            }
            "tv_screen_style" -> {
                viewModelScope.launch {
                    val nextStyle = settingsRepository.tvScreenStyle.value.next()
                    settingsRepository.setTvScreenStyle(nextStyle)
                }
            }
        }
    }

    fun onRdApiKeyInputChanged(newValue: String) {
        _uiState.update { it.copy(rdApiKeyInput = newValue) }
    }

    fun saveRdApiKey() {
        viewModelScope.launch {
            val key = _uiState.value.rdApiKeyInput.trim()
            settingsRepository.setRealDebridApiKey(if (key.isBlank()) null else key)
            _uiState.update { it.copy(showRdApiKeyDialog = false) }
        }
    }

    fun clearRdApiKey() {
        viewModelScope.launch {
            settingsRepository.setRealDebridApiKey(null)
            _uiState.update { it.copy(showRdApiKeyDialog = false, rdApiKeyInput = "") }
        }
    }

    fun closeRdApiKeyDialog() {
        _uiState.update { it.copy(showRdApiKeyDialog = false) }
    }

    private fun startPhoneSetup() {
        val token = java.util.UUID.randomUUID().toString().substring(0, 8)
        configServer?.stop()
        configServer = com.example.peak.server.PeakPhoneConfigServer.startServer(token) { body ->
            _uiState.update { it.copy(pendingConfigChanges = body) }
        }

        if (configServer != null) {
            val ip = getLocalIpAddress()
            val url = "http://$ip:${configServer?.listeningPort}?token=$token"
            val bitmap = com.example.peak.qr.QrCodeGenerator.generateRoundedQrCode(url)
            _uiState.update {
                it.copy(
                    showPhoneSetupDialog = true,
                    phoneSetupQrBitmap = bitmap,
                    phoneSetupUrl = url,
                    phoneSetupToken = token
                )
            }
        }
    }

    fun stopPhoneSetup() {
        configServer?.stop()
        configServer = null
        _uiState.update {
            it.copy(
                showPhoneSetupDialog = false,
                phoneSetupQrBitmap = null,
                phoneSetupUrl = null,
                phoneSetupToken = null,
                pendingConfigChanges = null
            )
        }
    }

    fun confirmConfigChanges() {
        _uiState.update { it.copy(pendingConfigChanges = null) }
    }

    fun rejectConfigChanges() {
        _uiState.update { it.copy(pendingConfigChanges = null) }
    }

    private fun getLocalIpAddress(): String {
        try {
            val en = java.net.NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            while (en.hasMoreElements()) {
                val intf = en.nextElement()
                val enumIpAddr = intf.inetAddresses
                while (enumIpAddr.hasMoreElements()) {
                    val inetAddress = enumIpAddr.nextElement()
                    if (!inetAddress.isLoopbackAddress && inetAddress is java.net.Inet4Address) {
                        return inetAddress.hostAddress ?: "127.0.0.1"
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
        return "127.0.0.1"
    }

    override fun onCleared() {
        super.onCleared()
        configServer?.stop()
    }

    companion object {
        private fun buildSettingsItems(
            autoPlay: Boolean,
            debugMode: Boolean,
            rdConfigured: Boolean,
            heroTrailerStyle: HeroTrailerStyle,
            movieScreenStyle: ScreenStyle,
            tvScreenStyle: ScreenStyle,
            activeAddonCount: Int,
            totalAddonCount: Int,
            cacheCleared: Boolean,
            codecSummary: String
        ): List<SettingsItem> {
            val addonBadge = when {
                activeAddonCount > 0 -> "$activeAddonCount Active"
                totalAddonCount > 0 -> "$totalAddonCount Disabled"
                else -> "Manage"
            }
            val deviceModel = (Build.MODEL ?: "").trim().ifEmpty { "Android TV" }

            return listOf(
                SettingsItem(
                    id = "auto_play",
                    title = "Auto-Play Next Episode",
                    subtitle = "Automatically queue and play the next episode in a series",
                    type = SettingsItemType.TOGGLE,
                    isEnabled = autoPlay,
                    category = SettingsCategoryId.PLAYBACK_VIDEO,
                    sectionTitle = "EPISODE PLAYBACK"
                ),
                SettingsItem(
                    id = "hero_trailer_style",
                    title = "Hero Trailer Style",
                    subtitle = "Presentation mode for Home screen hero video previews",
                    type = SettingsItemType.VALUE_CYCLE,
                    category = SettingsCategoryId.SCREEN_CUSTOMISATION,
                    sectionTitle = "HOME SCREEN",
                    valueBadge = heroTrailerStyle.label
                ),
                SettingsItem(
                    id = "movie_screen_style",
                    title = "Screen Style",
                    subtitle = "Choose between the Classic Movies layout or Home hero & rows layout",
                    type = SettingsItemType.VALUE_CYCLE,
                    category = SettingsCategoryId.SCREEN_CUSTOMISATION,
                    sectionTitle = "MOVIE SCREEN",
                    valueBadge = movieScreenStyle.label
                ),
                SettingsItem(
                    id = "tv_screen_style",
                    title = "Screen Style",
                    subtitle = "Choose between the Classic TV Shows layout or Home hero & rows layout",
                    type = SettingsItemType.VALUE_CYCLE,
                    category = SettingsCategoryId.SCREEN_CUSTOMISATION,
                    sectionTitle = "TV SHOW SCREEN",
                    valueBadge = tvScreenStyle.label
                ),
                SettingsItem(
                    id = "addons",
                    title = "Add-ons",
                    subtitle = "Manage installed Stremio add-ons and stream providers",
                    type = SettingsItemType.ACTION,
                    category = SettingsCategoryId.SOURCES_ADDONS,
                    sectionTitle = "STREAM PROVIDERS",
                    valueBadge = addonBadge,
                    showChevron = true
                ),
                SettingsItem(
                    id = "real_debrid",
                    title = "Real-Debrid API Key",
                    subtitle = if (rdConfigured) {
                        "High-bitrate cached stream resolution active"
                    } else {
                        "Connect your Real-Debrid key for instant cached streams"
                    },
                    type = SettingsItemType.ACTION,
                    category = SettingsCategoryId.SOURCES_ADDONS,
                    sectionTitle = "DEBRID & CLOUD CACHING",
                    valueBadge = if (rdConfigured) "Configured" else "Not Configured",
                    showChevron = true
                ),
                SettingsItem(
                    id = "phone_setup",
                    title = "Remote Phone Setup",
                    subtitle = "Configure add-ons and settings from your mobile browser",
                    type = SettingsItemType.ACTION,
                    category = SettingsCategoryId.SOURCES_ADDONS,
                    sectionTitle = "REMOTE CONFIGURATION",
                    valueBadge = "QR Setup",
                    showChevron = true
                ),
                SettingsItem(
                    id = "debug_mode",
                    title = "Debug Mode",
                    subtitle = "Show technical stream and decoder information during playback",
                    type = SettingsItemType.TOGGLE,
                    isEnabled = debugMode,
                    category = SettingsCategoryId.ABOUT_DIAGNOSTICS,
                    sectionTitle = "PLAYBACK DIAGNOSTICS"
                ),
                SettingsItem(
                    id = "clear_cache",
                    title = "Clear Cache",
                    subtitle = "Free up space by removing cached artwork and metadata",
                    type = SettingsItemType.ACTION,
                    category = SettingsCategoryId.ABOUT_DIAGNOSTICS,
                    sectionTitle = "STORAGE & MAINTENANCE",
                    valueBadge = if (cacheCleared) "Cache Cleared" else "Clear Now"
                ),
                SettingsItem(
                    id = "device_codecs",
                    title = "Hardware Video Decoding",
                    subtitle = "MediaCodec hardware acceleration on $deviceModel",
                    type = SettingsItemType.INFO,
                    category = SettingsCategoryId.ABOUT_DIAGNOSTICS,
                    sectionTitle = "SYSTEM & APPLICATION",
                    valueBadge = codecSummary
                ),
                SettingsItem(
                    id = "app_version",
                    title = "PEAK for Android TV",
                    subtitle = "Application release version",
                    type = SettingsItemType.INFO,
                    category = SettingsCategoryId.ABOUT_DIAGNOSTICS,
                    sectionTitle = "SYSTEM & APPLICATION",
                    valueBadge = "v${BuildConfig.VERSION_NAME}"
                )
            )
        }

        private fun resolveHardwareCodecSummary(): String {
            return try {
                val caps = DeviceCapabilities.instance
                val badges = buildList {
                    if (caps.supports4kHevc) add("4K HEVC")
                    else if (caps.supportsHevc) add("HEVC")
                    else if (caps.supports4kAvc) add("4K AVC")
                    if (caps.supportsDolbyVision) add("Dolby Vision")
                    else if (caps.supportsHevc10Bit) add("HDR10")
                    if (caps.supportsAv1) add("AV1")
                }
                if (badges.isEmpty()) "Hardware Accelerated" else badges.joinToString(" • ")
            } catch (_: Throwable) {
                "Hardware Accelerated"
            }
        }
    }
}

private data class BaseSettingsSnapshot(
    val autoPlay: Boolean,
    val debugMode: Boolean,
    val rdConfigured: Boolean,
    val heroTrailerStyle: HeroTrailerStyle,
    val movieScreenStyle: ScreenStyle,
    val tvScreenStyle: ScreenStyle
)

private data class CombinedSettingsSnapshot(
    val base: BaseSettingsSnapshot,
    val activeAddonCount: Int,
    val totalAddonCount: Int,
    val cacheCleared: Boolean,
    val codecSummary: String
)

class SettingsViewModelFactory @JvmOverloads constructor(
    private val settingsRepository: SettingsRepository,
    private val addonRepository: AddonRepository? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return SettingsViewModel(settingsRepository, addonRepository) as T
    }
}
