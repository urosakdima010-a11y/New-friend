package com.example.orchestrator

import com.example.agent.AgentTool
import com.example.agent.AutonomyLevel
import com.example.data.local.AgentMessageEntity
import com.example.data.settings.AiProviderType

/**
 * Specialized roles coordinated by the Central Brain (AI Orchestrator).
 */
enum class AgentRole(val key: String, val titleRu: String, val shortLabel: String) {
    ORCHESTRATOR("orchestrator", "Центральный координатор", "Мозг"),
    // Ключи (key) хранятся в базе, поэтому у старых ролей они не меняются.
    // Названия соответствуют команде из ТЗ My AI 2.0.
    MEMORY("memory", "Memory Agent", "Память"),
    PLANNING("planning", "Analyst", "Анализ"),
    RESEARCH("research", "Researcher", "Поиск"),
    CODING("coding", "Developer", "Код"),
    CREATIVE("creative", "Creative", "Идеи"),
    SECURITY("security", "Security Auditor", "Защита"),
    ANDROID("android", "Android Agent", "Телефон"),
    PROJECT_MANAGER("project_manager", "Project Manager", "Проект"),
    LEARNING("learning", "Learning Agent", "Опыт");

    companion object {
        val SPECIALISTS: List<AgentRole> = listOf(
            MEMORY, PLANNING, RESEARCH, CODING, CREATIVE, SECURITY, ANDROID, PROJECT_MANAGER, LEARNING
        )

        /** Роли, которые запускаются после основного цикла и самопроверки, по порядку. */
        val FINALIZERS: List<AgentRole> = listOf(PROJECT_MANAGER, LEARNING)

        fun fromKey(key: String): AgentRole =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ORCHESTRATOR
    }
}

enum class TaskCategory(val key: String, val titleRu: String) {
    CHAT_QA("chat_qa", "Диалог и вопрос"),
    PLANNING("planning", "Планирование"),
    RESEARCH("research", "Поиск и анализ"),
    CODING("coding", "Код и вычисления"),
    CREATIVE("creative", "Идеи и творчество"),
    DEVICE_ACTION("device_action", "Действие Android"),
    MEMORY("memory", "Работа с памятью"),
    MULTI_AGENT_COMPLEX("multi_agent", "Сложная мультиагентная задача")
}

enum class TaskComplexity(val key: String, val titleRu: String) {
    SIMPLE("simple", "Простая"),
    MEDIUM("medium", "Средняя"),
    COMPLEX("complex", "Сложная")
}

enum class SecurityVerdict(val key: String, val titleRu: String) {
    APPROVE("approve", "Разрешено"),
    REQUIRE_CONFIRMATION("require_confirmation", "Нужно подтверждение"),
    BLOCK("block", "Заблокировано")
}

enum class StopReason(val key: String, val titleRu: String) {
    NONE("none", ""),
    USER_CANCELLED("cancelled", "Остановлено пользователем"),
    USER_PAUSED("paused", "Приостановлено пользователем"),
    BUDGET_LIMIT("budget_limit", "Достигнут дневной лимит расходов API"),
    LOOP_GUARD("loop_guard", "Сработала защита от бесконечного цикла"),
    MAX_RETRIES("max_retries", "Превышен лимит повторных попыток"),
    SECURITY_GATE("security_gate", "Ожидание подтверждения безопасности")
}

data class RoutingDecision(
    val category: TaskCategory,
    val complexity: TaskComplexity,
    val primaryProvider: AiProviderType,
    val primaryModel: String,
    val fallbackChain: List<Pair<AiProviderType, String>>,
    val economyApplied: Boolean,
    val requiredTools: List<AgentTool>,
    val assignedAgents: List<AgentRole>,
    val rationaleRu: String
)

data class ResourceSnapshot(
    val todayCostUsd: Double = 0.0,
    val dailyBudgetUsd: Double = 0.50,
    val totalTokensToday: Int = 0,
    val callsToday: Int = 0,
    val fallbackCallsToday: Int = 0,
    val totalDurationMsToday: Long = 0L,
    val economyMode: Boolean = false
) {
    val budgetExceeded: Boolean get() = todayCostUsd >= dailyBudgetUsd
    val budgetRatio: Float get() = if (dailyBudgetUsd <= 0.0) 1f else (todayCostUsd / dailyBudgetUsd).toFloat().coerceIn(0f, 1f)
}

data class ModelExecutionOutcome(
    val success: Boolean,
    val text: String,
    val providerName: String,
    val modelName: String,
    val fallbackUsed: Boolean,
    val errorMessage: String? = null,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val durationMs: Long = 0L
)

data class AgentArtifactResult(
    val agent: AgentRole,
    val success: Boolean,
    val artifactKey: String,
    val summary: String,
    val payload: String,
    val messageType: String = "ARTIFACT",
    val targetAgents: List<AgentRole> = listOf(AgentRole.ORCHESTRATOR),
    val errorMessage: String? = null,
    val securityVerdict: SecurityVerdict? = null,
    val requiresUserConfirmation: Boolean = false,
    val pendingStepDescription: String? = null,
    val pendingTool: AgentTool? = null,
    val durationMs: Long = 0L
)

data class SelfCheckReport(
    val attemptNumber: Int,
    val goalMatchScore: Int,
    val completenessScore: Int,
    val passed: Boolean,
    val doneItems: List<String>,
    val remainingItems: List<String>,
    val contradictions: List<String>,
    val retryAgents: List<AgentRole>,
    val summary: String
)

data class SecurityReviewDecision(
    val verdict: SecurityVerdict,
    val flaggedTools: List<AgentTool>,
    val reason: String
)

/**
 * Shared task blackboard holding real exchanged artifacts across specialized agents.
 * Persisted into Room `agent_messages` so tasks survive app restarts and recover seamlessly.
 */
class AgentBlackboard(
    val taskId: Long,
    val goal: String,
    val autonomyLevel: AutonomyLevel,
    val source: String
) {
    private val artifacts = linkedMapOf<String, String>()
    private val agentOutputs = linkedMapOf<AgentRole, AgentArtifactResult>()
    private val messages = mutableListOf<AgentMessageEntity>()
    val retryCounts = mutableMapOf<AgentRole, Int>()
    var stepCounter: Int = 0
    var securityDecision: SecurityReviewDecision? = null
    var lastVerification: SelfCheckReport? = null
    var totalDurationMs: Long = 0L
    var totalCostUsd: Double = 0.0
    var totalTokens: Int = 0
    var fallbackCount: Int = 0
    var usedModels: MutableSet<String> = linkedSetOf()

    fun putArtifact(key: String, value: String) {
        artifacts[key] = value
    }

    fun getArtifact(key: String): String = artifacts[key].orEmpty()

    fun hasArtifact(key: String): Boolean = !artifacts[key].isNullOrBlank()

    fun putAgentResult(result: AgentArtifactResult) {
        agentOutputs[result.agent] = result
        if (result.artifactKey.isNotBlank() && result.payload.isNotBlank()) {
            artifacts[result.artifactKey] = result.payload
        }
        totalDurationMs += result.durationMs
    }

    fun getAgentResult(role: AgentRole): AgentArtifactResult? = agentOutputs[role]

    fun completedAgents(): Set<AgentRole> =
        agentOutputs.filterValues { it.success }.keys

    fun allArtifactsSnapshot(): Map<String, String> = artifacts.toMap()

    fun recordMessage(msg: AgentMessageEntity) {
        messages.add(msg)
    }

    fun allMessages(): List<AgentMessageEntity> = messages.toList()

    fun restoreFromPersistedMessages(persisted: List<AgentMessageEntity>) {
        messages.clear()
        messages.addAll(persisted)
        persisted.forEach { msg ->
            val from = AgentRole.fromKey(msg.fromAgent)
            if (msg.artifactKey.isNotBlank() && msg.payload.isNotBlank()) {
                artifacts[msg.artifactKey] = msg.payload
            }
            if (from != AgentRole.ORCHESTRATOR && msg.messageType in RESTORABLE_TYPES) {
                val isPendingGate = msg.summary.startsWith("Ожидание подтверждения") ||
                    msg.payload.startsWith("Приостановлено до подтверждения")
                val success = !isPendingGate &&
                    !msg.summary.startsWith("Ошибка:") &&
                    !msg.summary.startsWith("Заблокировано:")
                agentOutputs[from] = AgentArtifactResult(
                    agent = from,
                    success = success,
                    artifactKey = msg.artifactKey,
                    summary = msg.summary,
                    payload = msg.payload,
                    messageType = msg.messageType,
                    requiresUserConfirmation = isPendingGate
                )
                if (from == AgentRole.SECURITY && msg.messageType == "SECURITY_REVIEW") {
                    val verdict = when {
                        msg.payload.contains("[BLOCK]") -> SecurityVerdict.BLOCK
                        msg.payload.contains("[REQUIRE_CONFIRMATION]") -> SecurityVerdict.REQUIRE_CONFIRMATION
                        else -> SecurityVerdict.APPROVE
                    }
                    securityDecision = SecurityReviewDecision(verdict, emptyList(), msg.summary)
                }
            }
        }
    }

    fun clearAgentForRetry(role: AgentRole) {
        val old = agentOutputs.remove(role)
        if (old != null && old.artifactKey.isNotBlank()) {
            artifacts.remove(old.artifactKey)
        }
    }

    companion object {
        private val RESTORABLE_TYPES = setOf(
            "ARTIFACT", "MEMORY_CONTEXT", "PLAN", "SECURITY_REVIEW", "ACTION_RESULT", "LEARNING_INSIGHT"
        )
    }
}

/**
 * Interface for invoking an AI model with provider/fallback tracking.
 * Easily swapped in JVM/Robolectric unit tests without network calls.
 */
fun interface OrchestratorLlmRunner {
    suspend fun generate(
        provider: AiProviderType,
        modelName: String,
        systemPrompt: String,
        userPrompt: String
    ): Result<String>
}
