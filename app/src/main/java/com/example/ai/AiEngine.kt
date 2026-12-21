package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MessageEntity
import com.example.data.local.ReminderEntity
import com.example.data.model.ActionKind
import com.example.data.model.ChatAttachment
import com.example.data.model.PendingAction
import com.example.data.model.WebSearchSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AiRequest(
    val userPrompt: String,
    val history: List<MessageEntity>,
    val attachments: List<ChatAttachment>,
    val memoryFacts: List<MemoryFactEntity>,
    val searchSources: List<WebSearchSource>,
    val systemLanguageCode: String,
    val activeReminders: List<ReminderEntity> = emptyList()
)

sealed interface AiStreamEvent {
    data class Delta(val text: String, val providerLabel: String) : AiStreamEvent
    data class Complete(
        val fullText: String,
        val providerLabel: String,
        val proposedAction: PendingAction? = null
    ) : AiStreamEvent
    data class Error(val message: String, val isRecoverableOffline: Boolean = false) : AiStreamEvent
}

interface AiProviderEngine {
    val label: String
    fun streamReply(request: AiRequest): Flow<AiStreamEvent>
}

/**
 * Extension point prepared for integrating a real on-device language model
 * (e.g., MediaPipe LLM Inference, llama.cpp/GGUF, or Gemini Nano via AICore).
 */
interface LocalOnDeviceEngine : AiProviderEngine {
    val isModelLoaded: Boolean
    val modelDescriptor: String
    fun unload()
}

object NetworkMonitor {
    fun isOnline(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)
}

/**
 * Built-in rule-based offline assistant. Runs strictly on-device with zero network calls.
 */
class OfflineRuleBasedEngine : LocalOnDeviceEngine {
    override val label: String = "Офлайн"
    override val isModelLoaded: Boolean = true
    override val modelDescriptor: String = "Встроенный офлайн-движок v1 (слот для on-device LLM)"

    override fun unload() {
        // No heavy native weights loaded in the rule-based engine.
    }

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        val raw = request.userPrompt.trim()
        val lower = raw.lowercase(Locale.getDefault())
        val isEn = request.systemLanguageCode == "en"

        val detectedAction = IntentActionParser.detect(raw)
        val mathResult = MathEvaluator.tryEvaluate(raw)

        val response: String = when {
            detectedAction != null && detectedAction.kind == ActionKind.CREATE_REMINDER -> {
                if (isEn) "I prepared a reminder. Please confirm it in the card below."
                else "Я подготовил напоминание. Подтвердите его создание в карточке ниже."
            }
            detectedAction != null && detectedAction.kind == ActionKind.OPEN_APP -> {
                if (isEn) "Ready to open «${detectedAction.title}». Confirm below to launch."
                else "Готов открыть «${detectedAction.title}». Подтвердите действие ниже."
            }
            detectedAction != null && detectedAction.kind == ActionKind.OPEN_SETTING -> {
                if (isEn) "Ready to open system settings «${detectedAction.title}». Confirm below."
                else "Готов открыть системные настройки «${detectedAction.title}». Подтвердите действие ниже."
            }
            detectedAction != null && detectedAction.kind == ActionKind.PROPOSE_MEMORY -> {
                if (isEn) "I can save this to your long-term memory after your approval below."
                else "Могу сохранить этот факт в долгосрочную память — подтвердите в карточке ниже."
            }
            mathResult != null -> {
                val formatted = if (mathResult % 1.0 == 0.0) mathResult.toLong().toString()
                else String.format(Locale.US, "%.6f", mathResult).trimEnd('0').trimEnd('.')
                if (isEn) "Calculation result: **$formatted**"
                else "Результат вычисления: **$formatted**"
            }
            lower.contains("врем") || lower.contains("который час") || lower == "time" -> {
                val timeStr = SimpleDateFormat("HH:mm", Locale.forLanguageTag("ru")).format(Date())
                "Сейчас **$timeStr** (по часам устройства)."
            }
            lower.contains("дат") || lower.contains("какое сегодня число") || lower.contains("день недели") -> {
                val dateStr = SimpleDateFormat("d MMMM yyyy, EEEE", Locale.forLanguageTag("ru")).format(Date())
                "Сегодня **$dateStr**."
            }
            lower.contains("памят") || lower.contains("что ты помнишь") || lower.contains("что знаешь обо мне") -> {
                val facts = request.memoryFacts.filter { it.isApproved && it.isEnabled }
                if (facts.isEmpty()) {
                    "В локальной памяти пока нет одобренных фактов. Вы можете добавить их во вкладке «Память» или написать «Запомни, что …»."
                } else {
                    buildString {
                        append("Вот что хранится в вашей одобренной памяти:\n")
                        facts.forEach { append("• ${it.content}\n") }
                    }.trim()
                }
            }
            lower.contains("напоминан") || lower.contains("мои задачи") || lower.contains("список дел") -> {
                val active = request.activeReminders.filter { !it.isDone }
                if (active.isEmpty()) {
                    "Активных напоминаний нет. Напишите, например: «Напомни через 15 минут выпить воды»."
                } else {
                    val fmt = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                    buildString {
                        append("Активные напоминания (${active.size}):\n")
                        active.take(10).forEach { r ->
                            append("• ${r.title} — ${fmt.format(Date(r.triggerAtMillis))}\n")
                        }
                    }.trim()
                }
            }
            request.attachments.isNotEmpty() -> {
                buildString {
                    append("Я работаю в офлайн-режиме и получил вложения:\n")
                    request.attachments.forEach { att ->
                        append("• ${att.displayName} (${formatBytes(att.sizeBytes)})\n")
                        if (!att.extractedTextPreview.isNullOrBlank()) {
                            val words = att.extractedTextPreview.trim().split(Regex("\\s+")).size
                            append("  Текст извлечён (~$words слов, ${att.extractedTextPreview.length} симв.).\n")
                        } else if (att.isImage) {
                            append("  Для анализа изображений переключитесь на облачную модель (Gemini) или подключите on-device VLM.\n")
                        }
                    }
                }.trim()
            }
            lower.startsWith("привет") || lower.startsWith("здравств") || lower.startsWith("добрый") || lower == "hi" || lower == "hello" -> {
                "Привет! Сейчас активен **офлайн-режим**. Без интернета я умею:\n• считать выражения (например, `25 * 14 + 7`)\n• подсказывать время и дату\n• создавать напоминания («Напомни через 10 минут позвонить»)\n• открывать приложения и настройки с вашим подтверждением\n• показывать вашу локальную память и задачи.\n\nДля свободных ответов и анализа фото включите облачную модель в Настройках."
            }
            lower.contains("помощ") || lower.contains("что ты умеешь") || lower == "help" -> {
                "В офлайн-режиме доступны:\n• Вычисления: `128 / 4 + 19`\n• Дата и время: «Сколько времени?», «Какая сегодня дата?»\n• Память: «Запомни, что я люблю чёрный кофе», «Что ты помнишь?»\n• Напоминания: «Напомни через 30 минут проверить почту»\n• Интенты: «Открой Wi-Fi», «Открой камеру», «Открой калькулятор»\n\nАрхитектура приложения также готова к подключению локальной модели через интерфейс `LocalOnDeviceEngine`."
            }
            else -> {
                "Сейчас включён **офлайн-режим**, поэтому я использую встроенный локальный движок (без облачного LLM).\n\nВы можете:\n• спросить время, дату или посчитать выражение\n• создать напоминание или открыть системные настройки\n• сохранить факт фразой «Запомни, что …»\n• отключить офлайн-режим в Настройках, чтобы получить развёрнутый ответ от Gemini или своего облачного провайдера."
            }
        }

        emit(AiStreamEvent.Delta(response, label))
        emit(AiStreamEvent.Complete(response, label, detectedAction))
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "размер неизвестен"
        bytes < 1024L -> "$bytes Б"
        bytes < 1024L * 1024L -> "${bytes / 1024L} КБ"
        else -> String.format(Locale.US, "%.1f МБ", bytes / (1024f * 1024f))
    }
}

/**
 * Safe recursive-descent arithmetic evaluator supporting +, -, *, /, %, ^, and parentheses.
 */
object MathEvaluator {
    private val MATH_PATTERN = Regex("^[\\d\\s+\\-*/().%^,=]+$")

    fun tryEvaluate(raw: String): Double? {
        val cleaned = raw
            .replace("посчитай", "", ignoreCase = true)
            .replace("вычисли", "", ignoreCase = true)
            .replace("сколько будет", "", ignoreCase = true)
            .replace("calculate", "", ignoreCase = true)
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(',', '.')
            .trim()
            .trimEnd('?', '=')
            .trim()

        if (cleaned.length < 3 || !cleaned.any { it in "+-*/^%" } || !MATH_PATTERN.matches(cleaned)) {
            return null
        }
        return runCatching {
            val parser = Parser(cleaned)
            val result = parser.parseExpression()
            if (!parser.isAtEnd() || result.isNaN() || result.isInfinite()) null else result
        }.getOrNull()
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean {
            skipWhitespace()
            return pos >= src.length
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun eat(ch: Char): Boolean {
            skipWhitespace()
            if (pos < src.length && src[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+') -> x + parseTerm()
                    eat('-') -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parsePower()
            while (true) {
                x = when {
                    eat('*') -> x * parsePower()
                    eat('/') -> {
                        val d = parsePower()
                        require(d != 0.0) { "division by zero" }
                        x / d
                    }
                    eat('%') -> x % parsePower()
                    else -> return x
                }
            }
        }

        private fun parsePower(): Double {
            var x = parseUnary()
            if (eat('^')) {
                x = Math.pow(x, parsePower())
            }
            return x
        }

        private fun parseUnary(): Double = when {
            eat('+') -> parseUnary()
            eat('-') -> -parseUnary()
            else -> parsePrimary()
        }

        private fun parsePrimary(): Double {
            skipWhitespace()
            if (eat('(')) {
                val x = parseExpression()
                require(eat(')')) { "missing )" }
                return x
            }
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.')) pos++
            require(pos > start) { "unexpected char" }
            return src.substring(start, pos).toDouble()
        }
    }
}
