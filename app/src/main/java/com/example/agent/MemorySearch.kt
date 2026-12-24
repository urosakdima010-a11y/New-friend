package com.example.agent

import com.example.data.local.ConversationEntity
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.SkillEntity
import java.util.Locale

/**
 * Поиск по памяти без сети: факты, опыт, навыки и названия диалогов.
 * Слова сравниваются по началу (первые 5 букв), поэтому «проект», «проекта», «проекты» совпадают.
 */
object MemorySearch {

    enum class Kind(val titleRu: String) {
        FACT("Факт"),
        EXPERIENCE("Опыт"),
        SKILL("Навык"),
        CONVERSATION("Диалог")
    }

    data class Hit(val kind: Kind, val id: Long, val title: String, val snippet: String, val score: Double)

    private const val STEM = 5
    private const val MIN_WORD = 3

    fun stems(text: String): Set<String> =
        text.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= MIN_WORD }
            .map { it.take(STEM) }
            .toSet()

    /** Доля слов запроса, найденных в тексте; совпадение целой фразы даёт бонус. */
    fun score(query: String, text: String): Double {
        val q = stems(query)
        if (q.isEmpty() || text.isBlank()) return 0.0
        val t = stems(text)
        val matched = q.count { it in t }
        if (matched == 0) return 0.0
        val phraseBonus = if (text.contains(query.trim(), ignoreCase = true)) 0.5 else 0.0
        return matched.toDouble() / q.size + phraseBonus
    }

    fun search(
        query: String,
        facts: List<MemoryFactEntity>,
        experiences: List<LearningExperienceEntity> = emptyList(),
        skills: List<SkillEntity> = emptyList(),
        conversations: List<ConversationEntity> = emptyList(),
        limit: Int = 30
    ): List<Hit> {
        if (query.isBlank()) return emptyList()
        val hits = mutableListOf<Hit>()
        facts.forEach { f ->
            val s = score(query, f.content)
            if (s > 0) hits.add(Hit(Kind.FACT, f.id, f.category, f.content, s))
        }
        experiences.forEach { e ->
            val text = "${e.taskGoal} ${e.learnedInstruction} ${e.whatWorked} ${e.errorEncountered} ${e.userFeedback}"
            val s = score(query, text)
            if (s > 0) hits.add(Hit(Kind.EXPERIENCE, e.id, e.taskGoal, e.learnedInstruction, s))
        }
        skills.forEach { sk ->
            val s = score(query, "${sk.name} ${sk.description} ${sk.instruction}")
            if (s > 0) hits.add(Hit(Kind.SKILL, sk.id, sk.name, sk.description, s))
        }
        conversations.forEach { c ->
            val s = score(query, c.title)
            if (s > 0) hits.add(Hit(Kind.CONVERSATION, c.id, c.title, "", s))
        }
        return hits.sortedByDescending { it.score }.take(limit)
    }

    /** Факты для задачи: сначала подходящие по смыслу слов, затем свежие. */
    fun rankFactsForGoal(goal: String, facts: List<MemoryFactEntity>, limit: Int): List<MemoryFactEntity> {
        val scored = facts.map { it to score(goal, it.content) }
        val relevant = scored.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        val rest = facts.filter { it !in relevant }.sortedByDescending { it.createdAt }
        return (relevant + rest).take(limit)
    }
}
