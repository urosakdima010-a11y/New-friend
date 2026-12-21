package com.example.agent

import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.SkillDao
import com.example.data.local.SkillEntity
import kotlinx.coroutines.flow.Flow
import java.util.Locale

class SkillsManager(private val skillDao: SkillDao) {
    val skillsFlow: Flow<List<SkillEntity>> = skillDao.observeAll()

    suspend fun ensureDefaultSkillsSeeded() {
        if (skillDao.count() > 0) return
        val defaults = listOf(
            SkillEntity(
                name = "Планирование дня",
                description = "Читает локальные напоминания и память, затем составляет структурированный план на день.",
                instruction = "1. Проверь текущую дату и время.\n2. Прочитай активные напоминания и одобренную память.\n3. Составь реалистичный план из 4–6 приоритетных шагов без перегрузки.",
                requiredPermissions = "Не требуются",
                inputDescription = "Список задач или пожелания на день",
                outputDescription = "Структурированный план с приоритетами",
                validationRule = "Непустой список минимум из 3 пунктов",
                toolName = AgentTool.AI_REASONING.key,
                isEnabled = true,
                isUserCreated = false
            ),
            SkillEntity(
                name = "Точный расчёт",
                description = "Вычисляет арифметические выражения и бюджетные оценки безопасно на устройстве.",
                instruction = "1. Извлеки числовое выражение.\n2. Выполни вычисление локальным калькулятором.\n3. Проверь результат на корректность (нет NaN или деления на ноль).",
                requiredPermissions = "Не требуются (работает офлайн)",
                inputDescription = "Математическое выражение или числа",
                outputDescription = "Точное числовое значение",
                validationRule = "Результат должен содержать число",
                toolName = AgentTool.MATH_CALCULATE.key,
                isEnabled = true,
                isUserCreated = false
            ),
            SkillEntity(
                name = "Сводка памяти и задач",
                description = "Формирует единый локальный отчёт по одобренным фактам памяти и активным напоминаниям.",
                instruction = "1. Считай активные напоминания.\n2. Считай включённые факты памяти.\n3. Объедини данные в короткую сводку для пользователя.",
                requiredPermissions = "Не требуются (локальная Room DB)",
                inputDescription = "Запрос на обзор дел и памяти",
                outputDescription = "Короткая текстовая сводка",
                validationRule = "Упомянуто текущее время или статус задач",
                toolName = AgentTool.LIST_REMINDERS.key,
                isEnabled = true,
                isUserCreated = false
            ),
            SkillEntity(
                name = "Подготовка напоминания",
                description = "Распознаёт время и текст напоминания, создаёт локальную запись и планирует уведомление.",
                instruction = "1. Определи текст и время срабатывания.\n2. Проверь, что время в будущем.\n3. Создай напоминание через AlarmManager.",
                requiredPermissions = "POST_NOTIFICATIONS (опционально SCHEDULE_EXACT_ALARM)",
                inputDescription = "Текст задачи и относительное/точное время",
                outputDescription = "Сохранённое напоминание с ID",
                validationRule = "Подтверждён ID нового напоминания",
                toolName = AgentTool.CREATE_REMINDER.key,
                isEnabled = true,
                isUserCreated = false
            )
        )
        defaults.forEach { skillDao.insert(it) }
    }

    suspend fun findMatchingSkill(goal: String): SkillEntity? {
        val lower = goal.lowercase(Locale.getDefault())
        val enabled = skillDao.getEnabledOnce()
        val keywordsByTool = mapOf(
            "планирование дня" to listOf("план на день", "распорядок", "расписание", "составь план"),
            "точный расчёт" to listOf("посчитай", "вычисли", "бюджет", "расчёт", "расчет", "сколько будет"),
            "сводка памяти и задач" to listOf("сводка", "что ты помнишь", "мои дела", "обзор задач"),
            "подготовка напоминания" to listOf("напомни", "напоминание", "поставь таймер")
        )
        return enabled.firstOrNull { skill ->
            val nameMatch = skill.name.lowercase(Locale.getDefault()) in lower
            val kwMatch = keywordsByTool[skill.name.lowercase(Locale.getDefault())]
                ?.any { it in lower } == true
            val descTokens = skill.description.lowercase(Locale.getDefault())
                .split(Regex("[^a-zа-яё0-9]+"))
                .filter { it.length >= 5 }
            val overlapCount = descTokens.count { it in lower }
            nameMatch || kwMatch || overlapCount >= 2
        }
    }

    suspend fun recordSkillResult(skillId: Long?, succeeded: Boolean) {
        if (skillId == null) return
        skillDao.recordUsage(skillId, if (succeeded) 1 else 0)
    }

    suspend fun createUserSkill(
        name: String,
        description: String,
        instruction: String,
        requiredPermissions: String,
        inputDescription: String,
        outputDescription: String,
        validationRule: String,
        toolName: String = AgentTool.AI_REASONING.key
    ): Long = skillDao.insert(
        SkillEntity(
            name = name.trim(),
            description = description.trim(),
            instruction = instruction.trim(),
            requiredPermissions = requiredPermissions.trim().ifBlank { "Не требуются" },
            inputDescription = inputDescription.trim().ifBlank { "Произвольная цель пользователя" },
            outputDescription = outputDescription.trim().ifBlank { "Проверенный текстовый отчёт" },
            validationRule = validationRule.trim().ifBlank { "Непустой проверенный результат" },
            toolName = toolName,
            isEnabled = true,
            isUserCreated = true
        )
    )

    suspend fun createSkillFromCompletedTask(
        task: AgentTaskEntity,
        steps: List<AgentStepEntity>,
        customName: String? = null
    ): Long {
        val permissions = buildSet {
            steps.forEach { step ->
                when (AgentTool.fromKey(step.toolName)) {
                    AgentTool.CREATE_REMINDER -> add("POST_NOTIFICATIONS")
                    AgentTool.WEB_SEARCH -> add("HTTPS-бэкенд поиска")
                    AgentTool.OPEN_APP, AgentTool.OPEN_SETTING -> add("Подтверждение Android Intent")
                    else -> {}
                }
            }
        }.joinToString(", ").ifBlank { "Не требуются" }

        val instruction = steps.mapIndexed { idx, s ->
            "${idx + 1}. [${AgentTool.fromKey(s.toolName).titleRu}] ${s.title}: ${s.description}"
        }.joinToString("\n")

        val primaryTool = steps.firstOrNull {
            AgentTool.fromKey(it.toolName) != AgentTool.READ_DEVICE_TIME
        }?.toolName ?: AgentTool.AI_REASONING.key

        return createUserSkill(
            name = customName?.takeIf { it.isNotBlank() } ?: "Навык: ${task.title.take(36)}",
            description = "Создан из успешной задачи «${task.title}» (${steps.size} этапов).",
            instruction = instruction,
            requiredPermissions = permissions,
            inputDescription = task.goal.take(120),
            outputDescription = "Выполненные этапы и итоговый отчёт",
            validationRule = "Все этапы завершены без критических ошибок",
            toolName = primaryTool
        )
    }

    suspend fun toggleSkill(id: Long, enabled: Boolean) = skillDao.setEnabled(id, enabled)

    suspend fun updateSkill(skill: SkillEntity) = skillDao.update(skill.copy(updatedAt = System.currentTimeMillis()))

    suspend fun deleteSkill(id: Long) = skillDao.deleteById(id)

    fun validateSkillOutput(skill: SkillEntity, output: String): ValidationOutcome {
        if (output.isBlank()) {
            return ValidationOutcome(false, "Выход навыка «${skill.name}» пуст.", "Повторить с более конкретным входом")
        }
        val ruleLower = skill.validationRule.lowercase(Locale.getDefault())
        if ("числ" in ruleLower && !output.any { it.isDigit() }) {
            return ValidationOutcome(false, "Ожидалось числовое значение по правилу навыка.", "Уточнить выражение")
        }
        if ("3 пункт" in ruleLower && output.lines().count { it.isNotBlank() } < 3) {
            return ValidationOutcome(false, "Ожидалось минимум 3 пункта в плане.", "Развернуть ответ списком")
        }
        return ValidationOutcome(true, "Результат соответствует правилу навыка «${skill.name}».")
    }
}
