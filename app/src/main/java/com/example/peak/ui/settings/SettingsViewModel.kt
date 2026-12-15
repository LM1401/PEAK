package com.example.peak.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.peak.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsState(
        items = listOf(
            SettingsItem(
                id = "auto_play",
                title = "Auto-play next episode",
                subtitle = "Automatically start the next episode in a series",
                type = SettingsItemType.TOGGLE,
                isEnabled = settingsRepository.autoPlayEnabled.value
            ),
            SettingsItem(
                id = "debug_mode",
                title = "Debug mode",
                subtitle = "Show technical information during playback",
                type = SettingsItemType.TOGGLE,
                isEnabled = settingsRepository.debugModeEnabled.value
            ),
            SettingsItem(
                id = "hero_trailer_style",
                title = "Hero Trailer Style",
                subtitle = settingsRepository.heroTrailerStyle.value.label,
                type = SettingsItemType.ACTION
            ),
            SettingsItem(
                id = "addons",
                title = "Add-ons",
                subtitle = "Manage installed Stremio add-ons and stream providers",
                type = SettingsItemType.ACTION
            ),
            SettingsItem(
                id = "real_debrid",
                title = "Real-Debrid API Key",
                subtitle = if (settingsRepository.realDebridApiKey.value.isNullOrBlank()) "Not configured" else "Configured",
                type = SettingsItemType.ACTION
            ),
            SettingsItem(
                id = "phone_setup",
                title = "Remote Phone Setup",
                subtitle = "Configure addons and settings from your mobile browser",
                type = SettingsItemType.ACTION
            ),
            SettingsItem(
                id = "clear_cache",
                title = "Clear cache",
                subtitle = "Free up space by removing cached images and data",
                type = SettingsItemType.ACTION
            )
        )
    ))
    val uiState: StateFlow<SettingsState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.autoPlayEnabled,
                settingsRepository.debugModeEnabled,
                settingsRepository.realDebridApiKey,
                settingsRepository.heroTrailerStyle
            ) { autoPlay, debugMode, rdKey, heroTrailerStyle ->
                Quadruple(autoPlay, debugMode, rdKey, heroTrailerStyle)
            }.collectLatest { (autoPlay, debugMode, rdKey, heroTrailerStyle) ->
                _uiState.update { currentState ->
                    currentState.copy(
                        isRdApiKeyConfigured = !rdKey.isNullOrBlank(),
                        items = currentState.items.map { item ->
                            when (item.id) {
                                "auto_play" -> item.copy(isEnabled = autoPlay)
                                "debug_mode" -> item.copy(isEnabled = debugMode)
                                "hero_trailer_style" -> item.copy(subtitle = heroTrailerStyle.label)
                                "real_debrid" -> item.copy(subtitle = if (rdKey.isNullOrBlank()) "Not configured" else "Configured")
                                else -> item
                            }
                        }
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
                    }
                }
            }
            "phone_setup" -> {
                startPhoneSetup(context)
            }
            "real_debrid" -> {
                _uiState.update { it.copy(showRdApiKeyDialog = true, rdApiKeyInput = settingsRepository.realDebridApiKey.value ?: "") }
            }
            "hero_trailer_style" -> {
                viewModelScope.launch {
                    val nextStyle = settingsRepository.heroTrailerStyle.value.next()
                    settingsRepository.setHeroTrailerStyle(nextStyle)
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

    private fun startPhoneSetup(context: Context?) {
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
        // TODO: Apply pendingConfigChanges to storage
        _uiState.update { it.copy(pendingConfigChanges = null) }
    }

    fun rejectConfigChanges() {
        _uiState.update { it.copy(pendingConfigChanges = null) }
    }

    private fun getLocalIpAddress(): String {
        try {
            val en = java.net.NetworkInterface.getNetworkInterfaces()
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
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

class SettingsViewModelFactory(
    private val settingsRepository: SettingsRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return SettingsViewModel(settingsRepository) as T
    }
}
