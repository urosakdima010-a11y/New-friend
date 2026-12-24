package com.example.agent

import android.content.Context
import android.util.Log
import com.example.ai.AiRequest
import com.example.ai.AiStreamEvent
import com.example.ai.CustomCloudProviderEngine
import com.example.ai.FirebaseGeminiEngine
import com.example.ai.IntentActionParser
import com.example.ai.MathEvaluator
import com.example.ai.NetworkMonitor
import com.example.ai.OfflineRuleBasedEngine
import com.example.ai.SearchResult
import com.example.ai.SecureSearchClient
import com.example.data.local.AgentLogDao
import com.example.data.local.AgentLogEntity
import com.example.data.local.AgentStepDao
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskDao
import com.example.data.local.AgentTaskEntity
import com.example.data.local.ReminderDao
import com.example.data.local.ReminderEntity
import com.example.data.settings.AiProviderType
import com.example.data.settings.SettingsRepository
import com.example.reminders.ReminderScheduler
import com.example.system.DeviceActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "TaskExecutor"

/**
 * Executes autonomous multi-step tasks sequentially with full Room checkpoint persistence,
 * autonomy-level confirmation gates, result validation, error recovery, and self-learning.
 */
class TaskExecutor(
    private val context: Context,
    private val taskDao: AgentTaskDao,
    private val stepDao: AgentStepDao,
    private val logDao: AgentLogDao,
    private val reminderDao: ReminderDao,
    private val settingsRepository: SettingsRepository,
    private val planner: TaskPlanner,
    private val memoryManager: MemoryManager,
    private val skillsManager: SkillsManager,
    private val reminderScheduler: ReminderScheduler,
    private val onNotify: (taskId: Long, title: String, message: String) -> Unit = { _, _, _ -> },
    private val toolOverride: (suspend (AgentTool, AgentStepEntity, String) -> StepExecutionResult)? = null
) {
    private val offlineEngine = OfflineRuleBasedEngine()
    private val customEngine = CustomCloudProviderEngine(settingsRepository)
    private val engineFactory = com.example.ai.AiEngineFactory(context, settingsRepository)
    private val searchClient = SecureSearchClient(settingsRepository)
    private val geminiEngine by lazy {
        FirebaseGeminiEngine(context) {
            // Read snapshot safely via fallback default; caller updates snapshot inside run.
            "gemini-4-hydrogen"
        }
    }

    val activeTasksFlow: Flow<List<AgentTaskEntity>> = taskDao.observeActive()
    val historyTasksFlow: Flow<List<AgentTaskEntity>> = taskDao.observeHistory()

    fun observeTask(taskId: Long): Flow<AgentTaskEntity?> = taskDao.observeById(taskId)
    fun observeSteps(taskId: Long): Flow<List<AgentStepEntity>> = stepDao.observeForTask(taskId)
    fun observeLogs(taskId: Long): Flow<List<AgentLogEntity>> = logDao.observeForTask(taskId)

    suspend fun createTask(
        goal: String,
        autonomyLevel: AutonomyLevel,
        isScheduled: Boolean = false,
        scheduleIntervalHours: Int = 24
    ): Long {
        skillsManager.ensureDefaultSkillsSeeded()
        val now = System.currentTimeMillis()
        val taskId = taskDao.insert(
            AgentTaskEntity(
                title = goal.trim().take(46).let { if (goal.length > 46) "$it…" else it },
                goal = goal.trim(),
                status = AgentTaskStatus.QUEUED.key,
                autonomyLevel = autonomyLevel.key,
                progressPercent = 0,
                isScheduled = isScheduled,
                scheduleIntervalHours = scheduleIntervalHours,
                createdAt = now,
                updatedAt = now
            )
        )
        log(taskId, null, "USER", "Поставлена задача (${autonomyLevel.titleRu}): «${goal.trim()}»")
        return taskId
    }

    suspend fun runTask(taskId: Long): AgentTaskStatus {
        var task = taskDao.getById(taskId) ?: return AgentTaskStatus.CANCELLED
        if (task.status == AgentTaskStatus.CANCELLED.key || task.status == AgentTaskStatus.COMPLETED.key) {
            return AgentTaskStatus.entries.firstOrNull { it.key == task.status } ?: AgentTaskStatus.COMPLETED
        }
        if (task.status == AgentTaskStatus.PAUSED.key) {
            return AgentTaskStatus.PAUSED
        }

        // Phase 1: Plan if steps haven't been created yet
        var steps = stepDao.getForTaskOnce(taskId)
        if (steps.isEmpty()) {
            task = task.copy(status = AgentTaskStatus.PLANNING.key, updatedAt = System.currentTimeMillis())
            taskDao.update(task)
            log(taskId, null, "PLAN", "Анализ цели, навыков и накопленного опыта…")

            val matchedSkill = skillsManager.findMatchingSkill(task.goal)
            val relevantExp = memoryManager.findRelevantExperiences(task.goal)
            val activeFacts = memoryManager.getActiveFacts()

            if (matchedSkill != null) {
                log(taskId, null, "INFO", "Найден подходящий навык: «${matchedSkill.name}»")
            }
            if (relevantExp.isNotEmpty()) {
                memoryManager.markExperiencesApplied(relevantExp)
                log(taskId, null, "LEARNING", "Применено записей прошлого опыта: ${relevantExp.size}")
            }

            val plan = planner.createPlan(task.goal, matchedSkill, relevantExp, activeFacts)
            val expJson = JSONArray(plan.appliedExperienceNotes).toString()

            task = task.copy(
                title = plan.title,
                planSummary = plan.planSummary,
                matchedSkillId = plan.matchedSkillId,
                appliedExperiencesJson = expJson,
                status = AgentTaskStatus.RUNNING.key,
                updatedAt = System.currentTimeMillis()
            )
            taskDao.update(task)

            val stepEntities = plan.steps.mapIndexed { idx, s ->
                AgentStepEntity(
                    taskId = taskId,
                    orderIndex = idx,
                    title = s.title,
                    description = s.description,
                    toolName = s.tool.key,
                    inputPayload = s.inputPayload,
                    expectedCheck = s.expectedCheck,
                    isSensitive = s.isSensitive || s.tool.isInherentlySensitive,
                    status = AgentStepStatus.PENDING.key
                )
            }
            stepDao.insertAll(stepEntities)
            steps = stepDao.getForTaskOnce(taskId)
            log(taskId, null, "PLAN", "План готов (${plan.plannerSource}): ${plan.planSummary}")
        } else {
            task = task.copy(status = AgentTaskStatus.RUNNING.key, awaitingStepId = null, updatedAt = System.currentTimeMillis())
            taskDao.update(task)
            log(taskId, null, "INFO", "Продолжение задачи с сохранённого этапа…")
        }

        val totalSteps = steps.size.coerceAtLeast(1)
        val autonomy = AutonomyLevel.entries.firstOrNull { it.key == task.autonomyLevel } ?: AutonomyLevel.AUTONOMOUS
        val gatheredContext = StringBuilder()

        // Pre-load already completed outputs on resume
        steps.filter { it.status == AgentStepStatus.COMPLETED.key && it.outputText.isNotBlank() }.forEach { s ->
            gatheredContext.append("\n[${s.title}]: ${s.outputText.take(600)}\n")
        }

        // Phase 2: Sequential Execution + Validation + Error Recovery
        for (rawStep in steps) {
            // Re-check task status before each step (supports live Pause / Cancel from UI!)
            val freshTask = taskDao.getById(taskId) ?: return AgentTaskStatus.CANCELLED
            if (freshTask.status == AgentTaskStatus.PAUSED.key) {
                log(taskId, rawStep.id, "USER", "Выполнение приостановлено пользователем.")
                return AgentTaskStatus.PAUSED
            }
            if (freshTask.status == AgentTaskStatus.CANCELLED.key) {
                log(taskId, rawStep.id, "USER", "Задача отменена пользователем.")
                return AgentTaskStatus.CANCELLED
            }

            var step = stepDao.getById(rawStep.id) ?: continue
            if (step.status == AgentStepStatus.COMPLETED.key || step.status == AgentStepStatus.SKIPPED.key) {
                continue
            }

            val tool = AgentTool.fromKey(step.toolName)
            val requiresConfirmation = !step.userApproved && (
                step.isSensitive ||
                    tool.isInherentlySensitive ||
                    autonomy == AutonomyLevel.CONTROLLED
                )

            if (requiresConfirmation) {
                step = step.copy(status = AgentStepStatus.AWAITING_CONFIRMATION.key)
                stepDao.update(step)
                task = freshTask.copy(
                    status = AgentTaskStatus.AWAITING_CONFIRMATION.key,
                    awaitingStepId = step.id,
                    updatedAt = System.currentTimeMillis()
                )
                taskDao.update(task)
                val reason = if (step.isSensitive || tool.isInherentlySensitive) {
                    "Чувствительный шаг «${step.title}» (${tool.titleRu}) ожидает явного подтверждения."
                } else {
                    "Режим «Под контролем»: подтвердите выполнение шага «${step.title}»."
                }
                log(taskId, step.id, "USER", reason)
                onNotify(taskId, "My AI ждёт подтверждения", step.title)
                return AgentTaskStatus.AWAITING_CONFIRMATION
            }

            // Execute with self-healing recovery loop
            var activeTool = tool
            var currentInput = step.inputPayload
            var stepCompleted = false
            var lastError = ""
            var attempt = step.retryCount

            while (!stepCompleted) {
                step = step.copy(
                    status = AgentStepStatus.RUNNING.key,
                    startedAt = step.startedAt ?: System.currentTimeMillis(),
                    retryCount = attempt
                )
                stepDao.update(step)
                log(taskId, step.id, "STEP", "Этап ${step.orderIndex + 1}/$totalSteps: ${step.title} (${activeTool.titleRu})")

                val execResult = try {
                    toolOverride?.invoke(activeTool, step, currentInput)
                        ?: executeTool(activeTool, step, currentInput, gatheredContext.toString(), task.matchedSkillId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Step execution error on task $taskId", e)
                    StepExecutionResult(
                        success = false,
                        output = "",
                        errorMessage = e.localizedMessage ?: "Сбой выполнения инструмента",
                        isTransient = true
                    )
                }

                step = step.copy(status = AgentStepStatus.VALIDATING.key)
                stepDao.update(step)
                val validation = ResultValidator.validate(
                    tool = activeTool,
                    output = execResult.output,
                    expectedCheck = step.expectedCheck,
                    errorMessage = if (execResult.success) null else execResult.errorMessage
                )

                if (execResult.success && validation.passed) {
                    step = step.copy(
                        status = AgentStepStatus.COMPLETED.key,
                        outputText = execResult.output,
                        validationNote = validation.note,
                        errorMessage = "",
                        completedAt = System.currentTimeMillis()
                    )
                    stepDao.update(step)
                    gatheredContext.append("\n[${step.title}]: ${execResult.output.take(800)}\n")
                    log(taskId, step.id, "CHECK", "Проверка этапа «${step.title}»: ${validation.note}")
                    stepCompleted = true
                } else {
                    lastError = execResult.errorMessage ?: validation.note
                    log(taskId, step.id, "ERROR", "Сбой на этапе «${step.title}»: $lastError")

                    val recovery = ErrorRecovery.decide(
                        tool = activeTool,
                        inputPayload = currentInput,
                        retryCount = attempt,
                        failureReason = lastError,
                        isTransientNetwork = execResult.isTransient,
                        isOnline = NetworkMonitor.isOnline(context)
                    )

                    when (recovery) {
                        is RecoveryAction.RetryWithHint -> {
                            attempt++
                            currentInput = recovery.updatedInput
                            step = step.copy(
                                status = AgentStepStatus.RECOVERING.key,
                                retryCount = attempt,
                                errorMessage = lastError
                            )
                            stepDao.update(step)
                            taskDao.update(freshTask.copy(retryCount = freshTask.retryCount + 1, updatedAt = System.currentTimeMillis()))
                            log(taskId, step.id, "RECOVERY", recovery.reason)
                        }
                        is RecoveryAction.FallbackToLocal -> {
                            attempt++
                            activeTool = recovery.fallbackTool
                            step = step.copy(
                                status = AgentStepStatus.RECOVERING.key,
                                retryCount = attempt,
                                errorMessage = lastError
                            )
                            stepDao.update(step)
                            log(taskId, step.id, "RECOVERY", recovery.reason)
                        }
                        is RecoveryAction.PauseForUser -> {
                            step = step.copy(
                                status = AgentStepStatus.AWAITING_CONFIRMATION.key,
                                errorMessage = recovery.explanation
                            )
                            stepDao.update(step)
                            taskDao.update(
                                freshTask.copy(
                                    status = AgentTaskStatus.AWAITING_CONFIRMATION.key,
                                    awaitingStepId = step.id,
                                    errorSummary = recovery.explanation,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            log(taskId, step.id, "RECOVERY", recovery.explanation)
                            onNotify(taskId, "My AI: требуется действие", recovery.explanation)
                            return AgentTaskStatus.AWAITING_CONFIRMATION
                        }
                        is RecoveryAction.FailTask -> {
                            step = step.copy(
                                status = AgentStepStatus.FAILED.key,
                                errorMessage = recovery.explanation,
                                completedAt = System.currentTimeMillis()
                            )
                            stepDao.update(step)
                            val updatedReport = buildFinalReport(freshTask, stepDao.getForTaskOnce(taskId), failedReason = recovery.explanation)
                            taskDao.update(
                                freshTask.copy(
                                    status = AgentTaskStatus.FAILED.key,
                                    errorSummary = recovery.explanation,
                                    finalReport = updatedReport,
                                    completedAt = System.currentTimeMillis(),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            skillsManager.recordSkillResult(freshTask.matchedSkillId, succeeded = false)
                            memoryManager.recordFailure(
                                goal = freshTask.goal,
                                errorEncountered = recovery.explanation,
                                avoidanceInstruction = "На этапе «${step.title}» (${activeTool.titleRu}) возник сбой: $lastError. Заранее проверяй входные данные или доступность сервиса."
                            )
                            log(taskId, step.id, "LEARNING", "Ошибка записана в опыт, чтобы не повторять её в похожих задачах.")
                            onNotify(taskId, "Задача завершилась с ошибкой", freshTask.title)
                            return AgentTaskStatus.FAILED
                        }
                    }
                }
            }

            // Update exact percentage progress after each completed step
            val completedCount = stepDao.getForTaskOnce(taskId).count {
                it.status == AgentStepStatus.COMPLETED.key || it.status == AgentStepStatus.SKIPPED.key
            }
            val percent = ((completedCount * 100f) / totalSteps).toInt().coerceIn(0, 100)
            taskDao.updateProgress(taskId, percent)
        }

        // Phase 3: Final Report & Self-Learning Reflection
        val finalSteps = stepDao.getForTaskOnce(taskId)
        val latestTask = taskDao.getById(taskId) ?: return AgentTaskStatus.COMPLETED
        val report = buildFinalReport(latestTask, finalSteps, failedReason = null)
        val recoveredAny = finalSteps.any { it.retryCount > 0 }

        taskDao.update(
            latestTask.copy(
                status = AgentTaskStatus.COMPLETED.key,
                progressPercent = 100,
                finalReport = report,
                awaitingStepId = null,
                completedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        skillsManager.recordSkillResult(latestTask.matchedSkillId, succeeded = true)

        val learned = if (recoveredAny) {
            "Для похожих задач сработало автоматическое восстановление после сбоя; сохранять проверку каждого этапа."
        } else {
            "Эффективная последовательность: ${finalSteps.joinToString(" → ") { AgentTool.fromKey(it.toolName).titleRu }}."
        }
        memoryManager.recordSuccess(
            goal = latestTask.goal,
            whatWorked = "Завершено ${finalSteps.size} этапов (${if (recoveredAny) "с автовосстановлением" else "без ошибок"}).",
            learnedInstruction = learned
        )
        log(taskId, null, "LEARNING", "Задача выполнена! Опыт сохранён для будущих запусков.")
        onNotify(taskId, "Задача выполнена", latestTask.title)
        return AgentTaskStatus.COMPLETED
    }

    private suspend fun executeTool(
        tool: AgentTool,
        step: AgentStepEntity,
        input: String,
        accumulatedContext: String,
        matchedSkillId: Long?
    ): StepExecutionResult = when (tool) {
        AgentTool.READ_DEVICE_TIME -> {
            val fmt = SimpleDateFormat("dd MMMM yyyy, EEEE, HH:mm", Locale.forLanguageTag("ru"))
            StepExecutionResult(true, "Текущая дата и время устройства: ${fmt.format(Date())}.")
        }
        AgentTool.MEMORY_READ -> {
            val facts = memoryManager.getActiveFacts()
            if (facts.isEmpty()) {
                StepExecutionResult(true, "В одобренной памяти пока нет сохранённых фактов.")
            } else {
                val text = facts.joinToString("\n") { "• ${it.content}" }
                StepExecutionResult(true, "Найдено фактов памяти (${facts.size}):\n$text")
            }
        }
        AgentTool.MEMORY_SAVE -> {
            val id = memoryManager.saveApprovedFact(input, "personal")
            StepExecutionResult(true, "Факт сохранён в долгосрочную память (ID #$id): «$input».")
        }
        AgentTool.LIST_REMINDERS -> {
            val active = reminderDao.getActiveOnce()
            if (active.isEmpty()) {
                StepExecutionResult(true, "Активных напоминаний нет.")
            } else {
                val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                val text = active.joinToString("\n") { "• ${it.title} — ${fmt.format(Date(it.triggerAtMillis))}" }
                StepExecutionResult(true, "Активных напоминаний (${active.size}):\n$text")
            }
        }
        AgentTool.CREATE_REMINDER -> {
            val parsed = IntentActionParser.detect(input)
            val title = parsed?.payload?.takeIf { it.isNotBlank() } ?: input.take(60)
            val trigger = parsed?.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
            val id = reminderDao.insert(
                ReminderEntity(
                    title = title,
                    notes = "Создано автономным агентом My AI",
                    triggerAtMillis = trigger
                )
            )
            val entity = reminderDao.getById(id)
            val scheduled = if (entity != null) reminderScheduler.schedule(entity) else false
            if (entity != null) reminderDao.setAlarmScheduled(id, scheduled)
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            StepExecutionResult(
                true,
                "Напоминание создано (ID #$id): «$title» на ${fmt.format(Date(trigger))}." +
                    if (scheduled) " Уведомление запланировано." else " Сохранено локально (проверьте разрешение уведомлений)."
            )
        }
        AgentTool.MATH_CALCULATE -> {
            val value = MathEvaluator.tryEvaluate(input)
            if (value != null) {
                val formatted = if (value % 1.0 == 0.0) value.toLong().toString()
                else String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
                StepExecutionResult(true, "Результат вычисления: $formatted")
            } else {
                StepExecutionResult(false, "", "Не удалось распознать арифметическое выражение: «$input».")
            }
        }
        AgentTool.WEB_SEARCH -> {
            when (val res = searchClient.search(input, "ru")) {
                is SearchResult.Success -> {
                    if (res.sources.isEmpty()) {
                        StepExecutionResult(true, "Поиск выполнен, подходящих источников не найдено.")
                    } else {
                        val txt = res.sources.joinToString("\n") { "• ${it.title}: ${it.url}\n  ${it.snippet}" }
                        StepExecutionResult(true, "Найдено источников (${res.sources.size}):\n$txt")
                    }
                }
                is SearchResult.NotConfigured -> StepExecutionResult(false, "", res.message, isTransient = false)
                is SearchResult.Error -> StepExecutionResult(false, "", res.message, isTransient = true)
            }
        }
        AgentTool.OPEN_APP -> {
            val r = DeviceActions.launchApp(context, input)
            if (r.isSuccess) StepExecutionResult(true, "Приложение запущено по подтверждению пользователя.")
            else StepExecutionResult(false, "", r.exceptionOrNull()?.localizedMessage ?: "Не удалось открыть приложение.")
        }
        AgentTool.OPEN_SETTING -> {
            val r = DeviceActions.launchSetting(context, input)
            if (r.isSuccess) StepExecutionResult(true, "Системный экран настроек открыт по подтверждению пользователя.")
            else StepExecutionResult(false, "", r.exceptionOrNull()?.localizedMessage ?: "Не удалось открыть настройки.")
        }
        AgentTool.CREATE_CALENDAR_EVENT -> {
            val parsed = IntentActionParser.detect(input)
            val title = parsed?.payload?.takeIf { it.isNotBlank() } ?: input.take(60)
            val start = parsed?.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
            val r = DeviceActions.insertCalendarEvent(context, title, start)
            if (r.isSuccess) {
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                StepExecutionResult(true, "Календарь открыт с событием «$title» на ${fmt.format(Date(start))}. Сохраните его в календаре.")
            } else {
                StepExecutionResult(false, "", r.exceptionOrNull()?.localizedMessage ?: "Не удалось открыть календарь.")
            }
        }
        AgentTool.FINANCIAL_OP, AgentTool.SEND_MESSAGE, AgentTool.DELETE_DATA, AgentTool.SECURITY_CHANGE -> {
            StepExecutionResult(
                true,
                "Пользователь подтвердил действие «${step.title}». Для безопасности My AI не выполняет денежные переводы, рассылки или системные блокировки скрытно — выполните финальный шаг в целевом приложении."
            )
        }
        AgentTool.SKILL_RUN, AgentTool.AI_REASONING -> {
            val settings = settingsRepository.getSnapshot()
            val skill = if (tool == AgentTool.SKILL_RUN && matchedSkillId != null) {
                skillsManager.findMatchingSkill(input)
            } else null

            val combinedPrompt = buildString {
                if (skill != null) {
                    append("Выполни навык «${skill.name}» по инструкции:\n${skill.instruction}\n\n")
                }
                append("Задача: $input\n")
                if (accumulatedContext.isNotBlank()) {
                    append("\nРезультаты предыдущих этапов:\n$accumulatedContext\n")
                }
                append("\nСформируй чёткий, проверенный и полезный результат на русском языке.")
            }

            val req = AiRequest(
                userPrompt = combinedPrompt,
                history = emptyList(),
                attachments = emptyList(),
                memoryFacts = memoryManager.getActiveFacts(),
                searchSources = emptyList(),
                systemLanguageCode = settings.language.code,
                activeReminders = reminderDao.getActiveOnce()
            )

            val engine = when {
                settings.offlineModeForced || settings.providerType == AiProviderType.OFFLINE_LOCAL || !NetworkMonitor.isOnline(context) -> offlineEngine
                settings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> customEngine
                settings.providerType == AiProviderType.GEMINI_API ||
                    settings.providerType == AiProviderType.ANTHROPIC_CLAUDE -> engineFactory.engineFor(settings.providerType)
                else -> geminiEngine
            }

            var outputText = ""
            var errText: String? = null
            engine.streamReply(req).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> outputText = event.text
                    is AiStreamEvent.Complete -> outputText = event.fullText
                    is AiStreamEvent.Error -> errText = event.message
                }
            }

            if (errText != null) {
                StepExecutionResult(false, "", errText, isTransient = true)
            } else if (skill != null) {
                val skillCheck = skillsManager.validateSkillOutput(skill, outputText)
                if (skillCheck.passed) {
                    StepExecutionResult(true, outputText)
                } else {
                    StepExecutionResult(false, outputText, skillCheck.note)
                }
            } else {
                StepExecutionResult(true, outputText)
            }
        }
    }

    suspend fun approveAwaitingStep(taskId: Long, stepId: Long) {
        stepDao.setApproved(stepId, true)
        taskDao.updateStatus(taskId, AgentTaskStatus.RUNNING.key)
        log(taskId, stepId, "USER", "Пользователь подтвердил выполнение шага.")
    }

    suspend fun skipAwaitingStep(taskId: Long, stepId: Long) {
        val step = stepDao.getById(stepId) ?: return
        stepDao.update(
            step.copy(
                status = AgentStepStatus.SKIPPED.key,
                validationNote = "Пропущено пользователем",
                completedAt = System.currentTimeMillis()
            )
        )
        taskDao.updateStatus(taskId, AgentTaskStatus.RUNNING.key)
        log(taskId, stepId, "USER", "Шаг «${step.title}» пропущен пользователем.")
    }

    suspend fun pauseTask(taskId: Long) {
        taskDao.updateStatus(taskId, AgentTaskStatus.PAUSED.key)
        log(taskId, null, "USER", "Запрошена пауза задачи.")
    }

    suspend fun resumeTask(taskId: Long) {
        val task = taskDao.getById(taskId) ?: return
        if (task.status == AgentTaskStatus.PAUSED.key || task.status == AgentTaskStatus.QUEUED.key) {
            taskDao.updateStatus(taskId, AgentTaskStatus.RUNNING.key)
            log(taskId, null, "USER", "Задача возобновлена пользователем.")
        }
    }

    suspend fun cancelTask(taskId: Long) {
        val task = taskDao.getById(taskId) ?: return
        taskDao.update(
            task.copy(
                status = AgentTaskStatus.CANCELLED.key,
                completedAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        log(taskId, null, "USER", "Задача отменена пользователем.")
    }

    suspend fun deleteTask(taskId: Long) = taskDao.deleteById(taskId)

    private fun buildFinalReport(
        task: AgentTaskEntity,
        steps: List<AgentStepEntity>,
        failedReason: String?
    ): String = buildString {
        if (failedReason == null) {
            append("✅ Задача выполнена: ${task.title}\n")
        } else {
            append("⚠️ Задача остановлена: ${task.title}\n")
            append("Причина: $failedReason\n")
        }
        append("Этапы (${steps.count { it.status == AgentStepStatus.COMPLETED.key }}/${steps.size}):\n")
        steps.forEachIndexed { i, s ->
            val icon = when (s.status) {
                AgentStepStatus.COMPLETED.key -> "✓"
                AgentStepStatus.SKIPPED.key -> "↷"
                AgentStepStatus.FAILED.key -> "✗"
                else -> "•"
            }
            append("$icon ${i + 1}. ${s.title}")
            if (s.retryCount > 0) append(" (восстановлено после ${s.retryCount} повт.)")
            append("\n")
            if (s.outputText.isNotBlank()) {
                append("   ${s.outputText.take(280)}\n")
            } else if (s.errorMessage.isNotBlank()) {
                append("   Ошибка: ${s.errorMessage}\n")
            }
        }
    }.trim()

    private suspend fun log(taskId: Long, stepId: Long?, level: String, message: String) {
        logDao.insert(
            AgentLogEntity(
                taskId = taskId,
                stepId = stepId,
                level = level,
                message = message
            )
        )
    }
}
