package com.example.ai

import android.util.Log
import com.example.data.settings.SettingsRepository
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

private const val TAG = "CustomCloudEngine"

/**
 * Supports user-configured OpenAI-compatible HTTPS endpoints without ever hardcoding API keys.
 * API keys are decrypted on-demand from Android Keystore-backed DataStore.
 */
class CustomCloudProviderEngine(
    private val settingsRepository: SettingsRepository,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) : AiProviderEngine {

    override val label: String = "Свой провайдер"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        val settings = settingsRepository.getSnapshot()
        val endpoint = settings.customEndpointUrl.trim()
        val model = settings.customModelName.trim()

        if (!endpoint.startsWith("https://")) {
            emit(AiStreamEvent.Error("Укажите корректный HTTPS URL вашего облачного провайдера в Настройках."))
            return@flow
        }
        if (model.isBlank()) {
            emit(AiStreamEvent.Error("Укажите название модели для пользовательского провайдера в Настройках."))
            return@flow
        }

        val apiKey = settingsRepository.readDecryptedCustomApiKey()
        val targetUrl = normalizeChatCompletionsUrl(endpoint)
        val systemPrompt = buildString {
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

        val messagesArr = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            request.history.filter { !it.isError && it.content.isNotBlank() }.takeLast(14).forEach { msg ->
                val role = if (msg.role == "assistant") "assistant" else "user"
                put(JSONObject().put("role", role).put("content", msg.content))
            }
            val userBody = buildString {
                append(request.userPrompt)
                request.attachments.forEach { att ->
                    append("\n[Вложение: ${att.displayName}]")
                    if (!att.extractedTextPreview.isNullOrBlank()) {
                        append("\n${att.extractedTextPreview}")
                    }
                }
            }
            put(JSONObject().put("role", "user").put("content", userBody))
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messagesArr)
            put("stream", false)
        }

        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val providerLabel = "API · $model"
        try {
            val responseText = withContext(Dispatchers.IO) {
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}: ${extractErrorMessage(bodyStr)}")
                    }
                    parseCompletionText(bodyStr)
                }
            }
            if (responseText.isBlank()) {
                emit(AiStreamEvent.Error("Провайдер вернул пустой ответ."))
            } else {
                val action = IntentActionParser.detect(request.userPrompt)
                emit(AiStreamEvent.Delta(responseText, providerLabel))
                emit(AiStreamEvent.Complete(responseText, providerLabel, action))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Custom cloud provider request failed", e)
            emit(AiStreamEvent.Error("Ошибка провайдера: ${e.localizedMessage ?: "не удалось подключиться"}", isRecoverableOffline = true))
        }
    }

    suspend fun testConnection(endpoint: String, model: String, apiKey: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(endpoint.startsWith("https://")) { "Endpoint должен начинаться с https://" }
                require(model.isNotBlank()) { "Укажите имя модели" }
                val payload = JSONObject().apply {
                    put("model", model.trim())
                    put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Ответь одним словом: OK")))
                    put("max_tokens", 16)
                }
                val builder = Request.Builder()
                    .url(normalizeChatCompletionsUrl(endpoint.trim()))
                    .post(payload.toString().toRequestBody(jsonMediaType))
                if (apiKey.isNotBlank()) {
                    builder.header("Authorization", "Bearer ${apiKey.trim()}")
                }
                httpClient.newCall(builder.build()).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}: ${extractErrorMessage(body)}")
                    }
                    val text = parseCompletionText(body)
                    "Подключено: ${text.take(40)}"
                }
            }
        }

    private fun normalizeChatCompletionsUrl(raw: String): String {
        val trimmed = raw.trimEnd('/')
        return if (trimmed.endsWith("/chat/completions")) trimmed else "$trimmed/chat/completions"
    }

    private fun parseCompletionText(jsonStr: String): String {
        val obj = JSONObject(jsonStr)
        val choices = obj.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val msg = choices.getJSONObject(0).optJSONObject("message") ?: return ""
        return msg.optString("content").trim()
    }

    private fun extractErrorMessage(body: String): String = runCatching {
        val obj = JSONObject(body)
        obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: obj.optString("message").takeIf { it.isNotBlank() }
            ?: body.take(180)
    }.getOrDefault(body.take(180))
}
