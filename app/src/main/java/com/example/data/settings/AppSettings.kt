package com.example.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.agent.AutonomyLevel
import com.example.core.SecureKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.myAiDataStore: DataStore<Preferences> by preferencesDataStore(name = "my_ai_settings")

enum class AppLanguage(val code: String, val labelRu: String, val labelEn: String) {
    RUSSIAN("ru", "Русский", "Russian"),
    ENGLISH("en", "English", "English")
}

enum class ThemeMode(val key: String, val labelRu: String) {
    DARK("dark", "Тёмная"),
    LIGHT("light", "Светлая"),
    SYSTEM("system", "Системная")
}

enum class AiProviderType(val key: String, val titleRu: String, val subtitleRu: String) {
    FIREBASE_GEMINI(
        "firebase_gemini",
        "Gemini (Firebase AI Logic)",
        "Встроенное облачное подключение без API-ключей"
    ),
    CUSTOM_OPENAI_COMPATIBLE(
        "custom_openai",
        "Свой облачный провайдер",
        "OpenAI-совместимый HTTPS endpoint с вашим ключом"
    ),
    GEMINI_API(
        "gemini_api",
        "Gemini API (ключ Google)",
        "Gemini по вашему API-ключу из Google AI Studio, без Firebase"
    ),
    ANTHROPIC_CLAUDE(
        "anthropic_claude",
        "Claude (ключ Anthropic)",
        "Модели Claude по вашему API-ключу Anthropic"
    ),
    OFFLINE_LOCAL(
        "offline_local",
        "Офлайн-режим",
        "Локальный движок (готово к подключению on-device LLM)"
    )
}

/** Модель Claude по умолчанию; пользователь может указать другую в настройках. */
const val DEFAULT_ANTHROPIC_MODEL = "claude-opus-5-6"

data class AppSettings(
    val language: AppLanguage = AppLanguage.RUSSIAN,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val providerType: AiProviderType = AiProviderType.FIREBASE_GEMINI,
    val geminiPrimaryModel: String = "gemini-4-hydrogen",
    val customEndpointUrl: String = "",
    val customModelName: String = "",
    val hasCustomApiKey: Boolean = false,
    val customApiKeyMasked: String = "",
    val hasGeminiApiKey: Boolean = false,
    val geminiApiKeyMasked: String = "",
    val hasAnthropicApiKey: Boolean = false,
    val anthropicApiKeyMasked: String = "",
    val hasGitHubToken: Boolean = false,
    val disabledPlugins: Set<String> = emptySet(),
    val appLockEnabled: Boolean = false,
    val secureScreen: Boolean = false,
    val gitHubTokenMasked: String = "",
    val anthropicModel: String = DEFAULT_ANTHROPIC_MODEL,
    val offlineModeForced: Boolean = false,
    val searchEnabled: Boolean = false,
    val searchBackendUrl: String = "",
    val hasSearchApiKey: Boolean = false,
    val searchApiKeyMasked: String = "",
    val autoSpeakReplies: Boolean = false,
    val ttsRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsLocaleTag: String = "ru-RU",
    val speechLocaleTag: String = "ru-RU",
    /** Имя голоса Android TTS; пусто — голос по умолчанию для языка. */
    val ttsVoiceName: String = "",
    /** Непрерывный голосовой диалог: после ответа снова слушать. */
    val continuousVoiceDialog: Boolean = false,
    val useMemoryInPrompts: Boolean = true,
    val suggestMemoryFacts: Boolean = true,
    val confirmSensitiveActions: Boolean = true,
    val defaultAutonomyLevel: AutonomyLevel = AutonomyLevel.AUTONOMOUS,
    val economyMode: Boolean = false,
    val dailyBudgetUsd: Float = 0.50f,
    val maxTaskRetries: Int = 2,
    val maxOrchestrationSteps: Int = 12,
    val enableSelfVerification: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PROVIDER_TYPE = stringPreferencesKey("provider_type")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
        val CUSTOM_ENDPOINT = stringPreferencesKey("custom_endpoint")
        val CUSTOM_MODEL = stringPreferencesKey("custom_model")
        val CUSTOM_API_KEY_ENC = stringPreferencesKey("custom_api_key_enc")
        val CUSTOM_API_KEY_MASK = stringPreferencesKey("custom_api_key_mask")
        val GEMINI_API_KEY_ENC = stringPreferencesKey("gemini_api_key_enc")
        val GEMINI_API_KEY_MASK = stringPreferencesKey("gemini_api_key_mask")
        val ANTHROPIC_API_KEY_ENC = stringPreferencesKey("anthropic_api_key_enc")
        val ANTHROPIC_API_KEY_MASK = stringPreferencesKey("anthropic_api_key_mask")
        val ANTHROPIC_MODEL = stringPreferencesKey("anthropic_model")
        val GITHUB_TOKEN_ENC = stringPreferencesKey("github_token_enc")
        val DISABLED_PLUGINS = stringSetPreferencesKey("disabled_plugins")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val SECURE_SCREEN = booleanPreferencesKey("secure_screen")
        val GITHUB_TOKEN_MASK = stringPreferencesKey("github_token_mask")
        val OFFLINE_FORCED = booleanPreferencesKey("offline_forced")
        val SEARCH_ENABLED = booleanPreferencesKey("search_enabled")
        val SEARCH_BACKEND_URL = stringPreferencesKey("search_backend_url")
        val SEARCH_API_KEY_ENC = stringPreferencesKey("search_api_key_enc")
        val SEARCH_API_KEY_MASK = stringPreferencesKey("search_api_key_mask")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_LOCALE = stringPreferencesKey("tts_locale")
        val SPEECH_LOCALE = stringPreferencesKey("speech_locale")
        val TTS_VOICE = stringPreferencesKey("tts_voice")
        val CONTINUOUS_VOICE = booleanPreferencesKey("continuous_voice")
        val USE_MEMORY = booleanPreferencesKey("use_memory")
        val SUGGEST_MEMORY = booleanPreferencesKey("suggest_memory")
        val CONFIRM_ACTIONS = booleanPreferencesKey("confirm_actions")
        val AUTONOMY_LEVEL = stringPreferencesKey("autonomy_level")
        val ECONOMY_MODE = booleanPreferencesKey("economy_mode")
        val DAILY_BUDGET_USD = floatPreferencesKey("daily_budget_usd")
        val MAX_TASK_RETRIES = intPreferencesKey("max_task_retries")
        val MAX_ORCH_STEPS = intPreferencesKey("max_orch_steps")
        val SELF_VERIFICATION = booleanPreferencesKey("self_verification")
    }

    val settingsFlow: Flow<AppSettings> = context.myAiDataStore.data.map { prefs ->
        val encCustom = prefs[Keys.CUSTOM_API_KEY_ENC].orEmpty()
        val encSearch = prefs[Keys.SEARCH_API_KEY_ENC].orEmpty()
        AppSettings(
            language = AppLanguage.entries.firstOrNull { it.code == prefs[Keys.LANGUAGE] }
                ?: AppLanguage.RUSSIAN,
            themeMode = ThemeMode.entries.firstOrNull { it.key == prefs[Keys.THEME_MODE] }
                ?: ThemeMode.DARK,
            providerType = AiProviderType.entries.firstOrNull { it.key == prefs[Keys.PROVIDER_TYPE] }
                ?: AiProviderType.FIREBASE_GEMINI,
            geminiPrimaryModel = prefs[Keys.GEMINI_MODEL]?.takeIf { it.isNotBlank() }
                ?: "gemini-4-hydrogen",
            customEndpointUrl = prefs[Keys.CUSTOM_ENDPOINT].orEmpty(),
            customModelName = prefs[Keys.CUSTOM_MODEL].orEmpty(),
            hasCustomApiKey = encCustom.isNotBlank(),
            customApiKeyMasked = prefs[Keys.CUSTOM_API_KEY_MASK].orEmpty(),
            hasGeminiApiKey = prefs[Keys.GEMINI_API_KEY_ENC].orEmpty().isNotBlank(),
            geminiApiKeyMasked = prefs[Keys.GEMINI_API_KEY_MASK].orEmpty(),
            hasAnthropicApiKey = prefs[Keys.ANTHROPIC_API_KEY_ENC].orEmpty().isNotBlank(),
            anthropicApiKeyMasked = prefs[Keys.ANTHROPIC_API_KEY_MASK].orEmpty(),
            hasGitHubToken = prefs[Keys.GITHUB_TOKEN_ENC].orEmpty().isNotBlank(),
            disabledPlugins = prefs[Keys.DISABLED_PLUGINS].orEmpty(),
            appLockEnabled = prefs[Keys.APP_LOCK] ?: false,
            secureScreen = prefs[Keys.SECURE_SCREEN] ?: false,
            gitHubTokenMasked = prefs[Keys.GITHUB_TOKEN_MASK].orEmpty(),
            anthropicModel = prefs[Keys.ANTHROPIC_MODEL]?.takeIf { it.isNotBlank() } ?: DEFAULT_ANTHROPIC_MODEL,
            offlineModeForced = prefs[Keys.OFFLINE_FORCED] ?: false,
            searchEnabled = prefs[Keys.SEARCH_ENABLED] ?: false,
            searchBackendUrl = prefs[Keys.SEARCH_BACKEND_URL].orEmpty(),
            hasSearchApiKey = encSearch.isNotBlank(),
            searchApiKeyMasked = prefs[Keys.SEARCH_API_KEY_MASK].orEmpty(),
            autoSpeakReplies = prefs[Keys.AUTO_SPEAK] ?: false,
            ttsRate = (prefs[Keys.TTS_RATE] ?: 1.0f).coerceIn(0.6f, 1.6f),
            ttsPitch = (prefs[Keys.TTS_PITCH] ?: 1.0f).coerceIn(0.7f, 1.3f),
            ttsLocaleTag = prefs[Keys.TTS_LOCALE]?.takeIf { it.isNotBlank() } ?: "ru-RU",
            speechLocaleTag = prefs[Keys.SPEECH_LOCALE]?.takeIf { it.isNotBlank() } ?: "ru-RU",
            ttsVoiceName = prefs[Keys.TTS_VOICE].orEmpty(),
            continuousVoiceDialog = prefs[Keys.CONTINUOUS_VOICE] ?: false,
            useMemoryInPrompts = prefs[Keys.USE_MEMORY] ?: true,
            suggestMemoryFacts = prefs[Keys.SUGGEST_MEMORY] ?: true,
            confirmSensitiveActions = prefs[Keys.CONFIRM_ACTIONS] ?: true,
            defaultAutonomyLevel = AutonomyLevel.entries.firstOrNull { it.key == prefs[Keys.AUTONOMY_LEVEL] }
                ?: AutonomyLevel.AUTONOMOUS,
            economyMode = prefs[Keys.ECONOMY_MODE] ?: false,
            dailyBudgetUsd = (prefs[Keys.DAILY_BUDGET_USD] ?: 0.50f).coerceIn(0.05f, 10.0f),
            maxTaskRetries = (prefs[Keys.MAX_TASK_RETRIES] ?: 2).coerceIn(0, 5),
            maxOrchestrationSteps = (prefs[Keys.MAX_ORCH_STEPS] ?: 12).coerceIn(4, 24),
            enableSelfVerification = prefs[Keys.SELF_VERIFICATION] ?: true
        )
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun updateLanguage(language: AppLanguage) {
        context.myAiDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun updateThemeMode(mode: ThemeMode) {
        context.myAiDataStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun updateProviderType(type: AiProviderType) {
        context.myAiDataStore.edit { it[Keys.PROVIDER_TYPE] = type.key }
    }

    suspend fun updateGeminiModel(model: String) {
        context.myAiDataStore.edit { it[Keys.GEMINI_MODEL] = model.trim() }
    }

    suspend fun updateCustomProvider(endpointUrl: String, modelName: String) {
        context.myAiDataStore.edit {
            it[Keys.CUSTOM_ENDPOINT] = endpointUrl.trim()
            it[Keys.CUSTOM_MODEL] = modelName.trim()
        }
    }

    /**
     * Encrypts and stores the user-provided API key via Android Keystore.
     * Returns false if encryption fails so the caller never falls back to plaintext storage.
     */
    suspend fun saveCustomApiKey(plainKey: String): Boolean {
        val trimmed = plainKey.trim()
        if (trimmed.isEmpty()) {
            context.myAiDataStore.edit {
                it.remove(Keys.CUSTOM_API_KEY_ENC)
                it.remove(Keys.CUSTOM_API_KEY_MASK)
            }
            return true
        }
        val encrypted = SecureKeyStore.encrypt(trimmed) ?: return false
        val masked = SecureKeyStore.maskKey(trimmed)
        context.myAiDataStore.edit {
            it[Keys.CUSTOM_API_KEY_ENC] = encrypted
            it[Keys.CUSTOM_API_KEY_MASK] = masked
        }
        return true
    }

    /** Ключ Gemini API (Google AI Studio). Пустая строка удаляет ключ. */
    suspend fun saveGeminiApiKey(plainKey: String): Boolean =
        saveEncrypted(Keys.GEMINI_API_KEY_ENC, Keys.GEMINI_API_KEY_MASK, plainKey)

    suspend fun readDecryptedGeminiApiKey(): String =
        SecureKeyStore.decrypt(context.myAiDataStore.data.first()[Keys.GEMINI_API_KEY_ENC].orEmpty())

    /** Ключ Anthropic API. Пустая строка удаляет ключ. */
    suspend fun saveAnthropicApiKey(plainKey: String): Boolean =
        saveEncrypted(Keys.ANTHROPIC_API_KEY_ENC, Keys.ANTHROPIC_API_KEY_MASK, plainKey)

    suspend fun readDecryptedAnthropicApiKey(): String =
        SecureKeyStore.decrypt(context.myAiDataStore.data.first()[Keys.ANTHROPIC_API_KEY_ENC].orEmpty())

    suspend fun setAppLock(enabled: Boolean) { context.myAiDataStore.edit { it[Keys.APP_LOCK] = enabled } }
    suspend fun setSecureScreen(enabled: Boolean) { context.myAiDataStore.edit { it[Keys.SECURE_SCREEN] = enabled } }

    suspend fun setPluginEnabled(id: String, enabled: Boolean) {
        context.myAiDataStore.edit {
            val current = it[Keys.DISABLED_PLUGINS].orEmpty()
            it[Keys.DISABLED_PLUGINS] = if (enabled) current - id else current + id
        }
    }

    /** Личный токен GitHub (fine-grained). Пустая строка удаляет токен. */
    suspend fun saveGitHubToken(plainToken: String): Boolean =
        saveEncrypted(Keys.GITHUB_TOKEN_ENC, Keys.GITHUB_TOKEN_MASK, plainToken)

    suspend fun readDecryptedGitHubToken(): String =
        SecureKeyStore.decrypt(context.myAiDataStore.data.first()[Keys.GITHUB_TOKEN_ENC].orEmpty())

    suspend fun updateAnthropicModel(model: String) {
        context.myAiDataStore.edit { it[Keys.ANTHROPIC_MODEL] = model.trim() }
    }

    private suspend fun saveEncrypted(
        encKey: androidx.datastore.preferences.core.Preferences.Key<String>,
        maskKey: androidx.datastore.preferences.core.Preferences.Key<String>,
        plainKey: String
    ): Boolean {
        val trimmed = plainKey.trim()
        if (trimmed.isEmpty()) {
            context.myAiDataStore.edit {
                it.remove(encKey)
                it.remove(maskKey)
            }
            return true
        }
        val encrypted = SecureKeyStore.encrypt(trimmed) ?: return false
        context.myAiDataStore.edit {
            it[encKey] = encrypted
            it[maskKey] = SecureKeyStore.maskKey(trimmed)
        }
        return true
    }

    suspend fun readDecryptedCustomApiKey(): String {
        val encrypted = context.myAiDataStore.data.first()[Keys.CUSTOM_API_KEY_ENC].orEmpty()
        return SecureKeyStore.decrypt(encrypted)
    }

    suspend fun updateOfflineForced(offline: Boolean) {
        context.myAiDataStore.edit { it[Keys.OFFLINE_FORCED] = offline }
    }

    suspend fun updateSearchSettings(enabled: Boolean, backendUrl: String) {
        context.myAiDataStore.edit {
            it[Keys.SEARCH_ENABLED] = enabled
            it[Keys.SEARCH_BACKEND_URL] = backendUrl.trim()
        }
    }

    suspend fun updateSearchEnabled(enabled: Boolean) {
        context.myAiDataStore.edit { it[Keys.SEARCH_ENABLED] = enabled }
    }

    suspend fun saveSearchApiKey(plainKey: String): Boolean {
        val trimmed = plainKey.trim()
        if (trimmed.isEmpty()) {
            context.myAiDataStore.edit {
                it.remove(Keys.SEARCH_API_KEY_ENC)
                it.remove(Keys.SEARCH_API_KEY_MASK)
            }
            return true
        }
        val encrypted = SecureKeyStore.encrypt(trimmed) ?: return false
        context.myAiDataStore.edit {
            it[Keys.SEARCH_API_KEY_ENC] = encrypted
            it[Keys.SEARCH_API_KEY_MASK] = SecureKeyStore.maskKey(trimmed)
        }
        return true
    }

    suspend fun readDecryptedSearchApiKey(): String {
        val encrypted = context.myAiDataStore.data.first()[Keys.SEARCH_API_KEY_ENC].orEmpty()
        return SecureKeyStore.decrypt(encrypted)
    }

    suspend fun updateVoiceSettings(
        autoSpeak: Boolean? = null,
        rate: Float? = null,
        pitch: Float? = null,
        ttsLocale: String? = null,
        speechLocale: String? = null,
        voiceName: String? = null,
        continuousDialog: Boolean? = null
    ) {
        context.myAiDataStore.edit { prefs ->
            voiceName?.let { prefs[Keys.TTS_VOICE] = it }
            continuousDialog?.let { prefs[Keys.CONTINUOUS_VOICE] = it }
            autoSpeak?.let { prefs[Keys.AUTO_SPEAK] = it }
            rate?.let { prefs[Keys.TTS_RATE] = it.coerceIn(0.6f, 1.6f) }
            pitch?.let { prefs[Keys.TTS_PITCH] = it.coerceIn(0.7f, 1.3f) }
            ttsLocale?.let { prefs[Keys.TTS_LOCALE] = it }
            speechLocale?.let { prefs[Keys.SPEECH_LOCALE] = it }
        }
    }

    suspend fun updatePrivacySettings(
        useMemory: Boolean? = null,
        suggestMemory: Boolean? = null,
        confirmActions: Boolean? = null
    ) {
        context.myAiDataStore.edit { prefs ->
            useMemory?.let { prefs[Keys.USE_MEMORY] = it }
            suggestMemory?.let { prefs[Keys.SUGGEST_MEMORY] = it }
            confirmActions?.let { prefs[Keys.CONFIRM_ACTIONS] = it }
        }
    }

    suspend fun updateAutonomyLevel(level: AutonomyLevel) {
        context.myAiDataStore.edit { it[Keys.AUTONOMY_LEVEL] = level.key }
    }

    suspend fun updateResourceControls(
        economyMode: Boolean? = null,
        dailyBudgetUsd: Float? = null,
        maxTaskRetries: Int? = null,
        maxOrchestrationSteps: Int? = null,
        enableSelfVerification: Boolean? = null
    ) {
        context.myAiDataStore.edit { prefs ->
            economyMode?.let { prefs[Keys.ECONOMY_MODE] = it }
            dailyBudgetUsd?.let { prefs[Keys.DAILY_BUDGET_USD] = it.coerceIn(0.05f, 10.0f) }
            maxTaskRetries?.let { prefs[Keys.MAX_TASK_RETRIES] = it.coerceIn(0, 5) }
            maxOrchestrationSteps?.let { prefs[Keys.MAX_ORCH_STEPS] = it.coerceIn(4, 24) }
            enableSelfVerification?.let { prefs[Keys.SELF_VERIFICATION] = it }
        }
    }
}
