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
        snapshot: ResourceSnapshot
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

        val chain = mutableListOf<Pair<AiProviderType, String>>()
        val primary: Pair<AiProviderType, String> = when {
            settings.economyMode && settings.providerType == AiProviderType.FIREBASE_GEMINI -> {
                AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL
            }
            settings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE && hasCustom -> {
                AiProviderType.CUSTOM_OPENAI_COMPATIBLE to settings.customModelName.ifBlank { "custom-model" }
            }
            complexity == TaskComplexity.SIMPLE && settings.providerType == AiProviderType.FIREBASE_GEMINI -> {
                AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL
            }
            else -> {
                AiProviderType.FIREBASE_GEMINI to settings.geminiPrimaryModel.ifBlank { PRIMARY_GEMINI_MODEL }
            }
        }

        // Build ordered fallback chain without duplicates.
        if (primary != (AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL)) {
            chain.add(AiProviderType.FIREBASE_GEMINI to ECONOMY_GEMINI_MODEL)
        }
        if (hasCustom && primary.first != AiProviderType.CUSTOM_OPENAI_COMPATIBLE) {
            chain.add(AiProviderType.CUSTOM_OPENAI_COMPATIBLE to settings.customModelName.ifBlank { "custom-model" })
        }
        chain.add(AiProviderType.OFFLINE_LOCAL to LOCAL_MODEL_NAME)

        return Triple(primary.first, primary.second, chain.distinct())
    }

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
    ): Double {
        if (provider == AiProviderType.OFFLINE_LOCAL) return 0.0
        val (inPerMillion, outPerMillion) = when {
            modelName.contains("flash-lite", ignoreCase = true) -> 0.10 to 0.40
            modelName.contains("hydrogen", ignoreCase = true) -> 0.60 to 2.40
            provider == AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> 0.50 to 1.50
            else -> 0.35 to 1.20
        }
        return (inputTokens * inPerMillion + outputTokens * outPerMillion) / 1_000_000.0
    }

    companion object {
        const val PRIMARY_GEMINI_MODEL = "gemini-4-hydrogen"
        const val ECONOMY_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val LOCAL_MODEL_NAME = "offline-local-v1"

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
