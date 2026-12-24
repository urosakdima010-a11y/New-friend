package com.example.agent

enum class AutonomyLevel(val key: String, val titleRu: String, val subtitleRu: String) {
    CONTROLLED(
        "controlled",
        "Под контролем",
        "Подтверждение каждого значимого шага"
    ),
    AUTONOMOUS(
        "autonomous",
        "Самостоятельный",
        "Обычные шаги без вопросов, чувствительные — с подтверждением"
    ),
    AUTOMATIC(
        "automatic",
        "Автоматический",
        "Запуск разрешённых повторяющихся задач по расписанию"
    )
}

enum class AgentTaskStatus(val key: String, val labelRu: String) {
    QUEUED("queued", "В очереди"),
    PLANNING("planning", "Планирование"),
    RUNNING("running", "Выполняется"),
    PAUSED("paused", "На паузе"),
    AWAITING_CONFIRMATION("awaiting_confirmation", "Ждёт подтверждения"),
    COMPLETED("completed", "Выполнено"),
    FAILED("failed", "Ошибка"),
    CANCELLED("cancelled", "Отменено");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    val isActive: Boolean
        get() = !isTerminal
}

enum class AgentStepStatus(val key: String, val labelRu: String) {
    PENDING("pending", "Ожидает"),
    RUNNING("running", "Выполняется"),
    VALIDATING("validating", "Проверка"),
    RECOVERING("recovering", "Восстановление"),
    AWAITING_CONFIRMATION("awaiting_confirmation", "Подтверждение"),
    COMPLETED("completed", "Готово"),
    SKIPPED("skipped", "Пропущено"),
    FAILED("failed", "Ошибка"),
    CANCELLED("cancelled", "Отменено")
}

enum class AgentTool(
    val key: String,
    val titleRu: String,
    val isInherentlySensitive: Boolean = false
) {
    AI_REASONING("ai_reasoning", "ИИ-анализ и синтез", false),
    WEB_SEARCH("web_search", "Веб-поиск (бэкенд)", false),
    MEMORY_READ("memory_read", "Чтение памяти", false),
    MEMORY_SAVE("memory_save", "Запись в память", false),
    LIST_REMINDERS("list_reminders", "Проверка напоминаний", false),
    CREATE_REMINDER("create_reminder", "Создание напоминания", false),
    MATH_CALCULATE("math_calculate", "Вычисления", false),
    READ_DEVICE_TIME("read_device_time", "Дата и время", false),
    SKILL_RUN("skill_run", "Запуск навыка", false),
    OPEN_APP("open_app", "Запуск приложения", true),
    OPEN_SETTING("open_setting", "Системные настройки", true),
    CREATE_CALENDAR_EVENT("create_calendar_event", "Событие в календаре", true),
    SEND_MESSAGE("send_message", "Отправка сообщения", true),
    FINANCIAL_OP("financial_op", "Финансовая операция", true),
    DELETE_DATA("delete_data", "Удаление данных", true),
    SECURITY_CHANGE("security_change", "Изменение безопасности", true);

    companion object {
        fun fromKey(key: String): AgentTool =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AI_REASONING
    }
}

data class PlannedStep(
    val title: String,
    val description: String,
    val tool: AgentTool,
    val inputPayload: String,
    val expectedCheck: String,
    val isSensitive: Boolean = tool.isInherentlySensitive
)

data class TaskPlan(
    val title: String,
    val planSummary: String,
    val steps: List<PlannedStep>,
    val matchedSkillId: Long? = null,
    val appliedExperienceNotes: List<String> = emptyList(),
    val plannerSource: String
)

data class StepExecutionResult(
    val success: Boolean,
    val output: String,
    val errorMessage: String? = null,
    val isTransient: Boolean = false,
    val requiresUserAction: Boolean = false
)

data class ValidationOutcome(
    val passed: Boolean,
    val note: String,
    val retryHint: String? = null
)

sealed interface RecoveryAction {
    data class RetryWithHint(val updatedInput: String, val reason: String) : RecoveryAction
    data class FallbackToLocal(val fallbackTool: AgentTool, val reason: String) : RecoveryAction
    data class PauseForUser(val explanation: String) : RecoveryAction
    data class FailTask(val explanation: String) : RecoveryAction
}

data class AutomationSuggestion(
    val signature: String,
    val sampleGoal: String,
    val occurrences: Int,
    val recommendedIntervalHours: Int
)

object AgentTriggerParser {
    private val TRIGGER_PREFIXES = listOf(
        "my ai, выполни эту задачу:",
        "my ai, выполни задачу:",
        "my ai выполни эту задачу:",
        "my ai выполни задачу:",
        "my ai, выполни:",
        "выполни эту задачу:",
        "выполни задачу:",
        "агент:",
        "поручи агенту:"
    )

    fun extractGoalOrNull(text: String): String? {
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        val prefix = TRIGGER_PREFIXES.firstOrNull { lower.startsWith(it) } ?: run {
            if (lower.startsWith("my ai, выполни ") || lower.startsWith("my ai выполни ")) {
                return trimmed.substringAfter("выполни ").trim().takeIf { it.length >= 4 }
            }
            return null
        }
        return trimmed.substring(prefix.length).trim().takeIf { it.length >= 4 }
    }
}
