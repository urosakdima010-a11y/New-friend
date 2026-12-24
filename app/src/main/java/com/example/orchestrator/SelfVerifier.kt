package com.example.orchestrator

import com.example.data.local.VerificationReportEntity
import org.json.JSONArray
import java.util.Locale

/**
 * Real Self-Control verifier that compares collected inter-agent outputs against the original
 * user goal, detects missing pieces and logical contradictions, and nominates specific agents
 * for targeted retry before completion.
 */
object SelfVerifier {

    private val STOP_WORDS = setOf(
        "как", "что", "для", "или", "при", "это", "все", "над", "под", "без", "его",
        "мне", "мой", "мои", "мою", "нужно", "сделай", "выполни", "пожалуйста", "задачу",
        "задача", "через", "после", "перед", "тоже", "если", "когда", "чтобы", "быть"
    )

    fun verify(
        goal: String,
        assignedAgents: List<AgentRole>,
        blackboard: AgentBlackboard,
        attemptNumber: Int
    ): SelfCheckReport {
        val doneItems = mutableListOf<String>()
        val remainingItems = mutableListOf<String>()
        val contradictions = mutableListOf<String>()
        val retryAgents = linkedSetOf<AgentRole>()

        // Финальные агенты (Project Manager, Learning) запускаются после самопроверки
        val checkableAgents = assignedAgents.filter { it !in AgentRole.FINALIZERS && it != AgentRole.ORCHESTRATOR }

        // 1. Completeness across every assigned specialist agent
        checkableAgents.forEach { role ->
            val res = blackboard.getAgentResult(role)
            when {
                res == null -> {
                    remainingItems.add("${role.titleRu}: не предоставил результат")
                    retryAgents.add(role)
                }
                res.requiresUserConfirmation -> {
                    remainingItems.add("${role.titleRu}: ожидает подтверждения пользователя (${res.pendingStepDescription ?: res.summary})")
                }
                !res.success -> {
                    remainingItems.add("${role.titleRu}: ошибка — ${res.errorMessage ?: res.summary}")
                    if (role != AgentRole.SECURITY && role != AgentRole.ANDROID) {
                        retryAgents.add(role)
                    }
                }
                res.payload.trim().length < 8 -> {
                    remainingItems.add("${role.titleRu}: слишком короткий/пустой ответ")
                    retryAgents.add(role)
                }
                else -> {
                    doneItems.add("${role.titleRu}: ${res.summary}")
                }
            }
        }

        // 2. Contradiction & domain consistency checks
        val lowerGoal = goal.lowercase(Locale.ROOT)
        val allText = blackboard.allArtifactsSnapshot().values.joinToString("\n")

        // Math contradiction: user requested calculation but no numeric result exists
        if (Regex("(посчитай|вычисли|расчёт|расчет|бюджет|\\d+\\s*[+\\-*/]\\s*\\d+)").containsMatchIn(lowerGoal)) {
            val codingRes = blackboard.getAgentResult(AgentRole.CODING)
            val hasDigit = (codingRes?.payload ?: allText).any { it.isDigit() }
            if (!hasDigit || codingRes?.success != true) {
                contradictions.add("В цели есть вычисление, но подтверждённый числовой результат отсутствует.")
                if (AgentRole.CODING in assignedAgents) retryAgents.add(AgentRole.CODING)
            }
        }

        // Coding quality contradiction: stub/TODO/unclosed code fences
        val codingRes = blackboard.getAgentResult(AgentRole.CODING)
        if (codingRes != null && codingRes.success && Regex("(код|script|функц|kotlin|python|json|sql|класс|algorithm|алгоритм)").containsMatchIn(lowerGoal)) {
            val p = codingRes.payload
            val fenceCount = Regex("```").findAll(p).count()
            val hasIncompleteMarker = p.contains("TODO", ignoreCase = true) ||
                p.contains("заглушка", ignoreCase = true) ||
                p.contains("не реализовано", ignoreCase = true) ||
                p.trim().length < 25
            if (fenceCount % 2 != 0) {
                contradictions.add("Coding Agent вернул незакрытый блок кода (непарные ```).")
                retryAgents.add(AgentRole.CODING)
            } else if (hasIncompleteMarker) {
                contradictions.add("Coding Agent вернул неполный фрагмент или заглушку вместо рабочего кода.")
                retryAgents.add(AgentRole.CODING)
            }
        }

        // Research honesty contradiction: claims sources without URLs or offline disclosure
        val researchRes = blackboard.getAgentResult(AgentRole.RESEARCH)
        if (researchRes != null && researchRes.success) {
            val p = researchRes.payload.lowercase(Locale.ROOT)
            val claimsExternal = p.contains("источник:") || p.contains("ссылка:") || p.contains("по данным сайта")
            val hasUrl = p.contains("http://") || p.contains("https://")
            val disclosedLocal = p.contains("локальн") || p.contains("офлайн") || p.contains("не настроен")
            if (claimsExternal && !hasUrl && !disclosedLocal) {
                contradictions.add("Research Agent упомянул внешние источники без URL и без пометки о локальном режиме.")
                retryAgents.add(AgentRole.RESEARCH)
            }
        }

        // Security vs Android contradiction: Android claims success while Security blocked/required confirmation
        val secDecision = blackboard.securityDecision
        val androidRes = blackboard.getAgentResult(AgentRole.ANDROID)
        if (secDecision != null && androidRes != null) {
            if (secDecision.verdict == SecurityVerdict.BLOCK && androidRes.success &&
                androidRes.payload.contains("выполнен", ignoreCase = true) &&
                !androidRes.payload.contains("заблокир", ignoreCase = true)
            ) {
                contradictions.add("Противоречие безопасности: Security Agent заблокировал действие, но Android Agent отметил выполнение.")
            }
        }

        // 3. Goal keyword match score
        val goalTokens = extractKeywords(goal)
        val outputTokens = extractKeywords(allText)
        val matchedCount = if (goalTokens.isEmpty()) 1 else goalTokens.count { t ->
            outputTokens.any { it.startsWith(t.take(4)) || t.startsWith(it.take(4)) }
        }
        val goalMatchScore = if (goalTokens.isEmpty()) 100 else {
            ((matchedCount.toFloat() / goalTokens.size) * 100f).toInt().coerceIn(0, 100)
        }

        // 4. Completeness score
        val completedCount = checkableAgents.count { role ->
            val r = blackboard.getAgentResult(role)
            r != null && r.success && r.payload.trim().length >= 8
        }
        val baseCompleteness = if (checkableAgents.isEmpty()) 100 else {
            ((completedCount.toFloat() / checkableAgents.size) * 100f).toInt().coerceIn(0, 100)
        }
        val penalty = contradictions.size * 20
        val completenessScore = (baseCompleteness - penalty).coerceIn(0, 100)

        val passed = remainingItems.isEmpty() && contradictions.isEmpty() && goalMatchScore >= 40
        val summary = when {
            passed -> "Самопроверка пройдена: цель покрыта на $goalMatchScore%, полнота $completenessScore%."
            contradictions.isNotEmpty() -> "Найдены противоречия (${contradictions.size}): требуется доработка ${retryAgents.joinToString { it.shortLabel }}."
            else -> "Не завершены пункты (${remainingItems.size}): покрытие цели $goalMatchScore%, полнота $completenessScore%."
        }

        return SelfCheckReport(
            attemptNumber = attemptNumber,
            goalMatchScore = goalMatchScore,
            completenessScore = completenessScore,
            passed = passed,
            doneItems = doneItems,
            remainingItems = remainingItems,
            contradictions = contradictions,
            retryAgents = retryAgents.toList(),
            summary = summary
        )
    }

    fun toEntity(taskId: Long, report: SelfCheckReport): VerificationReportEntity =
        VerificationReportEntity(
            taskId = taskId,
            attemptNumber = report.attemptNumber,
            goalMatchScore = report.goalMatchScore,
            completenessScore = report.completenessScore,
            passed = report.passed,
            doneItemsJson = JSONArray(report.doneItems).toString(),
            remainingItemsJson = JSONArray(report.remainingItems).toString(),
            contradictionsJson = JSONArray(report.contradictions).toString(),
            retryAgentsJson = JSONArray(report.retryAgents.map { it.key }).toString(),
            summary = report.summary
        )

    fun decodeStringList(json: String): List<String> = runCatching {
        val arr = JSONArray(json)
        buildList {
            for (i in 0 until arr.length()) {
                add(arr.optString(i))
            }
        }
    }.getOrDefault(emptyList())

    private fun extractKeywords(text: String): List<String> =
        text.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 && it !in STOP_WORDS && !it.all(Char::isDigit) }
            .distinct()
            .take(18)
}
