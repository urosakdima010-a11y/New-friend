package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.model.ChatAttachment
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream

private const val TAG = "FirebaseGeminiEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_IMAGE_DIM = 1280

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class FirebaseGeminiEngine(
    private val context: Context,
    private val primaryModelNameProvider: () -> String = { "gemini-4-hydrogen" }
) : AiProviderEngine {

    override val label: String
        get() = "Gemini (${primaryModelNameProvider()})"

    private fun buildSystemPrompt(request: AiRequest): String = buildString {
        if (request.systemLanguageCode == "en") {
            append(
                "You are My AI, a helpful, concise, privacy-respecting personal Android assistant. " +
                    "Answer clearly in English unless the user writes in Russian. " +
                    "Never claim you silently changed device settings or read private data without permission. " +
                    "When the user asks to set a reminder, open an app, or open settings, explain that a confirmation card is shown."
            )
        } else {
            append(
                "Ты — My AI, личный умный помощник на Android. Отвечай по-русски (если пользователь не пишет на другом языке), " +
                    "чётко, по делу, вежливо и с понятной структурой. Никогда не утверждай, что скрыто изменил настройки устройства. " +
                    "Если пользователь просит создать напоминание, открыть приложение или системные настройки — поясни, что в интерфейсе показана карточка подтверждения."
            )
        }

        val approvedFacts = request.memoryFacts.filter { it.isApproved && it.isEnabled }
        if (approvedFacts.isNotEmpty()) {
            append("\n\nОдобренная пользователем долгосрочная память:\n")
            approvedFacts.forEach { fact ->
                append("- ${fact.content}\n")
            }
        }

        if (request.searchSources.isNotEmpty()) {
            append("\n\nРезультаты веб-поиска (опирайся на них и указывай ссылки):\n")
            request.searchSources.forEachIndexed { idx, src ->
                append("${idx + 1}. ${src.title} (${src.url}): ${src.snippet}\n")
            }
        }
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        systemInstruction = content { text(systemPrompt) },
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun buildUserContent(request: AiRequest): Content = withContext(Dispatchers.IO) {
        val loadedBitmaps = request.attachments
            .filter { it.isImage }
            .mapNotNull { loadScaledBitmap(it) }
        // PDF отдаём модели целиком: она читает и текст, и сканы страниц
        val pdfFiles = request.attachments
            .filter { !it.isImage && AttachmentPayloads.isPdf(it) }
            .mapNotNull { att -> loadPdfBytes(att)?.let { att to it } }
        val sentPdfUris = pdfFiles.map { it.first.uriString }.toSet()

        val textPayload = buildString {
            append(request.userPrompt)
            val fileNotes = request.attachments.filter { !it.isImage && it.uriString !in sentPdfUris }
            if (fileNotes.isNotEmpty()) {
                append("\n\nПрикреплённые файлы:\n")
                fileNotes.forEach { file ->
                    append("--- ${file.displayName} (${file.mimeType}) ---\n")
                    if (!file.extractedTextPreview.isNullOrBlank()) {
                        append(file.extractedTextPreview)
                    } else {
                        append("(Бинарный файл или текст не извлечён)")
                    }
                    append("\n")
                }
            }
        }

        content("user") {
            loadedBitmaps.forEach { image(it) }
            pdfFiles.forEach { (_, bytes) -> inlineData(bytes, "application/pdf") }
            text(textPayload)
        }
    }

    private fun loadPdfBytes(attachment: ChatAttachment): ByteArray? = runCatching {
        if (attachment.sizeBytes > AttachmentPayloads.MAX_PDF_BYTES) return null
        context.contentResolver.openInputStream(Uri.parse(attachment.uriString))?.use { it.readBytes() }
            ?.takeIf { it.size <= AttachmentPayloads.MAX_PDF_BYTES }
    }.onFailure {
        Log.e(TAG, "Failed to read attached PDF ${attachment.displayName}", it)
    }.getOrNull()

    private fun loadScaledBitmap(attachment: ChatAttachment): Bitmap? = runCatching {
        val uri = Uri.parse(attachment.uriString)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        var sample = 1
        while (boundsOpts.outWidth / sample > MAX_IMAGE_DIM || boundsOpts.outHeight / sample > MAX_IMAGE_DIM) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        // Re-encode safely if huge to stay well below the 20MB inline limit.
        val baos = ByteArrayOutputStream()
        rawBitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        val bytes = baos.toByteArray()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: rawBitmap
    }.onFailure {
        Log.e(TAG, "Failed to decode attached image ${attachment.displayName}", it)
    }.getOrNull()

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        val systemPrompt = buildSystemPrompt(request)
        val configuredPrimary = primaryModelNameProvider().ifBlank { "gemini-4-hydrogen" }
        val primaryLevel = if (configuredPrimary == "gemini-3.5-flash-lite") {
            ThinkingLevel.MINIMAL
        } else {
            ThinkingLevel.LOW
        }
        val fallbackName = "gemini-3.5-flash-lite"

        val primaryModel by lazy { createModel(configuredPrimary, primaryLevel, systemPrompt) }
        val fallbackModel by lazy { createModel(fallbackName, ThinkingLevel.MINIMAL, systemPrompt) }

        val historyContents = request.history
            .filter { !it.isError && it.content.isNotBlank() && (it.role == "user" || it.role == "assistant") }
            .takeLast(20)
            .map { msg ->
                val mappedRole = if (msg.role == "assistant") "model" else "user"
                content(mappedRole) { text(msg.content) }
            }

        val userContent = buildUserContent(request)
        val proposedAction = IntentActionParser.detect(request.userPrompt)

        suspend fun executeOn(model: GenerativeModel, modelLabel: String): String {
            val chat = model.startChat(history = historyContents)
            val buffer = StringBuilder()
            chat.sendMessageStream(userContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(AiStreamEvent.Delta(buffer.toString(), modelLabel))
                }
            }
            return buffer.toString()
        }

        try {
            var usedLabel = "Gemini · $configuredPrimary"
            val resultText = try {
                withTimeout(PRIMARY_TIMEOUT_MS) {
                    executeOn(primaryModel, usedLabel)
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary Gemini model timed out after ${PRIMARY_TIMEOUT_MS}ms; trying fallback", e)
                if (configuredPrimary == fallbackName) throw e
                usedLabel = "Gemini · $fallbackName (резерв)"
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    executeOn(fallbackModel, usedLabel)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientFailure(e) || configuredPrimary == fallbackName) throw e
                Log.w(TAG, "Primary Gemini model hit transient failure; trying fallback", e)
                usedLabel = "Gemini · $fallbackName (резерв)"
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    executeOn(fallbackModel, usedLabel)
                }
            }

            if (resultText.isBlank()) {
                emit(AiStreamEvent.Error("Модель вернула пустой ответ. Попробуйте переформулировать запрос."))
            } else {
                emit(AiStreamEvent.Complete(resultText, usedLabel, proposedAction))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini request timed out after fallback", e)
            emit(AiStreamEvent.Error("Время ожидания ответа истекло. Проверьте интернет и попробуйте снова.", isRecoverableOffline = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase Gemini generation failed", e)
            val msg = e.localizedMessage.orEmpty()
            val friendly = when {
                "app check" in msg.lowercase() || "403" in msg ->
                    "Ошибка проверки App Check (HTTP 403). Убедитесь, что сборка запущена с зарегистрированным debug-токеном или настроенным reCAPTCHA Enterprise."
                "quota" in msg.lowercase() || "429" in msg ->
                    "Превышен лимит запросов к Gemini (429). Подождите немного и повторите."
                "network" in msg.lowercase() || "unable to resolve" in msg.lowercase() ->
                    "Нет связи с сервером Gemini. Можно включить офлайн-режим."
                else -> "Ошибка Gemini: ${msg.ifBlank { "неизвестный сбой" }}"
            }
            emit(AiStreamEvent.Error(friendly, isRecoverableOffline = true))
        }
    }
}
