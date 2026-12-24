package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class SpeechState(
    val isListening: Boolean = false,
    val partialText: String = "",
    val rmsLevel: Float = 0f,
    val errorMessage: String? = null,
    val isAvailable: Boolean = true
)

data class TtsState(
    val isReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val activeMessageId: Long? = null,
    val errorMessage: String? = null
)

/**
 * Manages real Android Text-to-Speech (TTS) playback and SpeechRecognizer input.
 * Configured for Russian ("ru-RU") by default with customizable locale, rate, and pitch.
 */
class VoiceManager(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null

    private val _ttsState = MutableStateFlow(TtsState())
    val ttsState: StateFlow<TtsState> = _ttsState.asStateFlow()

    private val _speechState = MutableStateFlow(
        SpeechState(isAvailable = SpeechRecognizer.isRecognitionAvailable(context))
    )
    val speechState: StateFlow<SpeechState> = _speechState.asStateFlow()

    private var onFinalTranscript: ((String) -> Unit)? = null

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _ttsState.value = _ttsState.value.copy(isSpeaking = true, errorMessage = null)
                        }

                        override fun onDone(utteranceId: String?) {
                            _ttsState.value = _ttsState.value.copy(isSpeaking = false, activeMessageId = null)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _ttsState.value = _ttsState.value.copy(
                                isSpeaking = false,
                                activeMessageId = null,
                                errorMessage = "Ошибка озвучки текста."
                            )
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _ttsState.value = _ttsState.value.copy(
                                isSpeaking = false,
                                activeMessageId = null,
                                errorMessage = "Не удалось озвучить текст (код $errorCode)."
                            )
                        }
                    })
                    val langResult = tts?.setLanguage(Locale.forLanguageTag("ru-RU"))
                    val missing = langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED
                    _ttsState.value = TtsState(
                        isReady = true,
                        isSpeaking = false,
                        activeMessageId = null,
                        errorMessage = if (missing) "Русский голосовой пакет не установлен в настройках TTS устройства." else null
                    )
                } else {
                    _ttsState.value = TtsState(
                        isReady = false,
                        errorMessage = "Движок синтеза речи недоступен на этом устройстве."
                    )
                }
            }
        }.onFailure {
            _ttsState.value = TtsState(
                isReady = false,
                errorMessage = "Не удалось запустить Text-to-Speech."
            )
        }
    }

    fun speak(
        text: String,
        messageId: Long? = null,
        localeTag: String = "ru-RU",
        rate: Float = 1.0f,
        pitch: Float = 1.0f,
        voiceName: String = ""
    ) {
        val engine = tts
        if (engine == null || !_ttsState.value.isReady) {
            _ttsState.value = _ttsState.value.copy(errorMessage = "Озвучка пока не готова или TTS не установлен.")
            return
        }
        val cleanText = stripMarkdownForSpeech(text)
        if (cleanText.isBlank()) return

        val locale = if (localeTag == "system") Locale.getDefault() else Locale.forLanguageTag(localeTag)
        val langStatus = engine.setLanguage(locale)
        if (langStatus == TextToSpeech.LANG_MISSING_DATA || langStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }
        if (voiceName.isNotBlank()) {
            runCatching { engine.voices?.firstOrNull { it.name == voiceName } }.getOrNull()?.let { engine.voice = it }
        }
        engine.setSpeechRate(rate.coerceIn(0.6f, 1.6f))
        engine.setPitch(pitch.coerceIn(0.7f, 1.3f))

        val utteranceId = UUID.randomUUID().toString()
        _ttsState.value = _ttsState.value.copy(
            isSpeaking = true,
            activeMessageId = messageId,
            errorMessage = null
        )
        engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    /** Установленные голоса TTS для языка (например «ru»), без голосов, требующих сети. */
    fun availableVoices(localeTag: String): List<String> {
        val engine = tts ?: return emptyList()
        val lang = Locale.forLanguageTag(localeTag).language
        return runCatching {
            engine.voices.orEmpty()
                .filter { it.locale.language == lang && !it.isNetworkConnectionRequired }
                .map { it.name }
                .sorted()
        }.getOrDefault(emptyList())
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
        _ttsState.value = _ttsState.value.copy(isSpeaking = false, activeMessageId = null)
    }

    fun startListening(localeTag: String = "ru-RU", onResult: (String) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _speechState.value = SpeechState(
                isListening = false,
                isAvailable = false,
                errorMessage = "Распознавание речи недоступно на этом устройстве. Установите голосовой сервис Google."
            )
            return
        }
        stopListening()
        stopSpeaking()
        onFinalTranscript = onResult

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _speechState.value = SpeechState(isListening = true, isAvailable = true)
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _speechState.value = _speechState.value.copy(rmsLevel = normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                _speechState.value = _speechState.value.copy(isListening = false, rmsLevel = 0f)
            }

            override fun onError(error: Int) {
                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Ошибка записи аудио с микрофона."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на доступ к микрофону."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Нет сети для распознавания речи."
                    SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана. Попробуйте сказать громче и чётче."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Сервис распознавания занят. Повторите через секунду."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Время ожидания речи истекло."
                    SpeechRecognizer.ERROR_SERVER -> "Ошибка сервиса распознавания речи."
                    SpeechRecognizer.ERROR_CLIENT -> null
                    else -> "Не удалось распознать речь (код $error)."
                }
                _speechState.value = _speechState.value.copy(
                    isListening = false,
                    rmsLevel = 0f,
                    errorMessage = message
                )
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _speechState.value = SpeechState(isListening = false, partialText = "", isAvailable = true)
                if (text.isNotBlank()) {
                    onFinalTranscript?.invoke(text)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                _speechState.value = _speechState.value.copy(partialText = partial)
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching {
            recognizer.startListening(intent)
            _speechState.value = SpeechState(isListening = true, isAvailable = true)
        }.onFailure {
            _speechState.value = SpeechState(
                isListening = false,
                isAvailable = true,
                errorMessage = "Не удалось запустить микрофон: ${it.localizedMessage}"
            )
        }
    }

    fun stopListening() {
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        _speechState.value = _speechState.value.copy(isListening = false, rmsLevel = 0f)
    }

    fun clearSpeechError() {
        _speechState.value = _speechState.value.copy(errorMessage = null)
    }

    fun clearTtsError() {
        _ttsState.value = _ttsState.value.copy(errorMessage = null)
    }

    fun release() {
        stopListening()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    private fun stripMarkdownForSpeech(raw: String): String = raw
        .replace(Regex("```[\\s\\S]*?```"), "блок кода.")
        .replace(Regex("[*_`#>]+"), " ")
        .replace(Regex("\\[(.*?)]\\(.*?\\)"), "$1")
        .replace(Regex("\\s+"), " ")
        .trim()
}
