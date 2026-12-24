package com.example.agent

import com.example.data.local.AgentTaskDao
import com.example.data.local.AgentTaskEntity
import com.example.data.local.LearningExperienceDao
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.MemoryDao
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryScope
import kotlinx.coroutines.flow.Flow
import java.util.Locale

/**
 * Coordinates long-term user-approved memory AND experience-based self-learning.
 * Learning occurs transparently via saved experience, error records, user corrections,
 * and reusable instructions — NOT by modifying underlying LLM weights.
 */
class MemoryManager(
    private val memoryDao: MemoryDao,
    private val experienceDao: LearningExperienceDao,
    private val taskDao: AgentTaskDao
) {
    val experiencesFlow: Flow<List<LearningExperienceEntity>> = experienceDao.observeAll()
    val approvedFactsFlow: Flow<List<MemoryFactEntity>> = memoryDao.observeApproved()

    /** Факты, доступные агентам и оркестратору (только доступ «Чат и агенты»). */
    suspend fun getActiveFacts(): List<MemoryFactEntity> = memoryDao.getActiveFactsInScopes(MemoryScope.FOR_AGENTS)

    suspend fun saveApprovedFact(content: String, category: String = "personal"): Long =
        memoryDao.insert(
            MemoryFactEntity(
                category = category,
                content = content.trim(),
                isApproved = true,
                isEnabled = true
            )
        )

    fun normalizeSignature(goal: String): String {
        val stopWords = setOf(
            "и", "в", "на", "с", "для", "по", "что", "как", "это", "мне", "мои", "мой",
            "пожалуйста", "выполни", "задачу", "сделай", "подготовь", "создай", "нужно", "my", "ai"
        )
        return goal
            .lowercase(Locale.getDefault())
            .replace(Regex("[^a-zа-яё0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in stopWords && !it.all(Char::isDigit) }
            .distinct()
            .sorted()
            .take(5)
            .joinToString("_")
            .ifBlank { "general_task" }
    }

    private fun tokenOverlap(a: String, b: String): Double {
        val setA = a.split("_").filter { it.isNotBlank() }.toSet()
        val setB = b.split("_").filter { it.isNotBlank() }.toSet()
        if (setA.isEmpty() || setB.isEmpty()) return 0.0
        val intersection = setA.intersect(setB).size.toDouble()
        val union = setA.union(setB).size.toDouble()
        return intersection / union
    }

    suspend fun findRelevantExperiences(goal: String, limit: Int = 5): List<LearningExperienceEntity> {
        val targetSig = normalizeSignature(goal)
        val all = experienceDao.getAllOnce()
        return all
            .map { exp ->
                val score = tokenOverlap(targetSig, exp.taskSignature) +
                    if (exp.outcome == "USER_CORRECTION") 0.25 else 0.0 +
                    if (exp.outcome == "FAILURE") 0.1 else 0.0
                exp to score
            }
            .filter { it.second >= 0.2 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    suspend fun markExperiencesApplied(experiences: List<LearningExperienceEntity>) {
        experiences.forEach { experienceDao.incrementApplied(it.id) }
    }

    suspend fun recordSuccess(
        goal: String,
        whatWorked: String,
        learnedInstruction: String
    ): Long = experienceDao.insert(
        LearningExperienceEntity(
            taskSignature = normalizeSignature(goal),
            taskGoal = goal.trim(),
            outcome = "SUCCESS",
            whatWorked = whatWorked.trim(),
            learnedInstruction = learnedInstruction.trim()
        )
    )

    suspend fun recordFailure(
        goal: String,
        errorEncountered: String,
        avoidanceInstruction: String
    ): Long = experienceDao.insert(
        LearningExperienceEntity(
            taskSignature = normalizeSignature(goal),
            taskGoal = goal.trim(),
            outcome = "FAILURE",
            errorEncountered = errorEncountered.trim(),
            learnedInstruction = avoidanceInstruction.trim()
        )
    )

    suspend fun recordUserCorrection(
        task: AgentTaskEntity,
        userFeedback: String,
        newInstruction: String
    ): Long = experienceDao.insert(
        LearningExperienceEntity(
            taskSignature = normalizeSignature(task.goal),
            taskGoal = task.goal,
            outcome = "USER_CORRECTION",
            userFeedback = userFeedback.trim(),
            learnedInstruction = newInstruction.trim()
        )
    )

    suspend fun deleteExperience(id: Long) = experienceDao.deleteById(id)

    suspend fun updateExperience(exp: LearningExperienceEntity) = experienceDao.update(exp)

    suspend fun detectRecurringTasks(): List<AutomationSuggestion> {
        val completed = taskDao.getAllOnce()
            .filter { it.status == AgentTaskStatus.COMPLETED.key }
        val scheduledSigs = taskDao.getAllOnce()
            .filter { it.isScheduled }
            .map { normalizeSignature(it.goal) }
            .toSet()

        val clusters = mutableListOf<MutableList<Pair<String, AgentTaskEntity>>>()
        for (task in completed) {
            val sig = normalizeSignature(task.goal)
            if (sig == "general_task") continue
            val existing = clusters.firstOrNull { cluster ->
                tokenOverlap(cluster.first().first, sig) >= 0.45
            }
            if (existing != null) existing.add(sig to task)
            else clusters.add(mutableListOf(sig to task))
        }

        return clusters
            .filter { it.size >= 2 && it.first().first !in scheduledSigs }
            .map { cluster ->
                AutomationSuggestion(
                    signature = cluster.first().first,
                    sampleGoal = cluster.first().second.goal,
                    occurrences = cluster.size,
                    recommendedIntervalHours = 24
                )
            }
            .sortedByDescending { it.occurrences }
    }
}
