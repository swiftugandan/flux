package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AssistantModeEntity
import com.example.data.local.CapabilityTrustLevel
import com.example.data.local.CustomEngineConfig
import com.example.data.local.FluxDatabase
import com.example.data.local.FluxSettingsState
import com.example.di.CapabilityPackInfo
import com.example.di.FluxContainer
import com.example.fx.OpenAiCompatibleProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class SettingsUiState(
    val settings: FluxSettingsState = FluxSettingsState(),
    val modes: List<AssistantModeEntity> = FluxDatabase.builtInModes,
    val packs: List<CapabilityPackInfo> = emptyList(),
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null,
    val statusMessage: String? = null
)

class SettingsViewModel(private val container: FluxContainer) : ViewModel() {

    private val dao = container.dao
    private val preferences = container.preferences
    private val backupManager = container.backupManager

    private val _isTesting = MutableStateFlow(false)
    private val _testResult = MutableStateFlow<String?>(null)
    private val _statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferences.settingsFlow,
        dao.observeModes(),
        _isTesting,
        _testResult,
        _statusMessage
    ) { settings, modes, testing, testResult, status ->
        SettingsUiState(
            settings = settings,
            modes = modes.ifEmpty { FluxDatabase.builtInModes },
            packs = container.capabilityPacks,
            isTestingConnection = testing,
            connectionTestResult = testResult,
            statusMessage = status
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState(packs = container.capabilityPacks)
    )

    fun selectMode(modeId: String) {
        viewModelScope.launch { preferences.setActiveMode(modeId) }
    }

    fun createCustomMode(name: String, tagline: String, guidance: String) {
        viewModelScope.launch {
            val id = "mode_custom_${UUID.randomUUID().toString().take(8)}"
            dao.upsertMode(
                AssistantModeEntity(
                    id = id,
                    name = name.trim().ifBlank { "My Assistant" },
                    tagline = tagline.trim().ifBlank { "Tailored personal assistant" },
                    iconKey = "custom",
                    systemInstructions = guidance.trim().ifBlank {
                        "You are Flux, a calm, thoughtful personal assistant."
                    },
                    maxSteps = 10,
                    isBuiltIn = false
                )
            )
            preferences.setActiveMode(id)
            _statusMessage.value = "Created '${name.trim().ifBlank { "My Assistant" }}'."
        }
    }

    fun updateCustomMode(id: String, name: String, tagline: String, guidance: String) {
        viewModelScope.launch {
            val cleanName = name.trim().ifBlank { "My Assistant" }
            dao.upsertMode(
                AssistantModeEntity(
                    id = id,
                    name = cleanName,
                    tagline = tagline.trim().ifBlank { "Tailored personal assistant" },
                    iconKey = "custom",
                    systemInstructions = guidance.trim().ifBlank {
                        "You are Flux, a calm, thoughtful personal assistant."
                    },
                    maxSteps = 10,
                    isBuiltIn = false
                )
            )
            _statusMessage.value = "Updated '$cleanName'."
        }
    }

    fun deleteCustomMode(modeId: String) {
        viewModelScope.launch {
            dao.deleteCustomMode(modeId)
            if (uiState.value.settings.activeModeId == modeId) {
                preferences.setActiveMode("mode_everyday")
            }
            _statusMessage.value = "Assistant removed."
        }
    }

    fun setPackTrust(packId: String, level: CapabilityTrustLevel?) {
        viewModelScope.launch {
            if (level == null) {
                preferences.clearCapabilityPolicy(packId)
            } else {
                preferences.setCapabilityPolicy(packId, level)
            }
        }
    }

    fun setShowActivityDetails(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setShowActivityDetails(enabled)
        }
    }

    fun resetCacheStats() {
        viewModelScope.launch {
            preferences.resetTokenUsage()
            _statusMessage.value = "Cache metrics reset."
        }
    }

    fun saveCustomEngine(config: CustomEngineConfig) {
        viewModelScope.launch {
            preferences.updateCustomEngine(config)
            _testResult.value = null
            _statusMessage.value = if (config.enabled) {
                "Switched to ${config.label}."
            } else {
                "Using built-in Flux AI."
            }
        }
    }

    fun testCustomEngine(config: CustomEngineConfig) {
        viewModelScope.launch {
            _isTesting.value = true
            _testResult.value = null
            val res = OpenAiCompatibleProvider(config).testConnection()
            _isTesting.value = false
            _testResult.value = res.fold(
                onSuccess = { it },
                onFailure = { it.localizedMessage ?: "Connection failed." }
            )
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            backupManager.exportToUri(uri)
                .onSuccess { _statusMessage.value = "Backup saved cleanly." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Couldn't export backup." }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            backupManager.importFromUri(uri)
                .onSuccess { summary ->
                    val cardsPart = if (summary.livingCardsImported > 0) {
                        "${summary.livingCardsImported} card(s), "
                    } else ""
                    _statusMessage.value =
                        "Restored $cardsPart${summary.conversationsImported} chat(s), ${summary.notesImported} note(s), and ${summary.memoriesImported} memory item(s)."
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Couldn't restore backup." }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    companion object {
        fun factory(container: FluxContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SettingsViewModel(container) as T
            }
    }
}
