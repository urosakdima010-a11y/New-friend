package com.example

import com.example.ai.AnthropicClaudeEngine
import com.example.ai.GeminiApiEngine
import com.example.data.settings.AiProviderType
import com.example.data.settings.AppSettings
import com.example.orchestrator.ResourceManager
import com.example.orchestrator.ResourceSnapshot
import com.example.orchestrator.TaskComplexity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelRouterTest {

    private fun route(settings: AppSettings, complexity: TaskComplexity = TaskComplexity.MEDIUM) =
        ResourceManager.routeFor(settings, complexity, isOnline = true, snapshot = ResourceSnapshot())

    @Test
    fun claudeKey_isPrimary_withGeminiAndOfflineFallbacks() {
        val settings = AppSettings(
            providerType = AiProviderType.ANTHROPIC_CLAUDE,
            hasAnthropicApiKey = true,
            anthropicModel = "claude-opus-5-6",
            hasGeminiApiKey = true,
            geminiPrimaryModel = "gemini-4-hydrogen"
        )
        val (provider, model, chain) = route(settings)
        assertEquals(AiProviderType.ANTHROPIC_CLAUDE, provider)
        assertEquals("claude-opus-5-6", model)
        assertEquals(AiProviderType.GEMINI_API, chain.first().first)
        assertEquals(AiProviderType.OFFLINE_LOCAL, chain.last().first)
        // Firebase не добавляется, если есть провайдеры с ключами
        assertFalse(chain.any { it.first == AiProviderType.FIREBASE_GEMINI })
    }

    @Test
    fun economyMode_switchesClaudeToHaiku() {
        val settings = AppSettings(
            providerType = AiProviderType.ANTHROPIC_CLAUDE,
            hasAnthropicApiKey = true,
            economyMode = true
        )
        val (_, model, _) = route(settings)
        assertEquals(ResourceManager.ECONOMY_ANTHROPIC_MODEL, model)
    }

    @Test
    fun selectedKeyMissing_usesFirstConfiguredProvider() {
        val settings = AppSettings(
            providerType = AiProviderType.ANTHROPIC_CLAUDE,
            hasAnthropicApiKey = false,
            hasGeminiApiKey = true
        )
        val (provider, _, _) = route(settings)
        assertEquals(AiProviderType.GEMINI_API, provider)
    }

    @Test
    fun noKeys_keepsFirebaseThenOffline() {
        val (provider, _, chain) = route(AppSettings())
        assertEquals(AiProviderType.FIREBASE_GEMINI, provider)
        assertEquals(AiProviderType.OFFLINE_LOCAL, chain.last().first)
    }

    @Test
    fun claudeCostEstimate_usesAnthropicPrices() {
        val cost = ResourceManager.estimateCost(AiProviderType.ANTHROPIC_CLAUDE, "claude-opus-5-6", 1_000_000, 1_000_000)
        assertEquals(24.0, cost, 0.0001)
    }

    @Test
    fun anthropicFeatureGates() {
        assertTrue(AnthropicClaudeEngine.supportsServerFallbacks("claude-opus-5-6"))
        assertTrue(AnthropicClaudeEngine.supportsServerFallbacks("claude-sonnet-5-6"))
        assertFalse(AnthropicClaudeEngine.supportsServerFallbacks("claude-haiku-5-5"))
        assertTrue(AnthropicClaudeEngine.supportsEffort("claude-haiku-5-5"))
        assertFalse(AnthropicClaudeEngine.supportsEffort("claude-3-haiku"))
    }

    @Test
    fun geminiResponseParsing() {
        val json = """{"candidates":[{"content":{"parts":[{"text":"При"},{"text":"вет"}]}}]}"""
        assertEquals("Привет", GeminiApiEngine.parseText(json))
        assertEquals("", GeminiApiEngine.parseText("""{"candidates":[]}"""))
        assertEquals("API key not valid", GeminiApiEngine.errorMessage("""{"error":{"message":"API key not valid"}}"""))
    }

    @Test
    fun firebaseMissing_routesToKeyedGemini_orOffline_neverFirebase() {
        val withKey = AppSettings(providerType = AiProviderType.FIREBASE_GEMINI, hasGeminiApiKey = true, geminiPrimaryModel = "gemini-4-hydrogen")
        val (p1, _, chain1) = ResourceManager.routeFor(withKey, TaskComplexity.MEDIUM, isOnline = true, snapshot = ResourceSnapshot(), firebaseAvailable = false)
        assertEquals(AiProviderType.GEMINI_API, p1)
        assertFalse(chain1.any { it.first == AiProviderType.FIREBASE_GEMINI })

        val noKeys = AppSettings(providerType = AiProviderType.FIREBASE_GEMINI)
        val (p2, _, chain2) = ResourceManager.routeFor(noKeys, TaskComplexity.MEDIUM, isOnline = true, snapshot = ResourceSnapshot(), firebaseAvailable = false)
        assertEquals(AiProviderType.OFFLINE_LOCAL, p2)
        assertTrue(chain2.isEmpty())
    }
}
