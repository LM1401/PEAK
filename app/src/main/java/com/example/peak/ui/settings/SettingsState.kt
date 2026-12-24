package com.example.peak.ui.settings

data class SettingsState(
    val items: List<SettingsItem> = emptyList(),
    val activeAddonCount: Int = 0,
    val totalAddonCount: Int = 0,
    val showPhoneSetupDialog: Boolean = false,
    val phoneSetupQrBitmap: android.graphics.Bitmap? = null,
    val phoneSetupUrl: String? = null,
    val phoneSetupToken: String? = null,
    val pendingConfigChanges: String? = null,
    val showRdApiKeyDialog: Boolean = false,
    val rdApiKeyInput: String = "",
    val isRdApiKeyConfigured: Boolean = false
)
