package com.example.orchestrator

import com.example.data.local.ResourceUsageDao
import com.example.data.local.ResourceUsageEntity
import com.example.data.settings.AiProviderType
import com.example.data.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.Calendar
import kotlin.math.ceil

/**
 * Manages multi-provider selection, fallback chains, economy mode, daily cost budgets,
 * and persistent time/token/cost accounting in Room.
 */
class ResourceManager(
    private val usageDao: ResourceUsageDao
) {
    fun observeTodaySnapshot(settingsFlow: Flow<AppSettings>): Flow<ResourceSnapshot> {
        val startOfDay = startOfTodayMillis()
        return combine(
            usageDao.observeSince(startOfDay),
            settingsFlow
        ) { records, settings ->
            ResourceSnapshot(
                todayCostUsd = records.sumOf { it.estimatedCostUsd },
                dailyBudgetUsd = settings.dailyBudgetUsd.toDouble(),
                totalTokensToday = records.sumOf { it.estimatedInputTokens + it.estimatedOutputTokens },
                callsToday = records.size,
                fallbackCallsToday = records.count { it.fallbackUsed },
                totalDurationMsToday = records.sumOf { it.durationMs },
                economyMode = settings.economyMode
            )
        }
    }

    suspend fun getTodaySnapshot(settings: AppSettings): ResourceSnapshot {
        val startOfDay = startOfTodayMillis()
        val records = usageDao.getSinceOnce(startOfDay)
        return ResourceSnapshot(
            todayCostUsd = records.sumOf { it.estimatedCostUsd },
            dailyBudgetUsd = settings.dailyBudgetUsd.toDouble(),
            totalTokensToday = records.sumOf { it.estimatedInputTokens + it.estimatedOutputTokens },
            callsToday = records.size,
            fallbackCallsToday = records.count { it.fallbackUsed },
            totalDurationMsToday = records.sumOf { it.durationMs },
            economyMode = settings.economyMode
        )
    }

    fun selectProviderAndFallbacks(
        settings: AppSettings,
        complexity: TaskComplexity,
        isOnline: Boolean,
        snapshot: ResourceSnapshot,
        firebaseAvailable: Boolean = true
    ): Triple<AiProviderType, String, List<Pair<AiProviderType, String>>> =
        routeFor(settings, complexity, isOnline, snapshot, firebaseAvailable)

    /**
     * Executes an LLM prompt using the primary provider and transparently falls back across
     * backup models/providers while recording real latency, estimated tokens, and cost.
     */
    suspend fun executeWithFallback(
        taskId: Long?,
        agentRole: AgentRole,
        primaryProvider: AiProviderType,
        primaryModel: String,
        fallbackChain: List<Pair<AiProviderType, String>>,
        economyMode: Boolean,
        systemPrompt: String,
        userPrompt: String,
        runner: OrchestratorLlmRunner
    ): ModelExecutionOutcome {
        val candidates = listOf(primaryProvider to primaryModel) + fallbackChain
        val inputTokens = estimateTokens(systemPrompt + "\n" + userPrompt)
        var lastError: String? = null

        candidates.forEachIndexed { index, (provider, model) ->
            val start = System.currentTimeMillis()
            val result = runCatching {
                runner.generate(provider, model, systemPrompt, userPrompt)
            }.getOrElse { Result.failure(it) }
            val duration = (System.currentTimeMillis() - start).coerceAtLeast(1L)

            if (result.isSuccess) {
                val text = result.getOrNull().orEmpty().trim()
                if (text.isNotBlank()) {
                    val outTokens = estimateTokens(text)
                    val cost = estimateCostUsd(provider, model, inputTokens, outTokens)
                    usageDao.insert(
                        ResourceUsageEntity(
                            taskId = taskId,
                            agentRole = agentRole.key,
                            providerName = provider.key,
                            modelName = model,
                            fallbackUsed = index > 0,
                            economyMode = economyMode,
                            estimatedInputTokens = inputTokens,
                            estimatedOutputTokens = outTokens,
                            estimatedCostUsd = cost,
                            durationMs = duration
                        )
                    )
                    return ModelExecutionOutcome(
                        success = true,
                        text = text,
                        providerName = provider.key,
                        modelName = model,
                        fallbackUsed = index > 0,
                        inputTokens = inputTokens,
                        outputTokens = outTokens,
                        estimatedCostUsd = cost,
                        durationMs = duration
                    )
                } else {
                    lastError = "Модель $model вернула пустой ответ"
                }
            } else {
                lastError = result.exceptionOrNull()?.localizedMessage ?: "Сбой провайдера ${provider.key}"
            }
        }

        usageDao.insert(
            ResourceUsageEntity(
                taskId = taskId,
                agentRole = agentRole.key,
                providerName = primaryProvider.key,
                modelName = primaryModel,
                fallbackUsed = candidates.size > 1,
                economyMode = economyMode,
                estimatedInputTokens = inputTokens,
                estimatedOutputTokens = 0,
                estimatedCostUsd = 0.0,
                durationMs = 0L
            )
        )
        return ModelExecutionOutcome(
            success = false,
            text = "",
            providerName = primaryProvider.key,
            modelName = primaryModel,
            fallbackUsed = candidates.size > 1,
            errorMessage = lastError ?: "Все AI-провайдеры недоступны",
            inputTokens = inputTokens,
            outputTokens = 0,
            estimatedCostUsd = 0.0,
            durationMs = 0L
        )
    }

    suspend fun recordNonLlmUsage(
        taskId: Long?,
        agentRole: AgentRole,
        toolName: String,
        durationMs: Long
    ) {
        usageDao.insert(
            ResourceUsageEntity(
                taskId = taskId,
                agentRole = agentRole.key,
                providerName = "local_tool",
                modelName = toolName,
                fallbackUsed = false,
                economyMode = true,
                estimatedInputTokens = 0,
                estimatedOutputTokens = 0,
                estimatedCostUsd = 0.0,
                durationMs = durationMs.coerceAtLeast(1L)
            )
        )
    }

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        // Conservative estimate suitable for mixed Russian/English/code text (~3.2 chars per token).
        return ceil(text.length / 3.2).toInt().coerceAtLeast(1)
    }

    fun estimateCostUsd(
        provider: AiProviderType,
        modelName: String,
        inputTokens: Int,
        outputTokens: Int
    ): Double = estimateCost(provider, modelName, inputTokens, outputTokens)

    companion object {
        fun routeFor(
            settings: AppSettings,
            complexity: TaskComplexity,
            isOnline: Boolean,
            snapshot: ResourceSnapshot,
            firebaseAvailable: Boolean = true
        ): Triple<AiProviderType, String, List<Pair<AiProviderType, String>>> {
            val hasCustom = settings.customEndpointUrl.isNotBlank() && settings.hasCustomApiKey
            val forceOffline = settings.offlineModeForced ||
                settings.providerType == AiProviderType.OFFLINE_LOCAL ||
                !isOnline

            if (forceOffline) {
                return Triple(
                    AiProviderType.OFFLINE_LOCAL,
                    LOCAL_MODEL_NAME,
                    emptyList()
                )
            }

            // If daily API budget is exhausted, degrade safely to local engine rather than spending more.
            if (snapshot.budgetExceeded) {
                return Triple(
                    AiProviderType.OFFLINE_LOCAL,
                    LOCAL_MODEL_NAME,
                    emptyList()
                )
            }

            val economy = settings.economyMode || complexity == TaskComplexity.SIMPLE
            // Провайдеры с ключом пользователя, в порядке предпочтения после выбранного
            val keyed = buildList {
                if (settings.hasAnthropicApiKey) {
                    add(AiProviderType.ANTHROPIC_CLAUDE to if (settings.economyMode) ECONOMY_ANTHROPIC_MODEL else settings.anthropicModel)
                }
                if (settings.hasGeminiApiKey) {
                    add(AiProviderType.GEMINI_API to if (economy) ECONOMY_GEMINI_MODEL else settings.geminiPrimaryModel.ifBlank { PRIMARY_GEMINI_MODEL })
                }
                if (hasCustom) {
                    add(AiProviderType.CUSTOM_OPENAI_COMPATIBLE to settings.customModelName.ifBlank { "custom-model" })
                }
            }

            val primary: Pair<AiProviderType, String> = when {
                settings.providerType == AiProviderType.ANTHROPIC_CLAUDE && settings.hasAnthropicApiKey ->
                    keyed.first { it.first == AiProviderType.ANTHROPIC_CLAUDE }
                settings.providerType == AiProviderType.GEMINI_API && settings.hasGeminiApiKey ->
                    keyed.first { it.first == AiProviderType.GEMINI_API }
                settings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE && hasCustom ->
                    keyed.first { it.first == AiProviderType.CUSTOM_OPENAI_COMPATIBLE }
                settings.providerType == AiProviderType.FIREBASE_GEMINI && firebaseAvailable && economy ->
                    AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL
                settings.providerType == AiProviderType.FIREBASE_GEMINI && firebaseAvailable ->
                    AiProviderType.FIREBASE_GEMINI to settings.geminiPrimaryModel.ifBlank { PRIMARY_GEMINI_MODEL }
                // Выбранный провайдер недоступен (нет ключа или Firebase): берём первый настроенный
                keyed.isNotEmpty() -> keyed.first()
                firebaseAvailable -> AiProviderType.FIREBASE_GEMINI to settings.geminiPrimaryModel.ifBlank { PRIMARY_GEMINI_MODEL }
                else -> AiProviderType.OFFLINE_LOCAL to LOCAL_MODEL_NAME
            }

            // Резервная цепочка без повторов: другие ключи → Firebase (если ключей нет или он основной) → офлайн
            val chain = mutableListOf<Pair<AiProviderType, String>>()
            keyed.filter { it.first != primary.first }.forEach { chain.add(it) }
            if (firebaseAvailable && (keyed.isEmpty() || primary.first == AiProviderType.FIREBASE_GEMINI)) {
                if (primary != (AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL)) {
                    chain.add(AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL)
                }
            }
            if (primary.first != AiProviderType.OFFLINE_LOCAL) chain.add(AiProviderType.OFFLINE_LOCAL to LOCAL_MODEL_NAME)

            return Triple(primary.first, primary.second, chain.distinct())
        }

        fun estimateCost(
            provider: AiProviderType,
            modelName: String,
            inputTokens: Int,
            outputTokens: Int
        ): Double {
            if (provider == AiProviderType.OFFLINE_LOCAL) return 0.0
            val (inPerMillion, outPerMillion) = when {
                // Цены Anthropic за 1 млн токенов (вход / выход)
                modelName.startsWith("claude-fable-5-2") -> 8.0 to 40.0
                modelName.startsWith("claude-fable-5") -> 10.0 to 50.0
                modelName.startsWith("claude-opus-5-6") || modelName.startsWith("claude-opus-5-5") -> 4.0 to 20.0
                modelName.startsWith("claude-opus") -> 5.0 to 25.0
                modelName.startsWith("claude-sonnet-4") -> 3.0 to 15.0
                modelName.startsWith("claude-sonnet") -> 2.0 to 10.0
                modelName.startsWith("claude-haiku-5") -> 0.10 to 0.50
                modelName.startsWith("claude-haiku") -> 1.0 to 5.0
                modelName.contains("flash-lite", ignoreCase = true) -> 0.10 to 0.40
                modelName.contains("hydrogen", ignoreCase = true) -> 0.60 to 2.40
                provider == AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> 0.50 to 1.50
                else -> 0.35 to 1.20
            }
            return (inputTokens * inPerMillion + outputTokens * outPerMillion) / 1_000_000.0
        }

        const val PRIMARY_GEMINI_MODEL = "gemini-4-hydrogen"
        const val ECONOMY_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val LOCAL_MODEL_NAME = "offline-local-v1"
        /** Экономная модель Claude: включается только экономным режимом пользователя. */
        const val ECONOMY_ANTHROPIC_MODEL = "claude-haiku-5-5"

        fun startOfTodayMillis(): Long {
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
    }
}
