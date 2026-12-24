package com.example.ai

import android.content.Context
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Настроен ли Firebase в этой сборке. Сборка из GitHub без google-services.json
 * Firebase не получает, и Gemini через Firebase там работать не может.
 */
object FirebaseStatus {
    fun isConfigured(context: Context): Boolean = runCatching {
        FirebaseApp.getApps(context).isNotEmpty()
    }.getOrDefault(false)

    const val NOT_CONFIGURED_MESSAGE =
        "Gemini через Firebase в этой сборке не настроен. Добавьте бесплатный ключ: " +
            "Настройки → Провайдер AI и модели → «Gemini API (ключ Google)». Ключ берётся на aistudio.google.com/apikey."
}

/** Вместо сырой ошибки Firebase объясняет, что сделать. */
class FirebaseUnavailableEngine : AiProviderEngine {
    override val label: String = "Gemini (Firebase не настроен)"

    override fun streamReply(request: AiRequest): Flow<AiStreamEvent> = flow {
        emit(AiStreamEvent.Error(FirebaseStatus.NOT_CONFIGURED_MESSAGE, isRecoverableOffline = true))
    }
}
