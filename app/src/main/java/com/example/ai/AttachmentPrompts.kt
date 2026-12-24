package com.example.ai

import com.example.data.model.ChatAttachment

/** Готовые команды для вложений: распознать текст на фото, пересказать документ. */
object AttachmentPrompts {
    data class Suggestion(val label: String, val prompt: String)

    val OCR = Suggestion("Распознать текст", "Распознай весь текст на фото и выпиши его как есть, сохраняя строки.")
    val DESCRIBE = Suggestion("Описать фото", "Опиши, что на фото, и выдели важные детали.")
    val SUMMARY = Suggestion("Кратко пересказать", "Кратко перескажи документ: главное в 5–7 пунктах.")
    val KEY_FACTS = Suggestion("Даты и цифры", "Выпиши из документа все даты, суммы, сроки и имена.")

    fun suggestionsFor(attachments: List<ChatAttachment>): List<Suggestion> {
        if (attachments.isEmpty()) return emptyList()
        val result = mutableListOf<Suggestion>()
        if (attachments.any { it.isImage }) result += listOf(OCR, DESCRIBE)
        if (attachments.any { !it.isImage }) result += listOf(SUMMARY, KEY_FACTS)
        return result
    }
}
