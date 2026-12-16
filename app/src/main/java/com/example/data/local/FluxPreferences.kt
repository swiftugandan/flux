package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.fx.FxTokenUsage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.fluxDataStore by preferencesDataStore(name = "flux_settings")

enum class CapabilityTrustLevel {
    AUTO_ALLOW,
    ASK,
    DISABLED
}

data class CustomEngineConfig(
    val enabled: Boolean = false,
    val label: String = "Custom Endpoint",
    val baseUrl: String = "http://10.0.2.2:11434/v1",
    val modelId: String = "llama3.2",
    val apiKey: String = ""
)

data class CacheEfficiencyStats(
    val totalPromptTokens: Long = 0L,
    val totalCachedPromptTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val totalSteps: Long = 0L
) {
    val cacheHitRatePercent: Int
        get() = if (totalPromptTokens <= 0L) 0
        else ((totalCachedPromptTokens * 100L) / totalPromptTokens).toInt().coerceIn(0, 100)
}

data class FluxSettingsState(
    val activeModeId: String = "mode_everyday",
    val showSubtleActivityDetails: Boolean = false,
    val customEngine: CustomEngineConfig = CustomEngineConfig(),
    val capabilityPolicies: Map<String, CapabilityTrustLevel> = emptyMap(),
    val cacheStats: CacheEfficiencyStats = CacheEfficiencyStats()
)

class FluxPreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_MODE_ID = stringPreferencesKey("active_mode_id")
        val SHOW_ACTIVITY_DETAILS = booleanPreferencesKey("show_activity_details")
        val CUSTOM_ENGINE_ENABLED = booleanPreferencesKey("custom_engine_enabled")
        val CUSTOM_ENGINE_LABEL = stringPreferencesKey("custom_engine_label")
        val CUSTOM_ENGINE_BASE_URL = stringPreferencesKey("custom_engine_base_url")
        val CUSTOM_ENGINE_MODEL = stringPreferencesKey("custom_engine_model")
        val CUSTOM_ENGINE_API_KEY = stringPreferencesKey("custom_engine_api_key")
        val CAPABILITY_POLICIES_JSON = stringPreferencesKey("capability_policies_json")
        val TOTAL_PROMPT_TOKENS = longPreferencesKey("total_prompt_tokens")
        val TOTAL_CACHED_PROMPT_TOKENS = longPreferencesKey("total_cached_prompt_tokens")
        val TOTAL_OUTPUT_TOKENS = longPreferencesKey("total_output_tokens")
        val TOTAL_MODEL_STEPS = longPreferencesKey("total_model_steps")
    }

    val settingsFlow: Flow<FluxSettingsState> = context.fluxDataStore.data.map { prefs ->
        FluxSettingsState(
            activeModeId = prefs[Keys.ACTIVE_MODE_ID] ?: "mode_everyday",
            showSubtleActivityDetails = prefs[Keys.SHOW_ACTIVITY_DETAILS] ?: false,
            customEngine = CustomEngineConfig(
                enabled = prefs[Keys.CUSTOM_ENGINE_ENABLED] ?: false,
                label = prefs[Keys.CUSTOM_ENGINE_LABEL] ?: "Custom Endpoint",
                baseUrl = prefs[Keys.CUSTOM_ENGINE_BASE_URL] ?: "http://10.0.2.2:11434/v1",
                modelId = prefs[Keys.CUSTOM_ENGINE_MODEL] ?: "llama3.2",
                apiKey = prefs[Keys.CUSTOM_ENGINE_API_KEY] ?: ""
            ),
            capabilityPolicies = decodePolicies(prefs[Keys.CAPABILITY_POLICIES_JSON]),
            cacheStats = CacheEfficiencyStats(
                totalPromptTokens = prefs[Keys.TOTAL_PROMPT_TOKENS] ?: 0L,
                totalCachedPromptTokens = prefs[Keys.TOTAL_CACHED_PROMPT_TOKENS] ?: 0L,
                totalOutputTokens = prefs[Keys.TOTAL_OUTPUT_TOKENS] ?: 0L,
                totalSteps = prefs[Keys.TOTAL_MODEL_STEPS] ?: 0L
            )
        )
    }

    suspend fun currentSettings(): FluxSettingsState = settingsFlow.first()

    suspend fun setActiveMode(modeId: String) {
        context.fluxDataStore.edit { it[Keys.ACTIVE_MODE_ID] = modeId }
    }

    suspend fun setShowActivityDetails(enabled: Boolean) {
        context.fluxDataStore.edit { it[Keys.SHOW_ACTIVITY_DETAILS] = enabled }
    }

    suspend fun updateCustomEngine(config: CustomEngineConfig) {
        context.fluxDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_ENGINE_ENABLED] = config.enabled
            prefs[Keys.CUSTOM_ENGINE_LABEL] = config.label.trim().ifBlank { "Custom Endpoint" }
            prefs[Keys.CUSTOM_ENGINE_BASE_URL] = config.baseUrl.trim()
            prefs[Keys.CUSTOM_ENGINE_MODEL] = config.modelId.trim()
            prefs[Keys.CUSTOM_ENGINE_API_KEY] = config.apiKey.trim()
        }
    }

    suspend fun setCapabilityPolicy(capabilityKey: String, level: CapabilityTrustLevel) {
        context.fluxDataStore.edit { prefs ->
            val current = decodePolicies(prefs[Keys.CAPABILITY_POLICIES_JSON]).toMutableMap()
            current[capabilityKey] = level
            prefs[Keys.CAPABILITY_POLICIES_JSON] = encodePolicies(current)
        }
    }

    suspend fun clearCapabilityPolicy(capabilityKey: String) {
        context.fluxDataStore.edit { prefs ->
            val current = decodePolicies(prefs[Keys.CAPABILITY_POLICIES_JSON]).toMutableMap()
            current.remove(capabilityKey)
            prefs[Keys.CAPABILITY_POLICIES_JSON] = encodePolicies(current)
        }
    }

    suspend fun recordTokenUsage(usage: FxTokenUsage) {
        if (!usage.hasData) return
        context.fluxDataStore.edit { prefs ->
            prefs[Keys.TOTAL_PROMPT_TOKENS] = (prefs[Keys.TOTAL_PROMPT_TOKENS] ?: 0L) + usage.promptTokens.toLong()
            prefs[Keys.TOTAL_CACHED_PROMPT_TOKENS] =
                (prefs[Keys.TOTAL_CACHED_PROMPT_TOKENS] ?: 0L) + usage.cachedPromptTokens.toLong()
            prefs[Keys.TOTAL_OUTPUT_TOKENS] =
                (prefs[Keys.TOTAL_OUTPUT_TOKENS] ?: 0L) + usage.outputTokens.toLong() + usage.thoughtTokens.toLong()
            prefs[Keys.TOTAL_MODEL_STEPS] = (prefs[Keys.TOTAL_MODEL_STEPS] ?: 0L) + 1L
        }
    }

    suspend fun resetTokenUsage() {
        context.fluxDataStore.edit { prefs ->
            prefs[Keys.TOTAL_PROMPT_TOKENS] = 0L
            prefs[Keys.TOTAL_CACHED_PROMPT_TOKENS] = 0L
            prefs[Keys.TOTAL_OUTPUT_TOKENS] = 0L
            prefs[Keys.TOTAL_MODEL_STEPS] = 0L
        }
    }

    private fun decodePolicies(raw: String?): Map<String, CapabilityTrustLevel> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, CapabilityTrustLevel>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                runCatching { CapabilityTrustLevel.valueOf(v) }.getOrNull()?.let {
                    result[k] = it
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun encodePolicies(map: Map<String, CapabilityTrustLevel>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.name) }
        return obj.toString()
    }
}
