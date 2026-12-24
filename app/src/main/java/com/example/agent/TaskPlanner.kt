package com.example.agent

import android.content.Context
import android.util.Log
import com.example.ai.IntentActionParser
import com.example.ai.MathEvaluator
import com.example.ai.NetworkMonitor
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.SkillEntity
import com.example.data.model.ActionKind
import com.example.data.settings.AiProviderType
import com.example.data.settings.SettingsRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale

private const val TAG = "TaskPlanner"
private const val PRIMARY_PLAN_TIMEOUT_MS = 22_000L
private const val FALLBACK_PLAN_TIMEOUT_MS = 30_000L

/**
 * Decomposes a user goal into a verifiable, tool-aware multi-step TaskPlan.
 * Uses Gemini structured JSON (`Schema.obj`) when online with Firebase AI Logic,
 * and a deterministic Russian multi-step planner when offline or unavailable.
 */
class TaskPlanner(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val planSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Короткое название задачи на русском (до 45 символов)"),
            "planSummary" to Schema.string(description = "Краткое резюме плана на русском"),
            "steps" to Schema.array(
                description = "От 2 до 6 последовательных этапов",
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Название этапа"),
                        "description" to Schema.string(description = "Конкретное действие"),
                        "tool" to Schema.enumeration(
                            values = listOf(
                                "ai_reasoning",
                                "web_search",
                                "memory_read",
                                "memory_save",
                                "list_reminders",
                                "create_reminder",
                                "math_calculate",
                                "read_device_time",
                                "skill_run",
                                "open_app",
                                "open_setting",
                                "send_message",
                                "financial_op",
                                "delete_data",
                                "security_change"
                            ),
                            description = "Инструмент для этапа"
                        ),
                        "inputPayload" to Schema.string(description = "Точный вход для инструмента"),
                        "expectedCheck" to Schema.string(description = "Критерий проверки результата"),
                        "isSensitive" to Schema.boolean(description = "Требует ли отдельного подтверждения пользователя")
                    )
                )
            )
        )
    )

    private fun buildPlannerModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = planSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            }
        )

    private val primaryPlanner by lazy { buildPlannerModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackPlanner by lazy { buildPlannerModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    suspend fun createPlan(
        goal: String,
        matchedSkill: SkillEntity?,
        experiences: List<LearningExperienceEntity>,
        memoryFacts: List<MemoryFactEntity>
    ): TaskPlan {
        val settings = settingsRepository.getSnapshot()
        val canUseGemini = !settings.offlineModeForced &&
            settings.providerType == AiProviderType.FIREBASE_GEMINI &&
            NetworkMonitor.isOnline(context)

        val expNotes = experiences.map { exp ->
            val tag = when (exp.outcome) {
                "FAILURE" -> "Избегать ошибки"
                "USER_CORRECTION" -> "Учитывать исправление"
                else -> "Полезный опыт"
            }
            "[$tag] ${exp.learnedInstruction}"
        }

        if (canUseGemini) {
            try {
                val prompt = buildString {
                    append("Составь точный многоэтапный план выполнения задачи пользователя на русском языке.\n")
                    append("Цель пользователя: \"$goal\"\n\n")
                    if (matchedSkill != null) {
                        append("Найден подходящий навык «${matchedSkill.name}»:\n${matchedSkill.instruction}\n\n")
                    }
                    if (expNotes.isNotEmpty()) {
                        append("Опыт прошлых запусков (обязательно учти и НЕ повторяй ошибки):\n")
                        expNotes.forEach { append("- $it\n") }
                        append("\n")
                    }
                    if (memoryFacts.isNotEmpty()) {
                        append("Одобренная память пользователя:\n")
                        memoryFacts.take(8).forEach { append("- ${it.content}\n") }
                        append("\n")
                    }
                    append("Правила:\n")
                    append("- Выбирай реальные инструменты (не выдумывай действия).\n")
                    append("- Финансовые операции, отправка сообщений, удаление данных, open_app, open_setting, security_change всегда помечай isSensitive=true.\n")
                    append("- Для создания напоминаний используй tool=create_reminder.\n")
                    append("- Для арифметики используй tool=math_calculate.\n")
                    append("- Количество этапов: 2..6.")
                }

                val jsonStr = runPlannerWithFallback(prompt)
                if (jsonStr.isNotBlank()) {
                    val parsed = parsePlanJson(jsonStr, goal, matchedSkill?.id, expNotes)
                    if (parsed.steps.isNotEmpty()) {
                        return parsed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini planning unavailable, falling back to local planner", e)
            }
        }

        return buildDeterministicPlan(goal, matchedSkill, expNotes, settings.searchEnabled)
    }

    private suspend fun runPlannerWithFallback(prompt: String): String {
        val streamCollect: suspend (GenerativeModel) -> String = { model ->
            val buf = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buf.append(chunk.text.orEmpty())
            }
            buf.toString()
        }
        try {
            return withTimeout(PRIMARY_PLAN_TIMEOUT_MS) { streamCollect(primaryPlanner) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary planner timed out; trying fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val isTransient = e is RequestTimeoutException ||
                e is QuotaExceededException ||
                (e is ServerException && e.message.orEmpty().lowercase().let {
                    "429" in it || "503" in it || "504" in it || "quota" in it || "unavailable" in it || "overloaded" in it
                })
            if (!isTransient) throw e
            Log.w(TAG, "Primary planner transient failure; trying fallback", e)
        }
        return withTimeout(FALLBACK_PLAN_TIMEOUT_MS) { streamCollect(fallbackPlanner) }
    }

    private fun parsePlanJson(
        jsonStr: String,
        goal: String,
        skillId: Long?,
        expNotes: List<String>
    ): TaskPlan {
        val root = JSONObject(jsonStr)
        val title = root.optString("title", goal.take(45)).ifBlank { goal.take(45) }
        val summary = root.optString("planSummary", "Многоэтапный план создан Gemini.")
        val arr = root.optJSONArray("steps")
        val steps = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val tool = AgentTool.fromKey(obj.optString("tool", "ai_reasoning"))
                    val sensitive = tool.isInherentlySensitive || obj.optBoolean("isSensitive", false)
                    add(
                        PlannedStep(
                            title = obj.optString("title", "Этап ${i + 1}"),
                            description = obj.optString("description", goal),
                            tool = tool,
                            inputPayload = obj.optString("inputPayload", goal),
                            expectedCheck = obj.optString("expectedCheck", "Непустой корректный результат"),
                            isSensitive = sensitive
                        )
                    )
                }
            }
        }
        return TaskPlan(
            title = title,
            planSummary = summary,
            steps = steps.take(6),
            matchedSkillId = skillId,
            appliedExperienceNotes = expNotes,
            plannerSource = "Gemini Planner"
        )
    }

    /**
     * Real local deterministic multi-step planner for offline mode or fallback.
     * Detects math, reminders, memory, web search, sensitive intents, and skills accurately.
     */
    fun buildDeterministicPlan(
        goal: String,
        matchedSkill: SkillEntity?,
        expNotes: List<String>,
        searchEnabled: Boolean
    ): TaskPlan {
        val lower = goal.lowercase(Locale.getDefault())
        val steps = mutableListOf<PlannedStep>()

        // Always ground context with current device time
        steps.add(
            PlannedStep(
                title = "Проверка контекста и времени",
                description = "Считать текущую дату и время на устройстве для точного планирования.",
                tool = AgentTool.READ_DEVICE_TIME,
                inputPayload = goal,
                expectedCheck = "Корректная дата и время"
            )
        )

        // Read approved memory if relevant
        if ("памят" in lower || "план" in lower || "предпочт" in lower || "обо мне" in lower || matchedSkill != null) {
            steps.add(
                PlannedStep(
                    title = "Чтение одобренной памяти",
                    description = "Загрузить сохранённые предпочтения и факты пользователя из Room DB.",
                    tool = AgentTool.MEMORY_READ,
                    inputPayload = goal,
                    expectedCheck = "Список активных фактов или статус пустой памяти"
                )
            )
        }

        // Check existing reminders if planning/schedule/tasks
        if ("план" in lower || "напомина" in lower || "дел" in lower || "задач" in lower || "сводк" in lower) {
            steps.add(
                PlannedStep(
                    title = "Анализ активных напоминаний",
                    description = "Получить текущие незавершённые напоминания пользователя.",
                    tool = AgentTool.LIST_REMINDERS,
                    inputPayload = goal,
                    expectedCheck = "Сводка текущих напоминаний"
                )
            )
        }

        // Detect arithmetic expression
        val hasMath = MathEvaluator.tryEvaluate(goal) != null ||
            Regex("\\d+\\s*[+\\-*/×÷^]\\s*\\d+").containsMatchIn(goal)
        if (hasMath) {
            steps.add(
                PlannedStep(
                    title = "Локальное вычисление",
                    description = "Безопасно вычислить выражение из текста задачи.",
                    tool = AgentTool.MATH_CALCULATE,
                    inputPayload = goal,
                    expectedCheck = "Корректный числовой результат"
                )
            )
        }

        // Detect web search request
        if (("найди" in lower || "поищи" in lower || "курс" in lower || "новост" in lower || "погод" in lower) && searchEnabled) {
            steps.add(
                PlannedStep(
                    title = "Поиск информации",
                    description = "Выполнить запрос через настроенный HTTPS поисковый бэкенд.",
                    tool = AgentTool.WEB_SEARCH,
                    inputPayload = goal,
                    expectedCheck = "Ссылки на реальные источники"
                )
            )
        }

        // Detect explicit reminder creation / app / setting / sensitive keywords
        val detected = IntentActionParser.detect(goal)
        when (detected?.kind) {
            ActionKind.CREATE_REMINDER -> steps.add(
                PlannedStep(
                    title = "Создание напоминания",
                    description = "Сохранить напоминание «${detected.title}» и запланировать уведомление.",
                    tool = AgentTool.CREATE_REMINDER,
                    inputPayload = goal,
                    expectedCheck = "Подтверждённый ID напоминания"
                )
            )
            ActionKind.PROPOSE_MEMORY -> steps.add(
                PlannedStep(
                    title = "Сохранение факта в память",
                    description = "Добавить подтверждённый факт: «${detected.payload}».",
                    tool = AgentTool.MEMORY_SAVE,
                    inputPayload = detected.payload,
                    expectedCheck = "Запись сохранена в Room DB"
                )
            )
            ActionKind.OPEN_APP -> steps.add(
                PlannedStep(
                    title = "Открытие приложения «${detected.title}»",
                    description = "Подготовить безопасный Android Intent для запуска приложения.",
                    tool = AgentTool.OPEN_APP,
                    inputPayload = detected.payload,
                    expectedCheck = "Подтверждение пользователя",
                    isSensitive = true
                )
            )
            ActionKind.OPEN_SETTING -> steps.add(
                PlannedStep(
                    title = "Открытие настроек «${detected.title}»",
                    description = "Подготовить системный Intent без автоматического изменения параметров.",
                    tool = AgentTool.OPEN_SETTING,
                    inputPayload = detected.payload,
                    expectedCheck = "Подтверждение пользователя",
                    isSensitive = true
                )
            )
            ActionKind.CREATE_NOTE -> steps.add(
                PlannedStep(
                    title = "Сохранение заметки",
                    description = "Записать заметку: «${detected.payload}».",
                    tool = AgentTool.MEMORY_SAVE,
                    inputPayload = detected.payload,
                    expectedCheck = "Заметка сохранена в Room DB"
                )
            )
            ActionKind.CREATE_CALENDAR_EVENT -> steps.add(
                PlannedStep(
                    title = "Событие в календаре «${detected.title}»",
                    description = "Открыть системный календарь с заполненным событием; сохраняет пользователь.",
                    tool = AgentTool.CREATE_CALENDAR_EVENT,
                    inputPayload = goal,
                    expectedCheck = "Подтверждение пользователя",
                    isSensitive = true
                )
            )
            null -> {}
        }

        // Sensitive policy guardrails
        if ("оплат" in lower || "перевед" in lower || "купи" in lower || "деньг" in lower) {
            steps.add(
                PlannedStep(
                    title = "Подтверждение финансовой операции",
                    description = "Финансовые действия не выполняются автоматически — требуется ручное подтверждение.",
                    tool = AgentTool.FINANCIAL_OP,
                    inputPayload = goal,
                    expectedCheck = "Явное решение пользователя",
                    isSensitive = true
                )
            )
        }
        if ("удали все" in lower || "очисти все" in lower || "сотри данные" in lower) {
            steps.add(
                PlannedStep(
                    title = "Подтверждение удаления данных",
                    description = "Удаление пользовательских данных заблокировано без ручного подтверждения.",
                    tool = AgentTool.DELETE_DATA,
                    inputPayload = goal,
                    expectedCheck = "Явное решение пользователя",
                    isSensitive = true
                )
            )
        }
        if ("отправь сообщение" in lower || "напиши sms" in lower || "отправь письмо" in lower) {
            steps.add(
                PlannedStep(
                    title = "Подтверждение отправки сообщения",
                    description = "Отправка сообщений от имени пользователя требует отдельного подтверждения.",
                    tool = AgentTool.SEND_MESSAGE,
                    inputPayload = goal,
                    expectedCheck = "Явное решение пользователя",
                    isSensitive = true
                )
            )
        }

        // Apply matched skill or synthesize final answer
        if (matchedSkill != null) {
            steps.add(
                PlannedStep(
                    title = "Выполнение навыка «${matchedSkill.name}»",
                    description = matchedSkill.instruction.lines().firstOrNull() ?: matchedSkill.description,
                    tool = AgentTool.SKILL_RUN,
                    inputPayload = goal,
                    expectedCheck = matchedSkill.validationRule.ifBlank { "Результат по правилам навыка" }
                )
            )
        } else {
            steps.add(
                PlannedStep(
                    title = "Синтез итогового решения",
                    description = "Объединить собранные данные с учётом накопленного опыта и сформировать отчёт.",
                    tool = AgentTool.AI_REASONING,
                    inputPayload = buildString {
                        append(goal)
                        if (expNotes.isNotEmpty()) {
                            append("\nУчти опыт прошлых задач:\n")
                            expNotes.forEach { append("- $it\n") }
                        }
                    },
                    expectedCheck = "Подробный структурированный ответ"
                )
            )
        }

        return TaskPlan(
            title = goal.trim().take(46).let { if (goal.length > 46) "$it…" else it },
            planSummary = buildString {
                append("Сформирован план из ${steps.size} этапов")
                if (matchedSkill != null) append(" (применён навык «${matchedSkill.name}»)")
                if (expNotes.isNotEmpty()) append(" с учётом ${expNotes.size} уроков прошлого опыта")
                append(".")
            },
            steps = steps.take(6),
            matchedSkillId = matchedSkill?.id,
            appliedExperienceNotes = expNotes,
            plannerSource = "Локальный планировщик"
        )
    }
}
