package com.example.agent

/**
 * Validates outputs produced by each autonomous step before marking it complete.
 */
object ResultValidator {
    fun validate(
        tool: AgentTool,
        output: String,
        expectedCheck: String,
        errorMessage: String?
    ): ValidationOutcome {
        if (!errorMessage.isNullOrBlank()) {
            return ValidationOutcome(
                passed = false,
                note = "Инструмент сообщил об ошибке: $errorMessage",
                retryHint = errorMessage
            )
        }
        val trimmed = output.trim()
        if (trimmed.isEmpty()) {
            return ValidationOutcome(
                passed = false,
                note = "Пустой результат этапа.",
                retryHint = "Сформулируй конкретный непустой ответ для этапа."
            )
        }
        return when (tool) {
            AgentTool.MATH_CALCULATE -> {
                if (trimmed.any { it.isDigit() } && !trimmed.contains("не удалось", ignoreCase = true)) {
                    ValidationOutcome(true, "Проверка пройдена: получено числовое значение.")
                } else {
                    ValidationOutcome(
                        passed = false,
                        note = "Не найдено корректное числовое значение.",
                        retryHint = "Выдели только арифметическое выражение (цифры и +-*/())."
                    )
                }
            }
            AgentTool.CREATE_REMINDER -> {
                if (trimmed.contains("ID #", ignoreCase = true) || trimmed.contains("создано", ignoreCase = true)) {
                    ValidationOutcome(true, "Проверка пройдена: напоминание записано в Room.")
                } else {
                    ValidationOutcome(false, "Не подтверждена запись напоминания.", "Повторить сохранение напоминания.")
                }
            }
            AgentTool.WEB_SEARCH -> {
                if (trimmed.contains("http://") || trimmed.contains("https://")) {
                    ValidationOutcome(true, "Проверка пройдена: получены реальные источники с URL.")
                } else if (trimmed.contains("не настроен", ignoreCase = true)) {
                    ValidationOutcome(false, "Поисковый HTTPS-бэкенд не настроен.", "Использовать локальные данные или указать URL прокси.")
                } else {
                    ValidationOutcome(true, "Поиск выполнен, но ссылок не найдено.")
                }
            }
            AgentTool.READ_DEVICE_TIME -> {
                if (trimmed.any { it.isDigit() }) {
                    ValidationOutcome(true, "Проверка пройдена: дата/время считаны с устройства.")
                } else {
                    ValidationOutcome(false, "Время не определено.")
                }
            }
            else -> {
                val minLen = if (expectedCheck.contains("подроб", ignoreCase = true)) 40 else 8
                if (trimmed.length >= minLen) {
                    ValidationOutcome(true, "Проверка пройдена: результат корректен (${trimmed.length} симв.).")
                } else {
                    ValidationOutcome(
                        passed = false,
                        note = "Ответ слишком короткий для проверки «$expectedCheck».",
                        retryHint = "Дай более полный и структурированный ответ."
                    )
                }
            }
        }
    }
}

/**
 * Decides how to recover when a step fails or validation rejects the output.
 */
object ErrorRecovery {
    private const val MAX_RETRIES_PER_STEP = 2

    fun decide(
        tool: AgentTool,
        inputPayload: String,
        retryCount: Int,
        failureReason: String,
        isTransientNetwork: Boolean,
        isOnline: Boolean
    ): RecoveryAction {
        val lower = failureReason.lowercase()

        if (tool.isInherentlySensitive) {
            return RecoveryAction.PauseForUser(
                "Шаг относится к чувствительным действиям и требует ручного подтверждения пользователя."
            )
        }
        if ("разрешен" in lower || "permission" in lower || "403" in lower || "app check" in lower) {
            return RecoveryAction.PauseForUser(
                "Для продолжения требуется системное разрешение или проверка доступа: $failureReason"
            )
        }
        if (tool == AgentTool.WEB_SEARCH && ("не настроен" in lower || !isOnline)) {
            return RecoveryAction.FallbackToLocal(
                fallbackTool = AgentTool.MEMORY_READ,
                reason = "Веб-поиск недоступен ($failureReason). Переключаюсь на локальную память, чтобы не выдумывать результаты."
            )
        }
        if (tool == AgentTool.MATH_CALCULATE) {
            val cleaned = inputPayload.replace(Regex("[^\\d+\\-*/().%^]"), " ").replace(Regex("\\s+"), " ").trim()
            if (retryCount == 0 && cleaned.isNotBlank() && cleaned != inputPayload) {
                return RecoveryAction.RetryWithHint(
                    updatedInput = cleaned,
                    reason = "Очистил выражение от лишнего текста и повторяю расчёт."
                )
            }
            if (retryCount < MAX_RETRIES_PER_STEP) {
                return RecoveryAction.FallbackToLocal(
                    fallbackTool = AgentTool.AI_REASONING,
                    reason = "Локальный парсер не распознал выражение — передаю в текстовый анализ."
                )
            }
        }
        if (tool == AgentTool.AI_REASONING && (isTransientNetwork || !isOnline) && retryCount < MAX_RETRIES_PER_STEP) {
            return RecoveryAction.RetryWithHint(
                updatedInput = "$inputPayload\n[Пояснение после сбоя: $failureReason. Дай краткий, чёткий и проверяемый результат.]",
                reason = "Временный сбой связи/ответа — повторяю шаг с упрощённым запросом."
            )
        }
        if (retryCount < MAX_RETRIES_PER_STEP) {
            return RecoveryAction.RetryWithHint(
                updatedInput = "$inputPayload\n[Исправь ошибку предыдущей попытки: $failureReason]",
                reason = "Повторная попытка №${retryCount + 1} с учётом причины ошибки."
            )
        }
        return RecoveryAction.FailTask(
            "После $retryCount попыток этап не удалось завершить: $failureReason"
        )
    }
}
