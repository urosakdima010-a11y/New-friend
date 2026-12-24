package com.example.ai

import android.content.Context
import android.util.Log
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaBase64PdfSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.example.data.local.MessageEntity
import com.example.data.settings.DEFAULT_ANTHROPIC_MODEL
import com.example.data.settings.SettingsRepository
import com.example.orchestrator.ResourceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Общая сборка системного промпта и истории для облачных моделей с ключом пользователя.
 */
internal object CloudPrompt {
    const val HISTORY_LIMIT = 14

    fun system(request: AiRequest): String = buildString {
        append("Ты — My AI, полезный ассистент на Android. Отвечай на русском языке, чётко и кратко.")
        val facts = request.memoryFacts.filter { it.isApproved && it.isEnabled }
        if (facts.isNotEmpty()) {
            append("\nДолгосрочная память:\n")
            facts.forEach { append("- ${it.content}\n") }
        }
        if (request.searchSources.isNotEmpty()) {
            append("\nРезультаты веб-поиска:\n")
            request.searchSources.forEachIndexed { i, src ->
                append("${i + 1}. ${src.title} (${src.url}): ${src.snippet}\n")
            }
        }
    }

    fun userBody(request: AiRequest, sentAsMedia: Set<String> = emptySet()): String = buildString {
        append(request.userPrompt)
        request.attachments.filter { it.uriString !in sentAsMedia }.forEach { att ->
            append("\n[Вложение: ${att.displayName}]")
            if (!att.extractedTextPreview.isNullOrBlank()) append("\n${att.extractedTextPreview}")
        }
    }

    /** История без ошибок; первая реплика — всегда пользователя. */
    fun history(request: AiRequest): List<MessageEntity> =
        request.history
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(HISTORY_LIMIT)
            .dropWhile { it.role == "assistant" }
}

/**
 * Gemini через Gemini API (Google AI Studio) по ключу пользователя, без Firebase.
 */
class GeminiApiEngine(
    private val settingsRepository: SettingsRepository,
    private val modelOverride: String? = null,
    private val context: Context? = null,
    private val httpClient: OkHttpClient = defaultHttpClient()
) : AiProviderEngine {

    override val label: String = "Gemini API"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        val settings = settingsRepository.getSnapshot()
        val model = (modelOverride ?: settings.geminiPrimaryModel).ifBlank { ResourceManager.PRIMARY_GEMINI_MODEL }
        val apiKey = settingsRepository.readDecryptedGeminiApiKey()
        if (apiKey.isBlank()) {
            emit(AiStreamEvent.Error("Добавьте ключ Gemini API в Настройках → Провайдер AI."))
            return@flow
        }
        val media = withContext(Dispatchers.IO) { geminiMedia(request) }
        val contents = JSONArray().apply {
            CloudPrompt.history(request).forEach { msg ->
                put(part(if (msg.role == "assistant") "model" else "user", msg.content))
            }
            val parts = JSONArray()
            media.parts.forEach { parts.put(it) }
            parts.put(JSONObject().put("text", CloudPrompt.userBody(request, media.sentUris) + AttachmentPayloads.skippedNote(media.skipped)))
            put(JSONObject().put("role", "user").put("parts", parts))
        }
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", CloudPrompt.system(request)))))
            put("contents", contents)
        }
        val providerLabel = "Gemini API · $model"
        try {
            val text = withContext(Dispatchers.IO) { call(apiKey, model, body) }
            if (text.isBlank()) {
                emit(AiStreamEvent.Error("Gemini API вернул пустой ответ."))
            } else {
                emit(AiStreamEvent.Delta(text, providerLabel))
                emit(AiStreamEvent.Complete(text, providerLabel, IntentActionParser.detect(request.userPrompt)))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini API request failed", e)
            emit(AiStreamEvent.Error("Ошибка Gemini API: ${e.localizedMessage ?: "нет ответа"}", isRecoverableOffline = true))
        }
    }

    suspend fun testConnection(apiKey: String, model: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Введите ключ" }
            val body = JSONObject().put("contents", JSONArray().put(part("user", "Ответь одним словом: OK")))
            "Подключено: ${call(apiKey.trim(), model.ifBlank { ResourceManager.PRIMARY_GEMINI_MODEL }, body).take(40)}"
        }
    }

    private class Media(val parts: List<JSONObject>, val sentUris: Set<String>, val skipped: List<com.example.data.model.ChatAttachment>)

    /** Фото и PDF как inline_data части Gemini. */
    private fun geminiMedia(request: AiRequest): Media {
        val ctx = context ?: return Media(emptyList(), emptySet(), emptyList())
        val parts = mutableListOf<JSONObject>()
        val sent = mutableSetOf<String>()
        val skipped = mutableListOf<com.example.data.model.ChatAttachment>()
        request.attachments.forEach { att ->
            val (mime, data) = when {
                att.isImage -> "image/jpeg" to AttachmentPayloads.imageJpegBase64(ctx, att)
                AttachmentPayloads.isPdf(att) -> "application/pdf" to AttachmentPayloads.pdfBase64(ctx, att)
                else -> return@forEach
            }
            if (data == null) {
                skipped.add(att)
            } else {
                parts.add(JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", data)))
                sent.add(att.uriString)
            }
        }
        return Media(parts, sent, skipped)
    }

    private fun part(role: String, text: String): JSONObject =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))

    private fun call(apiKey: String, model: String, body: JSONObject): String {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${model.trim()}:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: ${errorMessage(text)}")
            return parseText(text)
        }
    }

    companion object {
        private const val TAG = "GeminiApiEngine"

        fun parseText(json: String): String {
            val candidates = JSONObject(json).optJSONArray("candidates") ?: return ""
            if (candidates.length() == 0) return ""
            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return ""
            return buildString {
                for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text"))
            }.trim()
        }

        fun errorMessage(body: String): String = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: body.take(180)
        }.getOrDefault(body.take(180))
    }
}

/**
 * Claude через официальный Anthropic Java SDK по ключу пользователя.
 */
class AnthropicClaudeEngine(
    private val settingsRepository: SettingsRepository,
    private val modelOverride: String? = null,
    private val context: Context? = null
) : AiProviderEngine {

    override val label: String = "Claude"

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        val settings = settingsRepository.getSnapshot()
        val model = (modelOverride ?: settings.anthropicModel).ifBlank { DEFAULT_ANTHROPIC_MODEL }
        val apiKey = settingsRepository.readDecryptedAnthropicApiKey()
        if (apiKey.isBlank()) {
            emit(AiStreamEvent.Error("Добавьте ключ Anthropic API в Настройках → Провайдер AI."))
            return@flow
        }
        val providerLabel = "Claude · $model"
        try {
            val text = withContext(Dispatchers.IO) {
                val media = claudeMedia(request)
                send(
                    apiKey = apiKey,
                    model = model,
                    system = CloudPrompt.system(request),
                    history = CloudPrompt.history(request),
                    user = CloudPrompt.userBody(request, media.sentUris) + AttachmentPayloads.skippedNote(media.skipped),
                    maxTokens = CHAT_MAX_TOKENS,
                    media = media.blocks
                )
            }
            emit(AiStreamEvent.Delta(text, providerLabel))
            emit(AiStreamEvent.Complete(text, providerLabel, IntentActionParser.detect(request.userPrompt)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Anthropic request failed", e)
            emit(AiStreamEvent.Error("Ошибка Claude: ${describe(e)}", isRecoverableOffline = true))
        }
    }

    suspend fun testConnection(apiKey: String, model: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "Введите ключ" }
            val text = send(apiKey.trim(), model.ifBlank { DEFAULT_ANTHROPIC_MODEL }, null, emptyList(), "Ответь одним словом: OK", 1024L)
            "Подключено: ${text.take(40)}"
        }.recoverCatching { e -> throw IllegalStateException(describe(e)) }
    }

    private fun send(
        apiKey: String,
        model: String,
        system: String?,
        history: List<MessageEntity>,
        user: String,
        maxTokens: Long,
        media: List<BetaContentBlockParam> = emptyList()
    ): String {
        val client = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
        try {
            val builder = MessageCreateParams.builder()
                .model(model)
                .maxTokens(maxTokens)
            system?.let { builder.system(it) }
            if (supportsEffort(model)) {
                builder.outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
            }
            if (supportsServerFallbacks(model)) {
                // Если модель откажет по правилам безопасности, сервер сам повторит запрос на подходящей модели
                builder.addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                builder.fallbacksDefault()
            }
            history.forEach { msg ->
                if (msg.role == "assistant") builder.addAssistantMessage(msg.content) else builder.addUserMessage(msg.content)
            }
            if (media.isEmpty()) {
                builder.addUserMessage(user)
            } else {
                // Фото и PDF идут перед текстом вопроса
                builder.addUserMessageOfContentBlockParams(media + BetaContentBlockParam.ofText(user))
            }

            val response = client.beta().messages().create(builder.build())
            if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
                error("модель отказалась отвечать на этот запрос")
            }
            val text = response.content().mapNotNull { block -> block.text().orElse(null)?.text() }
                .joinToString("")
                .trim()
            if (text.isBlank()) error("пустой ответ")
            return text
        } finally {
            client.close()
        }
    }

    private class Media(val blocks: List<BetaContentBlockParam>, val sentUris: Set<String>, val skipped: List<com.example.data.model.ChatAttachment>)

    /** Фото и PDF как блоки image / document для Claude. */
    private fun claudeMedia(request: AiRequest): Media {
        val ctx = context ?: return Media(emptyList(), emptySet(), emptyList())
        val blocks = mutableListOf<BetaContentBlockParam>()
        val sent = mutableSetOf<String>()
        val skipped = mutableListOf<com.example.data.model.ChatAttachment>()
        request.attachments.forEach { att ->
            val block = when {
                att.isImage -> AttachmentPayloads.imageJpegBase64(ctx, att)?.let { data ->
                    BetaContentBlockParam.ofImage(
                        BetaBase64ImageSource.builder()
                            .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                            .data(data)
                            .build()
                    )
                }
                AttachmentPayloads.isPdf(att) -> AttachmentPayloads.pdfBase64(ctx, att)?.let { data ->
                    BetaContentBlockParam.ofDocument(BetaBase64PdfSource.builder().data(data).build())
                }
                else -> return@forEach
            }
            if (block == null) skipped.add(att) else {
                blocks.add(block)
                sent.add(att.uriString)
            }
        }
        return Media(blocks, sent, skipped)
    }

    companion object {
        private const val TAG = "AnthropicClaudeEngine"
        private const val CHAT_MAX_TOKENS = 16_000L

        /** Модели, которым API разрешает серверные `fallbacks` (см. документацию Anthropic). */
        private val SERVER_FALLBACK_MODELS = setOf(
            "claude-fable-5-2", "claude-fable-5-1",
            "claude-opus-5-6", "claude-opus-5-5", "claude-opus-5",
            "claude-sonnet-5-6", "claude-sonnet-5-5"
        )

        fun supportsServerFallbacks(model: String): Boolean = model.trim() in SERVER_FALLBACK_MODELS

        /** `effort` есть у моделей поколения 5 и у Opus 4.6+; для неизвестных моделей не отправляем. */
        fun supportsEffort(model: String): Boolean {
            val m = model.trim()
            return m.startsWith("claude-opus-5") || m.startsWith("claude-sonnet-5") ||
                m.startsWith("claude-fable-5") || m == "claude-haiku-5-5" ||
                m in setOf("claude-opus-4-8", "claude-opus-4-7", "claude-opus-4-6", "claude-sonnet-4-6")
        }

        fun describe(e: Throwable): String = when (e) {
            is AnthropicServiceException -> {
                val type = runCatching { e.type().map { it.toString() }.orElse(null) }.getOrNull()
                when (e.statusCode()) {
                    401 -> "неверный ключ API"
                    402 -> "закончился баланс на счёте Anthropic"
                    403 -> "у ключа нет доступа к этой модели"
                    404 -> "модель не найдена — проверьте название"
                    429 -> "слишком много запросов, попробуйте позже"
                    529 -> "сервис Anthropic перегружен, попробуйте позже"
                    else -> "HTTP ${e.statusCode()}${type?.let { " ($it)" }.orEmpty()}: ${e.message ?: ""}"
                }
            }
            else -> e.localizedMessage ?: "нет ответа"
        }
    }
}

private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .build()
