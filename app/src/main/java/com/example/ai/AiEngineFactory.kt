package com.example.ai

import android.content.Context
import com.example.data.settings.AiProviderType
import com.example.data.settings.SettingsRepository

/**
 * Единая точка выбора движка по провайдеру — для чата, агента и оркестратора.
 */
class AiEngineFactory(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val offline = OfflineRuleBasedEngine()
    private val custom = CustomCloudProviderEngine(settingsRepository)

    fun engineFor(provider: AiProviderType, model: String? = null): AiProviderEngine = when (provider) {
        AiProviderType.OFFLINE_LOCAL -> offline
        AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> custom
        AiProviderType.FIREBASE_GEMINI -> FirebaseGeminiEngine(context) { model ?: "gemini-4-hydrogen" }
        AiProviderType.GEMINI_API -> GeminiApiEngine(settingsRepository, model, context)
        AiProviderType.ANTHROPIC_CLAUDE -> AnthropicClaudeEngine(settingsRepository, model, context)
    }
}
